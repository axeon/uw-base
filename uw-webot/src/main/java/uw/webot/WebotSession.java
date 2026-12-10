package uw.webot;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Cookie;
import com.microsoft.playwright.options.SameSiteAttribute;
import com.microsoft.playwright.options.WaitUntilState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.DateTools;
import uw.common.util.SystemClock;
import uw.webot.conf.UwWebotProperties;
import uw.webot.exception.WebotClosedException;
import uw.webot.exception.WebotException;
import uw.webot.exception.WebotTimeoutException;
import uw.webot.human.WebotAwait;
import uw.webot.intervene.WebotIntervene;
import uw.webot.intervene.WebotInterventionChannel;
import uw.webot.otp.WebotOtpProvider;
import uw.webot.profile.WebotDeviceProfile;
import uw.webot.profile.WebotFingerprintScript;
import uw.webot.proxy.WebotProxyEndpoint;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 会话：一个实例的一次登录环境，独占一个线程、一个驱动进程、一个浏览器进程。
 * <p>
 * 页面上的操作都在页签上（{@link #mainTab()} 或 {@link #newTab()} 得到的 {@link WebotTab}）：代码块经
 * {@link WebotTab#run(WebotSessionCode)}、{@link WebotTab#exec(WebotSessionConsumer)} 提交，在会话线程上执行；
 * 任意线程都可以提交，同一页签的代码块排队不交错，不同页签的代码块交错执行。会话上只有会话级的事：
 * 开关页签、登录态与换账号、换代理、取验证码、人工介入；验证码在 {@link uw.webot.captcha.WebotCaptcha}，是静态方法。
 * 代码块已经开始执行还超时，说明会话线程被卡住：整个会话被关闭，之后一律抛 {@link WebotClosedException}。
 * </p>
 *
 * @author axeon
 * @since 1.0.25
 */
public final class WebotSession implements AutoCloseable {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(WebotSession.class);

    /**
     * 会话名发号器。
     */
    private static final AtomicLong SEQ = new AtomicLong();

    /**
     * 浏览器默认启动参数里要去掉的那一个：它会让页面检测到自动化。
     */
    private static final String DEFAULT_ARG_AUTOMATION = "--enable-automation";

    /**
     * 会话名，也是会话线程名，日志与证据目录用它区分会话。
     */
    private final String name = "webot-session-" + SEQ.incrementAndGet();

    /**
     * 模块配置。
     */
    private final UwWebotProperties props;

    /**
     * 打开会话时给的参数：实例标识、代理、设备档案、登录态。
     */
    private final WebotSessionConfig config;

    /**
     * 本会话的设备档案（UA、屏幕、显卡等），没指定时按实例标识确定生成。
     */
    private WebotDeviceProfile profile;

    /**
     * 当前账号的实例标识：决定设备档案、截图目录，取验证码与人工介入也按它。{@link #switchUser} 会换掉。
     */
    private volatile String instanceKey;

    /**
     * 代码块的默认超时。
     */
    final Duration runTimeout;

    /**
     * 会话线程收尾后调用：归还名额、离开管理器。
     */
    private final Runnable onClosed;

    /**
     * 人工介入，{@link #intervene()} 返回的就是它。
     */
    private final WebotIntervene intervene;

    /**
     * 证据目录。
     */
    private final Path evidenceDir;

    /**
     * 会话线程，所有驱动调用都在它上面。
     */
    private final Thread ownerThread;

    /**
     * 待执行的代码块，会话线程逐个取。
     */
    private final BlockingQueue<Job<?>> queue = new LinkedBlockingQueue<>();

    /**
     * 会话级操作（开关页签、换代理、导入导出登录态）的锁，不被页签上的长代码块挡住。
     */
    private final ReentrantLock controlLock = new ReentrantLock();

    /**
     * 浏览器就绪时完成，构造方法等它；启动失败时带异常完成。
     */
    private final CompletableFuture<Void> ready = new CompletableFuture<>();

    /**
     * 会话是否已关闭，第一次 close() 置位并负责收尾。
     */
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * 会话线程收尾完成。
     */
    private final CountDownLatch cleaned = new CountDownLatch(1);

    /**
     * 最近一次提交代码块的时间，空闲回收按它判断；0 表示打开之后还没提交过。
     */
    private volatile long lastActiveTime;

    /**
     * 正在等代码块之外的事情的调用方数（取验证码、等人工答复、调用方自己的等待），大于 0 时不算空闲。
     */
    private final AtomicInteger waitingOn = new AtomicInteger();

    /**
     * 当前代理，null 为直连。
     */
    private volatile WebotProxyEndpoint proxy;

    /**
     * 会话线程正在执行的代码块，空档为 null。
     */
    private volatile Job<?> currentJob;

    /**
     * 主页签，浏览器就绪后创建。
     */
    private volatile WebotTab mainTab;

    /**
     * 驱动，仅会话线程读写。
     */
    private Playwright playwright;

    /**
     * 浏览器进程。
     */
    private Browser browser;

    /**
     * 浏览器上下文，页签都开在它里面；换代理时整个重建。
     */
    private BrowserContext context;

    /**
     * 浏览器版本号，UA-CH 按它填。
     */
    private String browserVersion = "";

    /**
     * 页签序号发号器，页签标识用。
     */
    private int nextTabIndex;

    /**
     * 开着的页签。
     */
    private final List<WebotTab> tabs = new ArrayList<>();

    /**
     * 排队中的一个代码块。
     */
    private static final class Job<T> {

        /**
         * 代码块所在的页签；会话级操作为 null。
         */
        private final WebotTab tab;

        /**
         * 代码块。
         */
        private final WebotSessionCode<T> code;

        /**
         * 结果，会话线程完成后提交方才返回。
         */
        private final CompletableFuture<Object> future = new CompletableFuture<>();

        /**
         * 调用方已经不等了，不再执行。
         */
        private volatile boolean dropped;

        /**
         * @param tab  代码块所在的页签；会话级操作为 null
         * @param code 代码块
         */
        private Job(WebotTab tab, WebotSessionCode<T> code) {
            this.tab = tab;
            this.code = code;
        }

    }

    WebotSession(UwWebotProperties props, WebotSessionConfig config, List<WebotInterventionChannel> interventionChannels,
                 Runnable onClosed) {
        this.props = props;
        this.config = config;
        this.proxy = config.proxy();
        this.instanceKey = config.instanceKey();
        this.profile = config.profile() != null ? config.profile() : WebotDeviceProfile.of(instanceKey, null, null);
        this.runTimeout = props.getSession().getRunTimeout();
        this.onClosed = onClosed;
        this.intervene = new WebotIntervene(this, interventionChannels, props.getIntervention().getTimeout());
        this.evidenceDir = Path.of(props.getEvidence().getDir());
        this.ownerThread = Thread.ofPlatform().name(name).daemon(true).start(this::loop);
        try {
            ready.get(props.getSession().getOpenTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            close();
            throw new WebotException("failed to open session [" + name + "]: timeout", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw new WebotException("failed to open session [" + name + "]: " + cause.getMessage(), cause);
        }
    }

    // ==================== 页签 ====================

    /**
     * 会话自带的主页签。
     *
     * @return 主页签
     */
    public WebotTab mainTab() {
        ensureOpen();
        return mainTab;
    }

    /**
     * 新开一个页签。
     *
     * @return 新页签
     * @throws uw.webot.exception.WebotException 页签数达到 {@code session.max-tabs}
     */
    public WebotTab newTab() {
        return control(page -> {
            if (tabs.size() >= props.getSession().getMaxTabs()) {
                throw new WebotException("tab limit " + props.getSession().getMaxTabs() + " reached in session [" + name + "]");
            }
            WebotTab tab = new WebotTab(this, nextTabIndex++);
            tab.page = newPage(tab);
            tabs.add(tab);
            return tab;
        });
    }

    /**
     * 当前打开的页签。
     *
     * @return 页签
     */
    public List<WebotTab> tabs() {
        return control(page -> List.copyOf(tabs));
    }

    /**
     * 提交一个会话级操作并等结果。走控制锁，不会被页签上的长代码块挡住；代码块收到的 page 恒为 null。
     */
    private <T> T control(WebotSessionCode<T> code) {
        return execute(null, runTimeout, code);
    }

    /**
     * 关掉页签并把它从页签列表里拿掉。主页签也可以关，关了之后 {@link #mainTab()} 不可再用。
     *
     * @param tab 页签
     */
    void closeTab(WebotTab tab) {
        control(page -> {
            tab.closeSilently();
            tabs.remove(tab);
            return null;
        });
    }

    // ==================== 登录态与代理 ====================

    /**
     * 导出登录态（storageState JSON，含 Cookie 与 localStorage）。含登录凭据，按敏感数据保存。
     *
     * @return storageState JSON
     */
    public String exportState() {
        return control(page -> context.storageState(new BrowserContext.StorageStateOptions().setIndexedDB(true)));
    }

    /**
     * 导入登录态，之后免登录。会重建 Context：页签句柄不变，页面自动导航回原来的地址。
     *
     * @param storageStateJson {@link #exportState()} 导出的 JSON
     * @throws WebotException JSON 不合法；会话随之关闭
     */
    public void importState(String storageStateJson) {
        control(page -> {
            rebuildContext(proxy, storageStateJson);
            return null;
        });
    }

    /**
     * 换代理，登录态带过去。会重建 Context：页签句柄不变，页面自动导航回原来的地址；新代理不通时导航失败，页面停在空白页。
     *
     * @param endpoint    新代理，null 表示直连
     * @throws WebotException 新代理不合法；会话随之关闭
     */
    public void switchProxy(WebotProxyEndpoint endpoint) {
        control(page -> {
            rebuildContext(endpoint, context.storageState(new BrowserContext.StorageStateOptions().setIndexedDB(true)));
            return null;
        });
    }

    /**
     * 在同一个驱动、同一个浏览器里换成另一个账号：按新的实例标识重建设备档案，带上它的登录态重建 Context。
     * 不新起进程，只重建 Context（几十毫秒）。页签句柄不变，页面变成空白页：上一个账号的页面不保留，需要重新导航。
     * <p>
     * 同一个账号的登录态过期后重新导入用 {@link #importState}，它会保留实例标识与设备档案，并把页面导航回去。
     * </p>
     *
     * @param instanceKey     新账号的实例标识
     * @param storageStateJson 新账号的登录态（{@link #exportState()} 导出的 JSON），没有登录态传 null
     * @throws WebotException 登录态不合法；会话随之关闭
     */
    public void switchUser(String instanceKey, String storageStateJson) {
        control(page -> {
            for (WebotTab tab : tabs) {
                tab.navigated(null);
            }
            this.instanceKey = instanceKey;
            this.profile = WebotDeviceProfile.of(instanceKey, null, null);
            rebuildContext(proxy, storageStateJson);
            return null;
        });
    }

    /**
     * 给主页签当前站点的域加 Cookie，使用方是验证码工具的 {@code solveToken}。
     *
     * @param cookies Cookie 名值
     */
    public void addCookies(Map<String, String> cookies) {
        if (cookies.isEmpty()) {
            return;
        }
        control(page -> {
            String host = URI.create(mainTab.page.url()).getHost();
            List<Cookie> list = new ArrayList<>();
            cookies.forEach((key, value) -> list.add(
                    new Cookie(key, value).setDomain(host).setPath("/").setSameSite(SameSiteAttribute.LAX)));
            context.addCookies(list);
            return null;
        });
    }

    /**
     * 当前代理。
     *
     * @return 代理，直连时为 null
     */
    public WebotProxyEndpoint proxy() {
        return proxy;
    }

    // ==================== 工具 ====================

    /**
     * 取这个实例的验证码：来源没拿到就每 2 秒再取一次。
     *
     * @param provider 验证码来源，程序自己实现，调用时传入
     * @param timeout  最长等待时间
     * @return 验证码
     * @throws WebotTimeoutException 超时仍未收到
     * @throws WebotException        等待中被中断
     */
    public String otp(WebotOtpProvider provider, Duration timeout) {
        return waitingOn(() -> {
            long timeoutMillis = timeout.toMillis();
            long deadline = SystemClock.now() + timeoutMillis;
            while (true) {
                String code = provider.fetch(instanceKey);
                if (code != null && !code.isBlank()) {
                    return code;
                }
                if (SystemClock.now() >= deadline) {
                    throw new WebotTimeoutException("timeout (" + timeoutMillis + "ms) waiting for otp of ["
                            + instanceKey + "]");
                }
                WebotAwait.pause(Math.min(2000, deadline - SystemClock.now()));
            }
        });
    }

    /**
     * 在 {@code action} 执行期间会话不算空闲：用于等代码块之外的事情（取验证码、等人工答复、调用方自己的长等待），
     * 这期间没有代码块提交，否则会被空闲回收在等待中途关掉。
     *
     * @param action 要执行的事
     * @param <T>    返回类型
     * @return {@code action} 的返回值
     */
    public <T> T waitingOn(Supplier<T> action) {
        waitingOn.incrementAndGet();
        try {
            return action.get();
        } finally {
            waitingOn.decrementAndGet();
        }
    }

    /**
     * 人工介入。
     *
     * @return 人工介入
     */
    public WebotIntervene intervene() {
        return intervene;
    }

    /**
     * 会话是否还开着。打开失败、被关闭、代码块卡死、浏览器崩溃之后都是 false，之后的调用抛
     * {@link WebotClosedException}，需要重新 {@code open}。
     *
     * @return 是否开着
     */
    public boolean isOpen() {
        return ready.isDone() && !closed.get();
    }

    /**
     * 是否空闲：提交过代码块、没有代码块在执行、没有调用方在等代码块之外的事，且距上次提交代码块已超过截止时间。
     * 打开之后一直没提交过代码块的会话不算空闲：它可能正等着业务流程的第一步。
     */
    boolean isIdle(long deadline) {
        return lastActiveTime > 0 && currentJob == null && waitingOn.get() == 0 && lastActiveTime < deadline;
    }

    /**
     * 会话名，全局唯一，日志里按它对应。
     *
     * @return 会话名
     */
    public String getName() {
        return name;
    }

    /**
     * 实例标识。
     *
     * @return 实例标识
     */
    public String getInstanceKey() {
        return instanceKey;
    }

    // ==================== 关闭 ====================

    /**
     * 关闭会话，释放线程、驱动与浏览器。可重复调用。会话线程 5 秒内没有收尾就另起线程关掉驱动，
     * 再最多等 15 秒；仍没结束只记一条告警。
     */
    @Override
    public void close() {
        boolean first = closed.compareAndSet(false, true);
        ownerThread.interrupt();
        if (Thread.currentThread() == ownerThread) {
            return;
        }
        awaitCleaned(5000);
        if (first && !awaitDone()) {
            forceStop();
            awaitCleaned(15000);
        }
        if (!awaitDone()) {
            log.warn("Session [{}] did not terminate, driver process may be left behind", name);
        }
    }

    // ==================== 会话线程 ====================

    /**
     * 会话线程主体：启动浏览器，然后逐个执行排队的代码块，直到会话关闭，最后清理。
     */
    private void loop() {
        try {
            playwright = Playwright.create();
            browser = playwright.chromium().launch(launchOptions());
            browserVersion = browser.version();
            context = newContext(proxy, config.storageState());
            WebotTab main = new WebotTab(this, nextTabIndex++);
            main.page = newPage(main);
            tabs.add(main);
            mainTab = main;
            ready.complete(null);
            log.info("Session [{}] opened: chromium {}", name, browserVersion);
            while (!closed.get()) {
                Job<?> job = queue.poll(500, TimeUnit.MILLISECONDS);
                if (job != null && !job.dropped) {
                    currentJob = job;
                    runJob(job);
                    currentJob = null;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            if (!ready.isDone()) {
                ready.completeExceptionally(t);
            } else {
                log.warn("Session [{}] aborted: {}", name, t.toString());
            }
        } finally {
            closed.set(true);
            failPending();
            try {
                cleanup();
            } finally {
                // 清理出错也要交代：否则 close() 白等，名额不归还
                cleaned.countDown();
                onClosed.run();
            }
        }
    }

    /**
     * 在会话线程上执行一个代码块，结果或异常交还给提交方。
     *
     * @param job 代码块
     */
    private void runJob(Job<?> job) {
        try {
            Page page = job.tab == null ? null : job.tab.page;
            job.future.complete(job.code.run(page));
        } catch (Throwable t) {
            job.future.completeExceptionally(t);
        }
    }

    /**
     * 提交一个代码块并等结果。{@code tab} 为 null 表示会话级操作，走控制锁，可以在页签上的长代码块执行期间进行。
     */
    <T> T execute(WebotTab tab, Duration timeout, WebotSessionCode<T> code) {
        ensureOpen();
        if (tab != null) {
            tab.ensureOpen();
        }
        lastActiveTime = SystemClock.now();
        // 会话线程上提交的（代码块内部再提交）：直接执行，不然会自己等自己
        if (Thread.currentThread() == ownerThread) {
            return code.run(tab == null ? null : tab.page);
        }
        long timeoutMillis = timeout.toMillis();
        ReentrantLock lock = tab == null ? controlLock : tab.lock;
        boolean locked;
        try {
            locked = lock.tryLock(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebotException("interrupted waiting for session [" + name + "]", e);
        }
        if (!locked) {
            throw new WebotTimeoutException("timeout (" + timeoutMillis + "ms) waiting for [" + tab + "], another code block holds it");
        }
        try {
            if (tab != null) {
                tab.ensureOpen();
            }
            Job<T> job = new Job<>(tab, code);
            queue.offer(job);
            if (!isOpen()) {
                failPending();
            }
            try {
                @SuppressWarnings("unchecked")
                T result = (T) job.future.get(timeoutMillis, TimeUnit.MILLISECONDS);
                return result;
            } catch (TimeoutException e) {
                job.dropped = true;
                // 已经开始执行还超时：会话线程被这一个代码块卡住了，关闭整个会话
                boolean stuck = currentJob == job;
                if (stuck) {
                    log.warn("Code block on tab [{}] still running after {}ms, closing session [{}]", tab, timeoutMillis, name);
                    close();
                }
                throw new WebotTimeoutException("timeout (" + timeoutMillis + "ms) running code block on tab [" + tab + "]");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new WebotException(String.valueOf(cause), cause);
            } catch (InterruptedException e) {
                job.dropped = true;
                Thread.currentThread().interrupt();
                throw new WebotException("interrupted waiting for session [" + name + "]", e);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 把无返回值的代码块包成有返回值的。
     *
     * @param code 代码块
     * @return 返回 null 的代码块
     */
    static WebotSessionCode<Void> consumer(WebotSessionConsumer code) {
        return page -> {
            code.run(page);
            return null;
        };
    }

    /**
     * 会话已关闭则抛异常。
     *
     * @throws WebotClosedException 会话已关闭
     */
    private void ensureOpen() {
        if (!isOpen()) {
            throw new WebotClosedException("Session [" + name + "] is closed");
        }
    }

    /**
     * 浏览器启动参数：去掉自动化标记、带屏幕尺寸与 no-sandbox 配置。
     *
     * @return 启动参数
     */
    private BrowserType.LaunchOptions launchOptions() {
        UwWebotProperties.BrowserProperties browserProps = props.getBrowser();
        List<String> args = new ArrayList<>(List.of("--disable-blink-features=AutomationControlled", "--disable-dev-shm-usage"));
        if (browserProps.isNoSandbox()) {
            args.add("--no-sandbox");
        }
        args.addAll(browserProps.getArgs());
        BrowserType.LaunchOptions options = new BrowserType.LaunchOptions()
                .setHeadless(browserProps.isHeadless())
                .setChromiumSandbox(!browserProps.isNoSandbox())
                .setArgs(args)
                .setIgnoreDefaultArgs(List.of(DEFAULT_ARG_AUTOMATION))
                .setTimeout(props.getSession().getOpenTimeout().toMillis());
        if (UwWebotProperties.BrowserProperties.Channel.CHROMIUM.equalsIgnoreCase(browserProps.getChannel())) {
            options.setChannel(UwWebotProperties.BrowserProperties.Channel.CHROMIUM);
        }
        return options;
    }

    /**
     * 建浏览器上下文：带代理、设备档案、默认超时与指纹脚本。
     *
     * @param endpoint     代理，null 为直连
     * @param storageState 登录态，null 为不带
     * @return 上下文
     */
    private BrowserContext newContext(WebotProxyEndpoint endpoint, String storageState) {
        long actionTimeout = props.getSession().getActionTimeout().toMillis();
        Browser.NewContextOptions options = new Browser.NewContextOptions()
                .setUserAgent(profile.userAgent(WebotDeviceProfile.majorOf(browserVersion)))
                .setViewportSize(profile.screenWidth(), profile.viewportHeight())
                .setScreenSize(profile.screenWidth(), profile.screenHeight())
                .setLocale(profile.locale())
                .setTimezoneId(profile.timezone())
                .setAcceptDownloads(true);
        if (endpoint != null) {
            options.setProxy(endpoint.toPlaywright());
        }
        if (storageState != null) {
            options.setStorageState(storageState);
        }
        BrowserContext created = browser.newContext(options);
        created.setDefaultTimeout(actionTimeout);
        created.setDefaultNavigationTimeout(actionTimeout);
        created.addInitScript(WebotFingerprintScript.build(profile));
        return created;
    }

    /**
     * 建页面，并通过 CDP 改写 UA-CH。
     *
     * @param tab 页面所属的页签，记下它的导航地址
     * @return 页面
     */
    private Page newPage(WebotTab tab) {
        Page page = context.newPage();
        // 只记主框架的导航：子框架的地址不是页签打开的地址
        page.onFrameNavigated(frame -> {
            if (frame.parentFrame() == null) {
                tab.navigated(frame.url());
            }
        });
        // UA-CH 只能用 CDP 改，否则 navigator.userAgentData 仍带着 HeadlessChrome
        // 这个 CDP 会话不主动断开：断开会把 UA 覆盖一起撤掉；它跟着页面走，页面关闭时随之释放
        context.newCDPSession(page).send("Emulation.setUserAgentOverride", userAgentOverride());
        return page;
    }

    /**
     * CDP 改写 UA 用的参数：UA、语言、平台与 UA-CH 品牌列表。
     *
     * @return 参数
     */
    private JsonObject userAgentOverride() {
        JsonObject metadata = new JsonObject();
        metadata.add("brands", brands(String.valueOf(WebotDeviceProfile.majorOf(browserVersion))));
        JsonArray full = new JsonArray();
        full.add(brand("Chromium", browserVersion));
        full.add(brand("Google Chrome", browserVersion));
        metadata.add("fullVersionList", full);
        metadata.addProperty("fullVersion", browserVersion);
        metadata.addProperty("platform", profile.uaChPlatform());
        metadata.addProperty("platformVersion", "15.0.0");
        metadata.addProperty("architecture", "x86");
        metadata.addProperty("model", "");
        metadata.addProperty("mobile", false);
        metadata.addProperty("bitness", "64");
        metadata.addProperty("wow64", false);
        JsonObject params = new JsonObject();
        params.addProperty("userAgent", profile.userAgent(WebotDeviceProfile.majorOf(browserVersion)));
        params.addProperty("acceptLanguage", profile.locale());
        params.addProperty("platform", profile.platform());
        params.add("userAgentMetadata", metadata);
        return params;
    }

    /**
     * UA-CH 品牌列表。
     *
     * @param major Chrome 主版本号
     * @return 品牌列表
     */
    private static JsonArray brands(String major) {
        JsonArray brands = new JsonArray();
        brands.add(brand("Not/A)Brand", "8"));
        brands.add(brand("Chromium", major));
        brands.add(brand("Google Chrome", major));
        return brands;
    }

    /**
     * UA-CH 里的一项品牌。
     *
     * @param name    品牌名
     * @param version 版本
     * @return 品牌
     */
    private static JsonObject brand(String name, String version) {
        JsonObject brand = new JsonObject();
        brand.addProperty("brand", name);
        brand.addProperty("version", version);
        return brand;
    }

    /**
     * 换代理、导入登录态：带着登录态重建 Context，每个页签换一个新页面并导航回原来的地址。
     */
    private void rebuildContext(WebotProxyEndpoint endpoint, String storageState) {
        // 从这里出任何异常都会关会话，所以先把页签的页面清掉再动 Context
        for (WebotTab tab : tabs) {
            tab.page = null;
        }
        try {
            context.close();
            proxy = endpoint;
            context = newContext(endpoint, storageState);
            for (WebotTab tab : tabs) {
                tab.page = newPage(tab);
                restore(tab);
            }
        } catch (RuntimeException e) {
            // 旧 Context 关不上或新的建不起来、页签的页面已经没了：会话已经半坏，留着只会让后面的代码块拿到空页面
            log.warn("Session [{}] aborted while rebuilding context: {}", name, e.toString());
            closed.set(true);
            failPending();
            throw new WebotException("session [" + name + "] was closed: context rebuild failed", e);
        }
        log.info("Session [{}] context rebuilt, proxy={}", name, endpoint == null ? "direct" : endpoint.describe());
    }

    /**
     * 关驱动与浏览器，驱动关不掉也不让异常跑出去。
     */
    private void cleanup() {
        // close() 已先中断了本线程，带中断标志调 Playwright 可能直接报错，所以整段兜住
        try {
            for (WebotTab tab : tabs) {
                tab.closeSilently();
            }
            if (context != null) {
                context.close();
            }
        } catch (RuntimeException e) {
            log.debug("Error closing context of session [{}]: {}", name, e.toString());
        }
        try {
            if (browser != null && browser.isConnected()) {
                browser.close();
            }
            if (playwright != null) {
                playwright.close();
            }
        } catch (RuntimeException e) {
            log.warn("Error closing browser of session [{}]: {}", name, e.toString());
        }
        log.info("Session [{}] closed", name);
    }

    /**
     * 让还在排队的代码块全部以"会话已关闭"失败。
     */
    private void failPending() {
        for (Job<?> job : queue) {
            job.future.completeExceptionally(new WebotClosedException("Session [" + name + "] is closed"));
        }
    }

    /**
     * 重建 Context 之后把页签原来打开的页面导航回去。新代理不通时导航失败，页面停在空白页，交给调用方处理。
     *
     * @param tab 页签
     */
    private void restore(WebotTab tab) {
        String url = tab.getUrl();
        if (url == null) {
            return;
        }
        try {
            // 只等到 DOM 就绪：不少页面有长连接或不结束的请求，等 load 会等到超时
            tab.page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            log.info("Session [{}] tab [{}] restored to {}", name, tab.getTabId(), url);
        } catch (RuntimeException e) {
            log.warn("Session [{}] tab [{}] cannot restore {}: {}", name, tab.getTabId(), url, e.toString());
        }
    }

    /**
     * 会话线程卡住时，另起一个线程去关驱动：驱动进程退出，卡着的调用随之报错。
     */
    private void forceStop() {
        Thread stopper = Thread.ofPlatform().name(name + "-stopper").daemon(true).start(() -> {
            try {
                playwright.close();
            } catch (RuntimeException e) {
                log.warn("Error force-stopping driver of session [" + name + "]: {}", e.toString());
            }
        });
        try {
            stopper.join(15000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 等会话线程收尾，最多等给定时间。
     *
     * @param millis 最长等待时间（毫秒）
     */
    private void awaitCleaned(long millis) {
        try {
            cleaned.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 会话线程是否已收尾。
     *
     * @return 是否已收尾
     */
    private boolean awaitDone() {
        return cleaned.getCount() == 0;
    }

    /**
     * 去掉路径分隔符等不能当文件名的字符，中文等文字保留。
     */
    private static String safeName(String text) {
        return text.replaceAll("[^\\p{L}\\p{N}._-]", "_");
    }

    /**
     * 截图落盘：{@code 证据目录 / 日期 / 实例标识 / 时间戳-证据名.png}。
     *
     * @param evidenceName 证据名
     * @param png          PNG 字节
     * @return 文件路径
     */
    String saveEvidence(String evidenceName, byte[] png) {
        Date now = SystemClock.nowDate();
        Path target = evidenceDir.resolve(DateTools.dateToString(now, "yyyy-MM-dd"))
                .resolve(safeName(instanceKey))
                .resolve(now.getTime() + "-" + safeName(evidenceName) + ".png");
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, png);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return target.toString();
    }

}
