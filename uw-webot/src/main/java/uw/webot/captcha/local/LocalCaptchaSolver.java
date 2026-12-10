package uw.webot.captcha.local;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.SystemClock;
import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.captcha.CaptchaSolver;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.time.Duration;

/**
 * 本地求解器：图片字符用 ddddocr 模型识别，滑块缺口用边缘匹配定位。不花钱、不出网、几十毫秒出结果，
 * 所以放在求解链最前面；识别不准再由云端兜底。
 * <p>
 * 令牌类验证码必须出网求解，本地不支持。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class LocalCaptchaSolver implements CaptchaSolver {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(LocalCaptchaSolver.class);

    /**
     * 求解器名。
     */
    public static final String NAME = "local";

    /**
     * 图片字符识别，未启用或模型没加载时为 null（此时只做滑块定位）。
     */
    private final DdddocrOcr ocr;

    /**
     *
     * @param ocr 图片字符识别，未启用或模型没加载时为 null（此时只做滑块定位）
     */
    public LocalCaptchaSolver(DdddocrOcr ocr) {
        this.ocr = ocr;
    }

    @Override
    /**
     * @return local
     */
    public String name() {
        return NAME;
    }

    @Override
    /**
     * 支持滑块；图片字符要有模型。
     */
    public boolean supports(CaptchaKind kind) {
        // 没有模型时只做滑块定位，图形字符让给链上的下一个
        return kind == CaptchaKind.SLIDER || kind == CaptchaKind.IMAGE && ocr != null;
    }

    @Override
    /**
     * 恒为 true。
     */
    public boolean isAvailable() {
        return true;
    }

    @Override
    /**
     * @throws WebotCaptchaUnsolvableException 没有模型或识别结果为空
     */
    public String recognizeImage(byte[] imagePng, Duration timeout) {
        long start = SystemClock.now();
        String text = ocr.recognize(imagePng);
        log.debug("Local OCR recognized [{}] in {}ms", text, SystemClock.elapsedMillis(start));
        if (text.isBlank()) {
            throw new WebotCaptchaUnsolvableException("local OCR returned empty text");
        }
        return text;
    }

    @Override
    /**
     * 边缘匹配定位缺口，不读入参 timeout（本地计算，毫秒级）。
     */
    public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
        return SliderGapLocator.locate(backgroundPng, targetPng);
    }

    @Override
    /**
     * @throws WebotCaptchaUnsolvableException 恒抛，本地不支持旋转
     */
    public int rotateAngle(byte[] imagePng, Duration timeout) {
        throw new WebotCaptchaUnsolvableException("local solver does not support rotate");
    }

    @Override
    /**
     * @throws WebotCaptchaUnsolvableException 恒抛，本地不支持令牌类
     */
    public WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout) {
        throw new WebotCaptchaUnsolvableException("local solver does not support " + task.getKind());
    }

}
