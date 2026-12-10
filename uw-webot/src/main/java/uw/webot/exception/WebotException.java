package uw.webot.exception;

/**
 * uw-webot 异常基类。没有专门子类的失败都用它：会话打开失败、会话或页签名额已满、代码块被中断等。
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotException extends RuntimeException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * @param message 报错信息
     */
    public WebotException(String message) {
        super(message);
    }

    /**
     *
     * @param message 报错信息
     * @param cause   根因
     */
    public WebotException(String message, Throwable cause) {
        super(message, cause);
    }

}
