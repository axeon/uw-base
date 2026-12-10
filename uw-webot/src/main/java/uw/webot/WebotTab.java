package uw.webot;

import com.microsoft.playwright.Download;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.SystemClock;
import uw.webot.exception.WebotException;
import uw.webot.exception.WebotTimeoutException;
import uw.webot.exception.WebotClosedException;
import uw.webot.exception.WebotUncertainException;
import uw.webot.proxy.WebotProxyErrors;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 页签句柄：一个浏览器页面。
 * <p>
 * 页面上的操作都在这里：提交代码块（{@code run} / {@code exec}）、带留证的步骤（{@code step} / {@code commit}）、
 * 拟人操作（{@link uw.webot.human.WebotHuman}，静态方法）。句柄可以在任何线程、任何地方使用。每次提交的代码块整体在会话线程上执行，
 * 同一页签的代码块之间不会交错，不同页签之间交错执行。
 * 代码块里带出去的 Page、Locator 对象不能在代码块外使用。
 * </p>
 * <p>
 * 取值：代码块里 {@code return} 什么，{@code run()} 就返回什么。
 * 单个表达式的写法用 {@code run} 或 {@code exec} 都只有一个候选方法，不会歧义。
 * </p>
 *
 * @author axeon
 * @since 1.0.25
 */
public final class WebotTab implements AutoCloseable {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(WebotTab.class);

    /**
     * 所属会话。
     */
    private final WebotSession session;

    /**
     * 页签标识，如 {@code webot-session-3:tab-1}，证据文件名与日志用它。
     */
    private final String tabId;

    /**
     * 页签锁：同一页签的代码块不交错，由提交代码块的调用方线程持有。
     */
    final ReentrantLock lock = new ReentrantLock();

    /**
     * 当前页面，仅会话线程读写。换 Context 后会被替换成新的空白页。
     */
    volatile Page page;

    /**
     * {@link #download} 里两段等待的总时间比代码块超时少这么多（毫秒），保证是里面的等待先到点。
     */
    private static final long WAIT_MARGIN = 500;

    /**
     * 页签是否已关闭。
     */
    private volatile boolean closed;

    /**
     * 最近一次导航到的地址；空白页为 null。
     */
    private volatile String url;

    WebotTab(WebotSession session, int index) {
        this.session = session;
        this.tabId = session.getName() + ":tab-" + index;
    }

    /**
     * 所属会话。
     *
     * @return 会话
     */
    public WebotSession session() {
        return session;
    }

    /**
     * 执行代码块，有返回值。
     *
     * @param code 代码块
     * @param <T>  返回类型
     * @return 代码块的返回值
     */
    public <T> T run(WebotSessionCode<T> code) {
        return session.execute(this, session.runTimeout, code);
    }

    /**
     * 执行代码块，有返回值，指定超时。
     *
     * @param timeout 超时
     * @param code    代码块
     * @param <T>     返回类型
     * @return 代码块的返回值
     */
    public <T> T run(Duration timeout, WebotSessionCode<T> code) {
        return session.execute(this, timeout, code);
    }

    /**
     * 执行代码块，无返回值。
     *
     * @param code 代码块
     */
    public void exec(WebotSessionConsumer code) {
        session.execute(this, session.runTimeout, session.consumer(code));
    }

    /**
     * 执行代码块，无返回值，指定超时。
     *
     * @param timeout 超时
     * @param code    代码块
     */
    public void exec(Duration timeout, WebotSessionConsumer code) {
        session.execute(this, timeout, session.consumer(code));
    }

    /**
     * 执行一步：成了记一行日志，失败时截图留证，异常原样抛出。
     *
     * @param stepName 步骤名，出现在日志与截图文件名里
     * @param code     代码块
     * @param <T>      返回类型
     * @return 代码块的返回值
     */
    public <T> T step(String stepName, WebotSessionCode<T> code) {
        long start = SystemClock.now();
        try {
            T result = run(code);
            log.info("Step [{}] {} ok, {}ms", tabId, stepName, SystemClock.elapsedMillis(start));
            return result;
        } catch (RuntimeException e) {
            log.warn("Step [{}] {} failed, {}ms: {}", tabId, stepName, SystemClock.elapsedMillis(start), e.toString());
            captureEvidence(stepName + "-failed");
            throw e;
        }
    }

    /**
     * 执行一步，无返回值。
     *
     * @param stepName 步骤名
     * @param code     代码块
     */
    public void execStep(String stepName, WebotSessionConsumer code) {
        step(stepName, session.consumer(code));
    }

    /**
     * 执行提交类步骤（下单、支付确认等）并留证：提交前截一张图，成功后再截一张，失败时截到的图带 {@code -failed}。
     * <p>
     * 提交已经开始、结果回来之前会话被关闭（代码块卡死超时）或浏览器连接断开时，操作可能已经生效，
     * 抛 {@link WebotUncertainException}：调用方必须先对账，再决定是否重发。此时会话已经没了，截不到图，
     * 留证只有提交前的那一张。其余失败抛原始异常，重发是安全的。
     * </p>
     *
     * @param stepName 步骤名
     * @param code     代码块
     */
    public void commit(String stepName, WebotSessionConsumer code) {
        String before = captureEvidence(stepName + "-before");
        try {
            exec(code);
            log.info("Commit [{}] {} ok: {}, {}", tabId, stepName, before, captureEvidence(stepName + "-after"));
        } catch (RuntimeException e) {
            // 还没轮到执行就被关掉不算：操作没发出去
            boolean sent = !(e instanceof WebotClosedException);
            boolean uncertain = sent && (!session.isOpen() || WebotProxyErrors.isConnectionLost(e));
            // 结果未知时会话已经没了，截不到图：留证只有提交前的那一张
            String evidence = uncertain ? before : before + ", " + captureEvidence(stepName + "-failed");
            log.warn("Commit [{}] {} {}: {}", tabId, stepName, uncertain ? "uncertain" : "failed", evidence, e);
            if (uncertain) {
                throw new WebotUncertainException(stepName, "commit [" + stepName + "] result is unknown, reconcile before retrying", e);
            }
            throw e;
        }
    }

    /**
     * 整页截图留证。
     *
     * @param evidenceName 证据名，用作文件名的一部分
     * @return 截图文件路径，页面已经不可用时为 null
     */
    public String captureEvidence(String evidenceName) {
        if (isClosed()) {
            return null;
        }
        try {
            byte[] png = run(page -> page.screenshot(new Page.ScreenshotOptions().setFullPage(true)));
            return session.saveEvidence(evidenceName, png);
        } catch (RuntimeException e) {
            // 多半是页面正在跳转或会话正在关闭：留证失败不该盖住真正的失败原因
            log.debug("Cannot capture evidence [{}] on tab [{}]: {}", evidenceName, tabId, e.toString());
            return null;
        }
    }

    /**
     * 关闭页签。之后句柄不可再用。
     */
    @Override
    public void close() {
        if (closed || !session.isOpen()) {
            return;
        }
        closed = true;
        try {
            session.closeTab(this);
        } catch (RuntimeException e) {
            log.warn("Error closing tab [{}]: {}", tabId, e.toString());
        }
    }

    /**
     * 点击一个会触发下载的元素，把下载的文件存到指定位置。
     * <p>
     * 点击与等待下载在同一个代码块里，中间不会插进别的代码块。等待用的是 Playwright 自己的 {@code waitForDownload}：
     * Playwright 的事件只在会话线程上的 Playwright 调用过程中派发，换成别的等法（队列、Future）事件就进不来。
     * </p>
     *
     * @param selector 触发下载的元素（如"导出"按钮）的 CSS 选择器
     * @param target   保存位置，目录要先建好；文件已存在会被覆盖
     * @param timeout  从点击到下载完成的时间上限：其中等元素可点最多占四分之一，其余留给下载开始
     * @return 保存后的文件
     * @throws uw.webot.exception.WebotTimeoutException 规定时间内没有下载完成；会话不受影响，可以继续用
     */
    public Path download(String selector, Path target, Duration timeout) {
        long timeoutMillis = timeout.toMillis();
        // 里面两段等待加起来不超过"代码块超时减去余量"：先让里面的等待到点，抛出来的是超时异常、会话还能用；
        // 要是外层代码块先到点，会话线程会被当成卡死，整个会话被关掉
        long waitMillis = Math.max(4, timeoutMillis - WAIT_MARGIN);
        long clickMillis = Math.max(1, waitMillis / 4);
        long downloadMillis = waitMillis - clickMillis;
        try {
            return run(timeout, page -> {
                Download download = page.waitForDownload(
                        new Page.WaitForDownloadOptions().setTimeout(downloadMillis),
                        () -> page.locator(selector).first().click(new Locator.ClickOptions().setTimeout(clickMillis)));
                download.saveAs(target);
                return target;
            });
        } catch (TimeoutError e) {
            throw new WebotTimeoutException("timeout (" + timeoutMillis + "ms) waiting for download from [" + selector + "]");
        }
    }

    /**
     * 会话线程上直接关掉页面。
     */
    void closeSilently() {
        closed = true;
        Page current = page;
        page = null;
        if (current != null) {
            current.close();
        }
    }

    /**
     * 页面当前打开的地址，不需要提交代码块就能读。
     *
     * @return 地址，空白页为 null
     */
    public String getUrl() {
        return url;
    }

    /**
     * 会话线程在每次导航后调用，记下当前地址。
     *
     * @param target 导航到的地址；空白页清空，打不开时的错误页不记
     */
    void navigated(String target) {
        // 打不开页面时浏览器给出的是 chrome-error://chromewebdata/，不是页签真正打开的地址，保留上一次的
        if (target == null || target.isBlank() || "about:blank".equals(target)) {
            url = null;
        } else if (!target.startsWith("chrome-error://")) {
            url = target;
        }
    }

    /**
     * 页签已关闭则抛异常。
     *
     * @throws WebotClosedException 页签已关闭
     */
    void ensureOpen() {
        if (closed) {
            throw new WebotClosedException("Tab [" + tabId + "] is closed");
        }
    }

    /**
     * 页签 ID，形如 {@code webot-session-3:tab-1}，日志里按它对应。
     *
     * @return 页签 ID
     */
    public String getTabId() {
        return tabId;
    }

    /**
     * 页签是否已关闭（会话关闭时所有页签都算关闭）。
     *
     * @return 是否已关闭
     */
    public boolean isClosed() {
        return closed || !session.isOpen();
    }

    /**
     * 页签标识。
     *
     * @return 页签标识
     */
    @Override
    public String toString() {
        return tabId;
    }

}
