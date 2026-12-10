package uw.webot.exception;

/**
 * {@code commit} 步骤的执行结果未知。
 * <p>
 * 提交类操作（下单、支付确认等）在执行中超时，或者执行期间浏览器连接断开，操作可能已经生效。
 * 调用方必须先对账，再决定是否重发。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotUncertainException extends WebotException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 结果未知的步骤名。
     */
    private final String stepName;

    /**
     *
     * @param stepName 结果未知的步骤名
     * @param message  报错信息
     * @param cause    根因
     */
    public WebotUncertainException(String stepName, String message, Throwable cause) {
        super(message, cause);
        this.stepName = stepName;
    }

    /**
     * 结果未知的步骤名。
     *
     * @return 步骤名
     */
    public String getStepName() {
        return stepName;
    }

}
