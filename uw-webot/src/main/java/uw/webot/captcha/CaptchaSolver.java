package uw.webot.captcha;

import java.time.Duration;

/**
 * 验证码求解器扩展点。调用方自行实现并注册为 Spring Bean 即可接入，不需要改本模块代码。
 * <p>
 * 不支持的能力直接抛 {@link WebotCaptchaUnsolvableException}（不要返回 null）。求解失败（识别不出、超时、服务报错）
 * 同样抛 {@link WebotCaptchaUnsolvableException}，由 {@link CaptchaChain} 换下一个求解器。
 * {@code timeout} 是本次调用剩余的时间预算，实现应在此之前返回或放弃。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public interface CaptchaSolver {

    /**
     * 求解器名，用于链路顺序配置与日志。
     *
     * @return 求解器名
     */
    String name();

    /**
     * 是否支持该类型的验证码。
     *
     * @param kind 验证码类型
     * @return 是否支持
     */
    boolean supports(CaptchaKind kind);

    /**
     * 当前是否可用（密钥已配置、模型已加载、熔断已恢复等）。不可用的求解器在链上被跳过。
     *
     * @return 是否可用
     */
    boolean isAvailable();

    /**
     * 识别图片字符。
     *
     * @param imagePng 图片 PNG 字节
     * @param timeout  时间预算
     * @return 识别出的文字
     * @throws WebotCaptchaUnsolvableException 不支持或识别失败
     */
    String recognizeImage(byte[] imagePng, Duration timeout);

    /**
     * 定位滑块缺口。
     *
     * @param backgroundPng 带缺口的背景图 PNG 字节
     * @param targetPng     滑块小图 PNG 字节
     * @param timeout       时间预算
     * @return 缺口位置
     * @throws WebotCaptchaUnsolvableException 不支持或定位失败
     */
    WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout);

    /**
     * 求出旋转角度。
     *
     * @param imagePng 待旋转的图片 PNG 字节
     * @param timeout  时间预算
     * @return 顺时针旋转角度（度）
     * @throws WebotCaptchaUnsolvableException 不支持或识别失败
     */
    int rotateAngle(byte[] imagePng, Duration timeout);

    /**
     * 求解令牌类验证码。
     *
     * @param task   任务
     * @param timeout 时间预算
     * @return 求解结果
     * @throws WebotCaptchaUnsolvableException 不支持或求解失败
     */
    WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout);

}
