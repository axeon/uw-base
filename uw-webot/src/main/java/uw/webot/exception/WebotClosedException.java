package uw.webot.exception;

/**
 * 会话或页签已关闭后仍被使用。
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotClosedException extends WebotException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * @param message 报错信息
     */
    public WebotClosedException(String message) {
        super(message);
    }

}
