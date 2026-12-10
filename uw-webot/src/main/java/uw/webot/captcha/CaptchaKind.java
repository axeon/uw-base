package uw.webot.captcha;

/**
 * 验证码类型。
 *
 * @author axeon
 * @since 1.0.0
 */
public enum CaptchaKind {

    /**
     * 图片字符：识别出文字填入输入框。
     */
    IMAGE,

    /**
     * 滑块：找出缺口位置并拖动滑块。
     */
    SLIDER,

    /**
     * 旋转：找出需要旋转的角度。
     */
    ROTATE,

    /**
     * reCAPTCHA v2，得到 token。
     */
    RECAPTCHA_V2,

    /**
     * reCAPTCHA v3，得到 token 与评分。
     */
    RECAPTCHA_V3,

    /**
     * Cloudflare Turnstile，得到 token。
     */
    TURNSTILE,

    /**
     * GeeTest，得到 validate 与 seccode。
     */
    GEETEST;

    /**
     * 是否令牌类：结果是提交给目标站点的 token，不是页面上的图片。
     *
     * @return 是否令牌类
     */
    public boolean isToken() {
        return this != IMAGE && this != SLIDER && this != ROTATE;
    }

}
