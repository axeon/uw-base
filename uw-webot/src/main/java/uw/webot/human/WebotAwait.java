package uw.webot.human;

import com.microsoft.playwright.Page;
import uw.common.util.SystemClock;
import uw.webot.WebotSession;
import uw.webot.WebotTab;
import uw.webot.exception.WebotTimeoutException;
import uw.webot.exception.WebotException;
import uw.webot.exception.WebotClosedException;

import java.time.Duration;
import java.util.function.Function;

/**
 * 条件等待：每隔一小段时间在页签上检查一次条件，满足即返回。
 * <p>
 * 检查代码块本身受 Playwright 默认超时（{@code session.action-timeout}）约束。
 * 两次检查之间的睡眠发生在调用方线程，不占用会话线程，其他页签照常执行。
 * 条件代码块抛出的运行时异常按"未满足"处理，只有会话关闭会立即中断等待。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class WebotAwait {

    /**
     * 默认检查间隔。
     */
    private static final Duration POLL_INTERVAL = Duration.ofMillis(200);

    /**
     * 只有静态方法。
     */
    private WebotAwait() {
    }

    /**
     * 等到条件成立。
     *
     * @param tab       页签
     * @param condition 条件描述，超时异常里带出
     * @param check     检查代码块，返回是否成立
     * @param timeout   最长等待时间
     * @throws WebotTimeoutException 超时仍未成立
     */
    public static void until(WebotTab tab, String condition, Function<Page, Boolean> check, Duration timeout) {
        long timeoutMillis = timeout.toMillis();
        long deadline = SystemClock.now() + timeoutMillis;
        while (true) {
            if (met(tab, check)) {
                return;
            }
            if (SystemClock.now() >= deadline) {
                throw new WebotTimeoutException("timeout (" + timeoutMillis + "ms) waiting for [" + condition + "]");
            }
            pause(POLL_INTERVAL.toMillis());
        }
    }

    /**
     * 睡眠一段时间，框架内部等待都用它：调用方线程被中断时恢复中断标志并抛异常，不会带着中断标志继续跑。
     *
     * @param millis 毫秒
     * @throws WebotException 等待中被中断
     */
    public static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebotException("interrupted while waiting", e);
        }
    }

    /**
     * 等到元素可见。
     *
     * @param tab      页签
     * @param selector CSS 选择器
     * @param timeout  最长等待时间
     * @throws WebotTimeoutException 超时仍不可见
     */
    public static void visible(WebotTab tab, String selector, Duration timeout) {
        until(tab, "element [" + selector + "] visible", page -> page.locator(selector).first().isVisible(), timeout);
    }

    /**
     * 等到元素不可见或消失。
     *
     * @param tab      页签
     * @param selector CSS 选择器
     * @param timeout  最长等待时间
     * @throws WebotTimeoutException 超时仍可见
     */
    public static void hidden(WebotTab tab, String selector, Duration timeout) {
        until(tab, "element [" + selector + "] hidden", page -> !page.locator(selector).first().isVisible(), timeout);
    }

    /**
     * 等到页面地址包含给定片段。
     *
     * @param tab     页签
     * @param part    地址片段
     * @param timeout 最长等待时间
     * @throws WebotTimeoutException 超时仍未包含
     */
    public static void urlContains(WebotTab tab, String part, Duration timeout) {
        until(tab, "url contains [" + part + "]", page -> page.url().contains(part), timeout);
    }

    /**
     * 等到页面文本包含给定内容。
     *
     * @param tab     页签
     * @param text    文本
     * @param timeout 最长等待时间
     * @throws WebotTimeoutException 超时仍未包含
     */
    public static void textPresent(WebotTab tab, String text, Duration timeout) {
        // 在页面里判断，只回传一个布尔，不用把整页文本传回来
        until(tab, "text [" + text + "] present", page -> (Boolean) page.locator("body")
                .evaluate("(el, t) => el.innerText.includes(t)", text), timeout);
    }

    /**
     * 检查一次条件。会话或页签关闭时抛出 WebotClosedException，其余运行时异常按未满足处理。
     */
    private static boolean met(WebotTab tab, Function<Page, Boolean> check) {
        try {
            return Boolean.TRUE.equals(tab.run(check::apply));
        } catch (WebotClosedException e) {
            throw e;
        } catch (RuntimeException e) {
            return false;
        }
    }

}
