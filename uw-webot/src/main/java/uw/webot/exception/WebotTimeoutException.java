package uw.webot.exception;

/**
 * 等待在限定时间内没有结果：代码块超时、条件没等到、验证码或人工介入答复没等到。
 * <p>
 * 代码块已开始执行却超时，说明会话线程被卡住，整个会话已被关闭，用 {@code session.isOpen()} 判断；
 * 代码块还没轮到执行（同一页签被别的代码块占着）而超时，只丢弃这一个代码块，会话可以继续用。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotTimeoutException extends WebotException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * @param message 报错信息
     */
    public WebotTimeoutException(String message) {
        super(message);
    }

}
