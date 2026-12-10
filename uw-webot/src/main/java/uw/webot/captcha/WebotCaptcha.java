package uw.webot.captcha;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.webot.WebotSession;
import uw.webot.WebotTab;
import uw.webot.exception.WebotException;
import uw.webot.exception.WebotTimeoutException;
import uw.webot.human.WebotAwait;
import uw.webot.WebotSession;
import uw.webot.WebotTab;
import uw.webot.human.WebotHuman;

import java.time.Duration;
import java.util.Map;
import java.util.function.Function;

/**
 * 验证码工具：从页面上取图、求解、把结果填回页面，并按"是否通过"重试。方法都是静态的，用到时直接调。
 * <p>
 * 求解链与时间预算是全局的：由 Spring 实例化本类时写进静态字段（{@link uw.webot.conf.UwWebotAutoConfiguration}），
 * 不用 Spring 时自己 {@code new} 一次。
 * </p>
 * <p>
 * 求解交给 {@link CaptchaChain}，在调用方线程上执行；取图、填写、拖动是页签代码块。
 * </p>
 *
 * @author axeon
 * @since 1.0.25
 */
public final class WebotCaptcha {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(WebotCaptcha.class);

    /**
     * 提交后等站点给出结果的最长时间，站点校验通常是异步的。
     */
    private static final Duration PASS_WAIT = Duration.ofSeconds(3);

    /**
     * reCAPTCHA、hCaptcha、Turnstile 回填 token 的隐藏输入框。
     */
    private static final String TOKEN_TEXTAREAS = "textarea[name=\"g-recaptcha-response\"], textarea[name=\"h-captcha-response\"], "
            + "textarea[name=\"cf-turnstile-response\"]";

    /**
     * 求解链，全局一份。
     */
    private static CaptchaChain chain;

    /**
     * 单次求解的时间预算，全局一份。
     */
    private static Duration solveTimeout;

    /**
     * 只用来把求解链与时间预算写进静态字段，之后全是静态调用。
     *
     * @param chain         求解链
     * @param solveTimeout  单次求解的时间预算
     */
    public WebotCaptcha(CaptchaChain chain, Duration solveTimeout) {
        WebotCaptcha.chain = chain;
        WebotCaptcha.solveTimeout = solveTimeout;
    }

    /**
     * 图片字符验证码的页面要素。
     *
     * @param image    验证码图片的 CSS 选择器
     * @param input    接收识别结果的输入框的 CSS 选择器
     * @param submit   提交按钮的 CSS 选择器，可以不设（null 表示由调用方自己提交）
     * @param refresh  换一张按钮的 CSS 选择器，可以不设（null 表示重试时沿用原图）
     * @param passed   通过与否的判断，提交之后在页签上执行
     * @param attempts 最多尝试次数
     * @author axeon
     * @since 1.0.25
     */
    public record ImageCaptcha(String image, String input, String submit, String refresh,
                               Function<Page, Boolean> passed, int attempts) {

        /**
         * 最多尝试 3 次。
         *
         * @param image   验证码图片的 CSS 选择器
         * @param input   接收识别结果的输入框的 CSS 选择器
         * @param submit  提交按钮的 CSS 选择器
         * @param refresh 换一张按钮的 CSS 选择器
         * @param passed  通过与否的判断
         */
        public ImageCaptcha(String image, String input, String submit, String refresh, Function<Page, Boolean> passed) {
            this(image, input, submit, refresh, passed, 3);
        }

        /**
         * 最多尝试 3 次；页面上出现 {@code passedSelector} 匹配的元素即通过。
         *
         * @param image          验证码图片的 CSS 选择器
         * @param input          接收识别结果的输入框的 CSS 选择器
         * @param submit         提交按钮的 CSS 选择器
         * @param refresh        换一张按钮的 CSS 选择器
         * @param passedSelector 通过的标志：CSS 选择器（如 {@code #userMenu}）或文本选择器（如 {@code text=验证通过}、精确匹配写 {@code text="验证通过"}）
         */
        public ImageCaptcha(String image, String input, String submit, String refresh, String passedSelector) {
            this(image, input, submit, refresh, visible(passedSelector), 3);
        }

        /**
         * 页面上出现 {@code passedSelector} 匹配的元素即通过。
         *
         * @param image          验证码图片的 CSS 选择器
         * @param input          接收识别结果的输入框的 CSS 选择器
         * @param submit         提交按钮的 CSS 选择器
         * @param refresh        换一张按钮的 CSS 选择器
         * @param passedSelector 通过的标志：CSS 选择器或文本选择器
         * @param attempts       最多尝试次数
         */
        public ImageCaptcha(String image, String input, String submit, String refresh, String passedSelector, int attempts) {
            this(image, input, submit, refresh, visible(passedSelector), attempts);
        }

    }

    /**
     * 滑块验证码的页面要素。
     *
     * @param background 带缺口的背景图的 CSS 选择器
     * @param piece      滑块小图（只显示拼图块的那一块）的 CSS 选择器
     * @param handle     要拖动的滑块把手的 CSS 选择器
     * @param passed     通过与否的判断，拖完之后在页签上执行
     * @param attempts   最多尝试次数
     * @author axeon
     * @since 1.0.25
     */
    public record SliderCaptcha(String background, String piece, String handle,
                                Function<Page, Boolean> passed, int attempts) {

        /**
         * 最多尝试 3 次。
         *
         * @param background 带缺口的背景图的 CSS 选择器
         * @param piece      滑块小图的 CSS 选择器
         * @param handle     滑块把手的 CSS 选择器
         * @param passed     通过与否的判断
         */
        public SliderCaptcha(String background, String piece, String handle, Function<Page, Boolean> passed) {
            this(background, piece, handle, passed, 3);
        }

        /**
         * 最多尝试 3 次；页面上出现 {@code passedSelector} 匹配的元素即通过。
         *
         * @param background     带缺口的背景图的 CSS 选择器
         * @param piece          滑块小图的 CSS 选择器
         * @param handle         滑块把手的 CSS 选择器
         * @param passedSelector 通过的标志：CSS 选择器或文本选择器
         */
        public SliderCaptcha(String background, String piece, String handle, String passedSelector) {
            this(background, piece, handle, visible(passedSelector), 3);
        }

        /**
         * 页面上出现 {@code passedSelector} 匹配的元素即通过。
         *
         * @param background     带缺口的背景图的 CSS 选择器
         * @param piece          滑块小图的 CSS 选择器
         * @param handle         滑块把手的 CSS 选择器
         * @param passedSelector 通过的标志：CSS 选择器或文本选择器
         * @param attempts       最多尝试次数
         */
        public SliderCaptcha(String background, String piece, String handle, String passedSelector, int attempts) {
            this(background, piece, handle, visible(passedSelector), attempts);
        }

    }

    // ==================== 图片字符 ====================

    /**
     * 截取验证码图片并识别出文字，不改页面。
     *
     * @param tab      页签
     * @param selector 验证码图片的 CSS 选择器
     * @return 识别出的文字
     * @throws uw.webot.exception.WebotCaptchaUnsolvableException 没有求解器成功
     */
    public static String recognizeImage(WebotTab tab, String selector) {
        return chain.solve(CaptchaKind.IMAGE, "recognize image", solveTimeout,
                (solver, timeout) -> solver.recognizeImage(screenshot(tab, selector), timeout));
    }

    /**
     * 完成一次图片字符验证码：识别、填入、提交，未通过则换图重试，直到通过或次数用完。
     *
     * @param tab  页签
     * @param spec 页面要素
     * @return 是否通过
     * @throws uw.webot.exception.WebotCaptchaUnsolvableException 每一次都没有求解器给出文字
     * @throws uw.webot.exception.WebotClosedException        会话或页签已关闭
     */
    public static boolean fillImageCaptcha(WebotTab tab, ImageCaptcha spec) {
        for (int attempt = 1; attempt <= spec.attempts(); attempt++) {
            if (attempt > 1 && spec.refresh() != null) {
                WebotHuman.click(tab, spec.refresh());
            }
            String text = recognizeImage(tab, spec.image());
            WebotHuman.fill(tab, spec.input(), text);
            if (spec.submit() != null) {
                WebotHuman.click(tab, spec.submit());
            }
            if (passed(tab, spec.passed())) {
                return true;
            }
            log.info("Image captcha attempt {}/{} rejected on tab [{}], recognized [{}]", attempt, spec.attempts(),
                    tab.getTabId(), text);
        }
        return false;
    }

    // ==================== 滑块 ====================

    /**
     * 截图并定位缺口，不改页面。
     *
     * @param tab         页签
     * @param background  带缺口的背景图的 CSS 选择器
     * @param piece       滑块小图的 CSS 选择器
     * @return 缺口位置（图片像素）
     * @throws uw.webot.exception.WebotCaptchaUnsolvableException 没有求解器成功
     */
    public static WebotSliderSolution locateSliderGap(WebotTab tab, String background, String piece) {
        // 截背景图时把滑块小图藏起来：小图盖在背景图起点上，不藏会被当成缺口
        tab.exec(page -> page.locator(piece).first().evaluate("el => { el.style.visibility = 'hidden'; }"));
        byte[] backgroundPng;
        try {
            backgroundPng = screenshot(tab, background);
        } finally {
            tab.exec(page -> page.locator(piece).first().evaluate("el => { el.style.visibility = ''; }"));
        }
        byte[] piecePng = screenshot(tab, piece);
        return chain.solve(CaptchaKind.SLIDER, "locate slider gap", solveTimeout,
                (solver, timeout) -> solver.locateSliderGap(backgroundPng, piecePng, timeout));
    }

    /**
     * 完成一次滑块验证码：定位缺口、拖动滑块，未通过则重试，直到通过或次数用完。
     * <p>
     * 背景图在页面上的显示尺寸与原图不同时按比例换算。每次重试都重新定位缺口、重新计算拖动距离。
     * </p>
     *
     * @param tab  页签
     * @param spec 页面要素
     * @return 是否通过
     * @throws uw.webot.exception.WebotCaptchaUnsolvableException 每一次都没有求解器定位出缺口
     */
    public static boolean solveSlider(WebotTab tab, SliderCaptcha spec) {
        for (int attempt = 1; attempt <= spec.attempts(); attempt++) {
            WebotSliderSolution gap = locateSliderGap(tab, spec.background(), spec.piece());
            double[] geometry = tab.run(page -> {
                Locator background = page.locator(spec.background()).first();
                BoundingBox bgBox = background.boundingBox();
                BoundingBox pieceBox = page.locator(spec.piece()).first().boundingBox();
                Object naturalWidth = background.evaluate("el => el.naturalWidth || el.width || 0");
                double scale = ((Number) naturalWidth).doubleValue() == 0 ? 1.0
                        : bgBox.width / ((Number) naturalWidth).doubleValue();
                return new double[]{bgBox.x, pieceBox.x, scale};
            });
            double distance = geometry[0] + gap.left() * geometry[2] - geometry[1];
            if (distance <= 0) {
                // 重试时滑块停在上一次的位置、站点没有复位：没有可拖的距离，按未通过处理
                log.info("Slider captcha on tab [{}] has no distance left to drag, gap {}", tab.getTabId(), gap);
                return false;
            }
            WebotHuman.drag(tab, spec.handle(), distance, 0);
            if (passed(tab, spec.passed())) {
                return true;
            }
            log.info("Slider captcha attempt {}/{} rejected on tab [{}], gap {}", attempt, spec.attempts(),
                    tab.getTabId(), gap);
        }
        return false;
    }

    /**
     * 把"通过的标志"选择器变成判断：页面上出现匹配的元素即通过。
     *
     * @param selector CSS 选择器或文本选择器（{@code text=...}）
     * @return 判断
     */
    private static Function<Page, Boolean> visible(String selector) {
        return new SelectorPassed(selector);
    }

    // ==================== 旋转 ====================

    /**
     * 截图并求出需要顺时针旋转的角度，不改页面。拖动多少距离对应多少度由调用方按页面刻度换算。
     *
     * @param tab      页签
     * @param selector 待旋转的图片的 CSS 选择器
     * @return 角度（度）
     * @throws uw.webot.exception.WebotCaptchaUnsolvableException 没有求解器成功
     */
    public static int rotateAngle(WebotTab tab, String selector) {
        return chain.solve(CaptchaKind.ROTATE, "rotate angle", solveTimeout,
                (solver, timeout) -> solver.rotateAngle(screenshot(tab, selector), timeout));
    }

    // ==================== 令牌类 ====================

    /**
     * 求解令牌类验证码（reCaptcha、Turnstile、极验等）：任务没带代理时用会话当前的代理，求解方要求带的 cookie 写入会话。
     *
     * @param tab   页签，任务没带代理时用它会话的当前代理，求解方要求带的 cookie 也写进它
     * @param task  任务
     * @return token
     * @throws uw.webot.exception.WebotCaptchaUnsolvableException 没有求解器成功
     */
    public static String solveToken(WebotTab tab, WebotTokenTask task) {
        task.validate();
        // 任务没带代理时用会话当前的代理
        WebotTokenTask effective = task.getProxy() == null ? task.withProxy(tab.session().proxy()) : task;
        WebotTokenSolution solution = chain.solve(effective.getKind(), "solve " + effective.getKind(), solveTimeout,
                (solver, timeout) -> solver.solveToken(effective, timeout));
        if (!solution.cookies().isEmpty()) {
            tab.session().addCookies(solution.cookies());
        }
        return solution.token();
    }

    /**
     * 把 token 写进页面上的隐藏输入框（reCAPTCHA、hCaptcha、Turnstile 各自的响应框）并触发事件。
     * 很多站点只读隐藏框，不走回调，所以写完即生效。
     *
     * @param tab   页签
     * @param token token
     */
    public static void injectToken(WebotTab tab, String token) {
        tab.exec(page -> page.evaluate("""
                (args) => {
                  for (const el of document.querySelectorAll(args.selectors)) {
                    el.value = args.token;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                  }
                }
                """, Map.of("selectors", TOKEN_TEXTAREAS, "token", token)));
    }

    // ==================== 内部 ====================

    /**
     * 把页面上的图片元素截成 PNG。
     *
     * @param tab      页签
     * @param selector 图片元素的 CSS 选择器
     * @return PNG 字节
     */
    private static byte[] screenshot(WebotTab tab, String selector) {
        return tab.run(page -> page.locator(selector).first().screenshot());
    }

    /**
     * 等提交结果：{@link #PASS_WAIT} 内成立即通过，到点仍不成立算这一轮没通过。
     */
    private static boolean passed(WebotTab tab, Function<Page, Boolean> check) {
        try {
            WebotAwait.until(tab, "captcha passed", check, PASS_WAIT);
            return true;
        } catch (WebotTimeoutException e) {
            if (check instanceof SelectorPassed) {
                // 选择器是框架按调用方给的字符串生成的，执行出错只会是写错了：直接报出来，不要当成"没通过"让人白等
                tab.run(check::apply);
            }
            return false;
        }
    }

    /**
     * "页面上出现匹配的可见元素即通过"。等待时的异常照常按未满足处理，这里只把选择器本身出错的情况说清楚。
     */
    private static final class SelectorPassed implements Function<Page, Boolean> {

        /**
         * 调用方给的选择器。
         */
        private final String selector;

        /**
         * @param selector CSS 选择器或文本选择器
         */
        private SelectorPassed(String selector) {
            this.selector = selector;
        }

        /**
         * 页面上可能有多个匹配（比如脚本里也出现了这段文字），看有没有可见的。
         *
         * @param page 页面
         * @return 有可见的匹配元素返回 true
         * @throws WebotException 选择器写错了
         */
        @Override
        public Boolean apply(Page page) {
            try {
                return page.locator(selector).filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
            } catch (PlaywrightException e) {
                throw new WebotException("passed selector [" + selector + "] is invalid: " + e.getMessage().lines()
                        .filter(line -> !line.isBlank()).findFirst().orElse(e.toString()), e);
            }
        }

    }

}
