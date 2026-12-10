package uw.webot.otp;

/**
 * 短信、邮件验证码的来源，由使用方实现，调用 {@code session.otp} 时传入（做成 Bean 再注入也行，框架不要求）。
 *
 * @author axeon
 * @since 1.0.25
 */
@FunctionalInterface
public interface WebotOtpProvider {

    /**
     * 取这个实例的验证码。
     *
     * @param instanceKey 实例标识
     * @return 验证码，还没收到返回 null
     */
    String fetch(String instanceKey);

}
