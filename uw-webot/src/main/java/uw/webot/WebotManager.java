package uw.webot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.SystemClock;
import uw.webot.conf.UwWebotProperties;
import uw.webot.exception.WebotException;
import uw.webot.intervene.WebotInterventionChannel;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 会话管理器：管并发名额、空闲回收。注册为 Spring Bean 只是为了随应用关闭；业务里不用注入它，直接 {@link WebotManager#open(String)}。
 * 代理池与验证码不在这里（{@code WebotProxyPool.get}、{@code WebotCaptcha} 都是静态入口）。
 * <p>
 * 用法：{@code WebotManager.open(instanceKey)} 得到会话，用完 {@code close()}（推荐 try-with-resources）；
 * 并发会话数达到 {@code max-sessions} 时 {@code open} 会等 {@code acquire-timeout}，等不到抛 {@link WebotException}。
 * </p>
 *
 * @author axeon
 * @since 1.0.25
 */
public final class WebotManager implements AutoCloseable {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(WebotManager.class);

    /**
     * 当前的管理器：全局一个，由构造方法写入，静态方法都走它。
     */
    private static final AtomicReference<WebotManager> CURRENT = new AtomicReference<>();

    /**
     * 模块配置。
     */
    private final UwWebotProperties props;

    /**
     * 人工介入通道，开给每个会话。
     */
    private final List<WebotInterventionChannel> interventionChannels;

    /**
     * 会话名额，permit 数即 {@code max-sessions}，会话线程结束时归还。
     */
    private final Semaphore slots;

    /**
     * 开着的会话，会话线程结束时自己移除。
     */
    private final Set<WebotSession> sessions = ConcurrentHashMap.newKeySet();

    /**
     * 空闲回收线程；{@code idle-timeout} 为 0 时没有，不回收。
     */
    private final ScheduledExecutorService reaper;

    /**
     * 管理器是否已关闭，关闭后不再开新会话。
     */
    private volatile boolean closed;

    /**
     *
     * @param props         配置
     * @param channels      人工介入通道
     */
    public WebotManager(UwWebotProperties props, List<WebotInterventionChannel> channels) {
        CURRENT.set(this);
        this.props = props;
        this.interventionChannels = List.copyOf(channels);
        this.slots = new Semaphore(props.getMaxSessions());
        long idleMillis = props.getIdleTimeout().toMillis();
        if (idleMillis > 0) {
            reaper = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("webot-reaper").daemon(true).factory());
            long period = Math.min(idleMillis / 2, 30000L);
            reaper.scheduleWithFixedDelay(this::reapIdle, period, period, TimeUnit.MILLISECONDS);
        } else {
            reaper = null;
        }
    }

    /**
     * 当前管理器；还没建过（应用里没有 uw-webot，或被 {@code uw.webot.enabled=false} 关掉）时报错。
     */
    private static WebotManager current() {
        WebotManager manager = CURRENT.get();
        if (manager == null) {
            throw new WebotException("no WebotManager yet: enable uw-webot, or construct one before calling open()");
        }
        return manager;
    }

    /**
     * 打开会话：直连，设备档案按实例标识生成。
     *
     * @param instanceKey 实例标识
     * @return 已就绪的会话，用完必须关闭
     * @throws WebotException             并发会话名额已满，等待超时
     * @throws WebotException             打开失败
     */
    public static WebotSession open(String instanceKey) {
        return open(new WebotSessionConfig(instanceKey, null, null, null));
    }

    /**
     * 打开会话。
     *
     * @param config 会话配置
     * @return 已就绪的会话，用完必须关闭
     * @throws WebotException             并发会话名额已满，等待超时
     * @throws WebotException             打开失败
     */
    public static WebotSession open(WebotSessionConfig config) {
        return current().openSession(config);
    }

    /**
     * 当前管理器打开会话。管理器只能是全局那一个，业务里用静态的 {@link #open(WebotSessionConfig)}。
     */
    private WebotSession openSession(WebotSessionConfig config) {
        if (closed) {
            throw new WebotException("WebotManager is closed");
        }
        try {
            if (!slots.tryAcquire(props.getAcquireTimeout().toMillis(), TimeUnit.MILLISECONDS)) {
                throw new WebotException("session limit " + props.getMaxSessions() + " reached, no slot within "
                        + props.getAcquireTimeout().toMillis() + "ms");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebotException("interrupted waiting for a session slot");
        }
        // 会话线程结束时归还名额并离开管理器（正常关闭、启动失败、空闲回收都走这一处）
        AtomicReference<WebotSession> holder = new AtomicReference<>();
        WebotSession session;
        try {
            session = new WebotSession(props, config, interventionChannels, () -> {
                slots.release();
                sessions.remove(holder.get());
            });
        } catch (RuntimeException e) {
            // 会话线程没起来，没人替它归还名额
            slots.release();
            throw e;
        }
        holder.set(session);
        sessions.add(session);
        // 等名额期间管理器被关了：这个会话没人管了，直接关掉
        if (closed) {
            session.close();
            throw new WebotException("WebotManager is closed");
        }
        return session;
    }

    /**
     * 关闭管理器：停止空闲回收，关闭全部会话。
     */
    @Override
    public void close() {
        closed = true;
        if (reaper != null) {
            reaper.shutdownNow();
        }
        for (WebotSession session : sessions) {
            session.close();
        }
    }

    /**
     * 关掉空闲超过 idle-timeout 的会话；正在执行代码块的会话不算空闲。
     */
    private void reapIdle() {
        long deadline = SystemClock.now() - props.getIdleTimeout().toMillis();
        for (WebotSession session : sessions) {
            try {
                // 正在执行代码块的不算空闲：它的超时可能比 idle-timeout 长
                if (session.isIdle(deadline)) {
                    log.info("Closing idle session [{}]", session.getName());
                    session.close();
                }
            } catch (RuntimeException e) {
                // 定时任务抛异常会让之后的回收都不再执行，所以逐个兜住
                log.warn("Error reaping idle session [{}]: {}", session.getName(), e.toString());
            }
        }
    }

}
