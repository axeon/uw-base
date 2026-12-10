package uw.webot.exception;

/**
 * 验证码没有被解开：本地与云端都没有给出可用结果，或识别结果多次未被站点接受。
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotCaptchaUnsolvableException extends WebotException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * @param message 报错信息
     */
    public WebotCaptchaUnsolvableException(String message) {
        super(message);
    }

    /**
     *
     * @param message 报错信息
     * @param cause   根因
     */
    public WebotCaptchaUnsolvableException(String message, Throwable cause) {
        super(message, cause);
    }

}
