package uw.webot.proxy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.SystemClock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 代理池：同一出口地区的代理端点集合。
 * <p>
 * 只做三件事：按轮询取一个可用端点、按调用方报告的结果记成功或失败、让失败达上限的端点进入冷却。
 * 冷却期满的端点在下次取用或清点时自动恢复。
 * 不做账号与代理的绑定，用哪个代理由调用方决定。
 * </p>
 * <p>
 * 池按名字登记在静态表里：配置了 {@code uw.webot.proxy.pools} 的池由 Spring 实例化时登记，不用 Spring 时自己 new 一个；
 * 业务里用 {@link #get(String)} 按名字取，取到的端点交给会话（{@code WebotSessionConfig.proxy} 或 {@code session.switchProxy}）。
 * </p>
 * <p>
 * 线程安全。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotProxyPool {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(WebotProxyPool.class);

    /**
     * 一个端点的状态：连续失败次数与冷却截止时间。
     */
    private static final class State {

        /**
         * 代理。
         */
        private final WebotProxyEndpoint endpoint;

        /**
         * 连续失败次数，成功一次清零。
         */
        private int failures;

        /**
         * 冷却截止时间，0 表示没有在冷却。
         */
        private long cooldownUntil;

        /**
         * @param endpoint 代理
         */
        private State(WebotProxyEndpoint endpoint) {
            this.endpoint = endpoint;
        }

    }

    /**
     * 全部的池，键为池名；构造即登记，同名覆盖。
     */
    private static final ConcurrentMap<String, WebotProxyPool> POOLS = new ConcurrentHashMap<>();

    /**
     * 池名，只用于日志。
     */
    private final String name;

    /**
     * 进入冷却前的连续失败次数。
     */
    private final int maxFailures;

    /**
     * 冷却时长（毫秒）。
     */
    private final long cooldownMillis;

    /**
     * 全部端点的状态，键为端点序号。
     */
    private final List<State> states = new ArrayList<>();

    /**
     * 端点序号，键为 {@link WebotProxyEndpoint#describe()}。
     */
    private final Map<String, Integer> indexes = new HashMap<>();

    /**
     * 轮询游标。
     */
    private int cursor = 0;

    /**
     *
     * @param name        池名，按它登记与查找
     * @param endpoints   端点
     * @param maxFailures 进入冷却前的连续失败次数
     * @param cooldown    冷却时长
     */
    public WebotProxyPool(String name, List<WebotProxyEndpoint> endpoints, int maxFailures, Duration cooldown) {
        this.name = name;
        this.maxFailures = maxFailures;
        this.cooldownMillis = cooldown.toMillis();
        for (WebotProxyEndpoint endpoint : endpoints) {
            endpoint.validate();
            if (indexes.putIfAbsent(endpoint.describe(), states.size()) == null) {
                states.add(new State(endpoint));
            }
        }
        POOLS.put(name, this);
    }

    /**
     * 按名字取池。
     *
     * @param name 池名，对应 {@code uw.webot.proxy.pools} 下的键
     * @return 代理池，没有这个池返回 null
     */
    public static WebotProxyPool get(String name) {
        return POOLS.get(name);
    }

    /**
     * 取下一个可用端点。冷却中的端点被跳过，冷却期满的端点在此时清除失败计数并恢复。
     *
     * @return 可用端点，池空或全部在冷却时返回 null
     */
    public synchronized WebotProxyEndpoint next() {
        long now = SystemClock.now();
        recoverExpired(now);
        int size = states.size();
        for (int i = 0; i < size; i++) {
            int idx = Math.floorMod(cursor++, size);
            State state = states.get(idx);
            if (state.cooldownUntil <= now) {
                return state.endpoint;
            }
        }
        return null;
    }

    /**
     * 报告端点使用成功：清除失败计数，冷却中的端点立即恢复（复检成功后也用它恢复）。
     *
     * @param endpoint 端点
     */
    public synchronized void reportSuccess(WebotProxyEndpoint endpoint) {
        State state = find(endpoint);
        if (state != null) {
            state.failures = 0;
            state.cooldownUntil = 0;
        }
    }

    /**
     * 报告端点使用失败。连续失败达到上限后进入冷却。
     *
     * @param endpoint 端点
     */
    public synchronized void reportFailure(WebotProxyEndpoint endpoint) {
        State state = find(endpoint);
        if (state == null) {
            return;
        }
        state.failures++;
        if (state.failures >= maxFailures) {
            state.cooldownUntil = SystemClock.now() + cooldownMillis;
            log.warn("Proxy [{}] of pool [{}] entered cooldown for {}ms after {} failures", endpoint.describe(), name, cooldownMillis, state.failures);
        }
    }

    /**
     * 正在冷却的端点，供使用方定时复检后调用 {@link #reportSuccess} 提前恢复。
     *
     * @return 冷却中的端点
     */
    public synchronized List<WebotProxyEndpoint> cooledEndpoints() {
        long now = SystemClock.now();
        List<WebotProxyEndpoint> result = new ArrayList<>();
        for (State state : states) {
            if (state.cooldownUntil > now) {
                result.add(state.endpoint);
            }
        }
        return result;
    }

    /**
     * 取全部端点。
     *
     * @return 全部端点
     */
    public synchronized List<WebotProxyEndpoint> endpoints() {
        List<WebotProxyEndpoint> result = new ArrayList<>();
        for (State state : states) {
            result.add(state.endpoint);
        }
        return result;
    }

    /**
     * 可用端点数量。
     *
     * @return 可用数量
     */
    public synchronized int availableCount() {
        long now = SystemClock.now();
        recoverExpired(now);
        int count = 0;
        for (State state : states) {
            if (state.cooldownUntil <= now) {
                count++;
            }
        }
        return count;
    }

    /**
     * 池名。
     *
     * @return 池名
     */
    public String getName() {
        return name;
    }

    /**
     * 把冷却到期的代理恢复为可用。
     *
     * @param now 当前时间
     */
    private void recoverExpired(long now) {
        for (State state : states) {
            if (state.cooldownUntil > 0 && state.cooldownUntil <= now) {
                state.cooldownUntil = 0;
                state.failures = 0;
            }
        }
    }

    /**
     * 按地址找代理的状态。
     *
     * @param endpoint 代理
     * @return 状态，不在池里返回 null
     */
    private State find(WebotProxyEndpoint endpoint) {
        Integer idx = endpoint == null ? null : indexes.get(endpoint.describe());
        return idx == null ? null : states.get(idx);
    }

}
