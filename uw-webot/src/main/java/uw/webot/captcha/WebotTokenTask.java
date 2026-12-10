package uw.webot.captcha;

import uw.webot.exception.WebotException;
import uw.webot.proxy.WebotProxyEndpoint;

/**
 * 令牌类验证码的求解任务：目标站点上取到的参数。按类型用对应的静态方法创建。
 * <p>
 * 求解时默认带上会话正在使用的代理（同一出口 IP 取 token）；要换成别的代理用 {@link #withProxy}。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class WebotTokenTask {

    /**
     * 验证码类型。
     */
    private final CaptchaKind kind;

    /**
     * 页面地址。
     */
    private final String websiteUrl;

    /**
     * 站点 key：reCAPTCHA 的 sitekey、Turnstile 的 sitekey。
     */
    private final String websiteKey;

    /**
     * reCAPTCHA v3 的 action。
     */
    private final String pageAction;

    /**
     * reCAPTCHA v3 的最低评分，0 表示不指定。
     */
    private final double minScore;

    /**
     * GeeTest 的 gt。
     */
    private final String gt;

    /**
     * GeeTest 的 challenge。
     */
    private final String challenge;

    /**
     * GeeTest v4 的 captchaId。
     */
    private final String captchaId;

    /**
     * 求解时使用的代理，null 表示由会话补上它当前的代理。
     */
    private final WebotProxyEndpoint proxy;

    /**
     * @param kind       验证码类型
     * @param websiteUrl 页面地址
     * @param websiteKey 站点 key
     * @param pageAction reCAPTCHA v3 的 action，可空
     * @param minScore   reCAPTCHA v3 的最低评分，0 表示不指定
     * @param gt         GeeTest 的 gt，可空
     * @param challenge  GeeTest 的 challenge，可空
     * @param captchaId  GeeTest v4 的 captchaId，可空
     * @param proxy      求解时使用的代理，可空
     */
    private WebotTokenTask(CaptchaKind kind, String websiteUrl, String websiteKey, String pageAction, double minScore,
                      String gt, String challenge, String captchaId, WebotProxyEndpoint proxy) {
        this.kind = kind;
        this.websiteUrl = websiteUrl;
        this.websiteKey = websiteKey;
        this.pageAction = pageAction;
        this.minScore = minScore;
        this.gt = gt;
        this.challenge = challenge;
        this.captchaId = captchaId;
        this.proxy = proxy;
    }

    /**
     * Turnstile 任务。
     *
     * @param websiteUrl 页面地址
     * @param siteKey    站点 key
     * @return 任务
     */
    public static WebotTokenTask turnstile(String websiteUrl, String siteKey) {
        return new WebotTokenTask(CaptchaKind.TURNSTILE, websiteUrl, siteKey, null, 0, null, null, null, null);
    }

    /**
     * reCAPTCHA v2 任务。
     *
     * @param websiteUrl 页面地址
     * @param siteKey    站点 key
     * @return 任务
     */
    public static WebotTokenTask recaptchaV2(String websiteUrl, String siteKey) {
        return new WebotTokenTask(CaptchaKind.RECAPTCHA_V2, websiteUrl, siteKey, null, 0, null, null, null, null);
    }

    /**
     * reCAPTCHA v3 任务。
     *
     * @param websiteUrl 页面地址
     * @param siteKey    站点 key
     * @param pageAction 页面上的 action，可空
     * @param minScore   最低评分，0 表示不指定
     * @return 任务
     */
    public static WebotTokenTask recaptchaV3(String websiteUrl, String siteKey, String pageAction, double minScore) {
        return new WebotTokenTask(CaptchaKind.RECAPTCHA_V3, websiteUrl, siteKey, pageAction, minScore, null, null, null, null);
    }

    /**
     * GeeTest v3 任务。
     *
     * @param websiteUrl 页面地址
     * @param gt         页面上的 gt
     * @param challenge  页面上的 challenge
     * @return 任务
     */
    public static WebotTokenTask geeTest(String websiteUrl, String gt, String challenge) {
        return new WebotTokenTask(CaptchaKind.GEETEST, websiteUrl, null, null, 0, gt, challenge, null, null);
    }

    /**
     * GeeTest v4 任务。
     *
     * @param websiteUrl 页面地址
     * @param captchaId  页面上的 captchaId
     * @return 任务
     */
    public static WebotTokenTask geeTest4(String websiteUrl, String captchaId) {
        return new WebotTokenTask(CaptchaKind.GEETEST, websiteUrl, null, null, 0, null, null, captchaId, null);
    }

    /**
     * 换一个求解时使用的代理，返回新任务，原任务不变。
     *
     * @param endpoint 代理
     * @return 带上该代理的任务
     */
    public WebotTokenTask withProxy(WebotProxyEndpoint endpoint) {
        return new WebotTokenTask(kind, websiteUrl, websiteKey, pageAction, minScore, gt, challenge, captchaId, endpoint);
    }

    /**
     * 校验任务参数是否齐全。
     */
    public void validate() {
        if (kind == null || !kind.isToken()) {
            throw new WebotException("token task needs a token captcha kind: " + kind);
        }
        if (isBlank(websiteUrl)) {
            throw new WebotException("token task needs websiteUrl");
        }
        if (kind != CaptchaKind.GEETEST && isBlank(websiteKey)) {
            throw new WebotException("token task needs websiteKey");
        }
        if (kind == CaptchaKind.GEETEST && (isBlank(gt) || isBlank(challenge)) && isBlank(captchaId)) {
            throw new WebotException("geetest task needs gt and challenge, or captchaId");
        }
        if (proxy != null) {
            proxy.validate();
        }
    }

    /**
     * 是否为空串。
     *
     * @param text 文本
     * @return null 或全空白返回 true
     */
    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    /**
     * 验证码类型。
     *
     * @return 类型
     */
    public CaptchaKind getKind() {
        return kind;
    }

    /**
     * 页面地址。
     *
     * @return 页面地址
     */
    public String getWebsiteUrl() {
        return websiteUrl;
    }

    /**
     * 站点 key。
     *
     * @return 站点 key
     */
    public String getWebsiteKey() {
        return websiteKey;
    }

    /**
     * reCAPTCHA v3 的 action。
     *
     * @return action，没设为 null
     */
    public String getPageAction() {
        return pageAction;
    }

    /**
     * reCAPTCHA v3 的最低评分，0 表示不指定。
     *
     * @return 最低评分
     */
    public double getMinScore() {
        return minScore;
    }

    /**
     * GeeTest 的 gt。
     *
     * @return gt，没设为 null
     */
    public String getGt() {
        return gt;
    }

    /**
     * GeeTest 的 challenge。
     *
     * @return challenge，没设为 null
     */
    public String getChallenge() {
        return challenge;
    }

    /**
     * GeeTest v4 的 captchaId。
     *
     * @return captchaId，没设为 null
     */
    public String getCaptchaId() {
        return captchaId;
    }

    /**
     * 求解时使用的代理，没设为 null。
     *
     * @return 代理
     */
    public WebotProxyEndpoint getProxy() {
        return proxy;
    }

}
