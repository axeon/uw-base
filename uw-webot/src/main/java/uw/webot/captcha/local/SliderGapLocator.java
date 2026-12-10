package uw.webot.captcha.local;

import uw.webot.captcha.WebotSliderSolution;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.awt.image.BufferedImage;
import java.io.IOException;

/**
 * 滑块缺口定位：对背景图和滑块小图各做边缘检测，再用归一化互相关在背景里找滑块。
 * <p>
 * 用边缘而不是原图做匹配，背景的明暗与纹理不影响结果。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class SliderGapLocator {

    /**
     * 低于该置信度视为没有找到缺口。
     */
    private static final double MIN_CONFIDENCE = 0.3;

    /**
     * 只有静态方法。
     */
    private SliderGapLocator() {
    }

    /**
     * 定位缺口。
     *
     * @param backgroundPng 带缺口的背景图 PNG 字节
     * @param targetPng     滑块小图 PNG 字节
     * @return 缺口位置，坐标相对背景图左上角
     * @throws WebotCaptchaUnsolvableException 图片无法解码、尺寸不对或没有找到缺口
     */
    public static WebotSliderSolution locate(byte[] backgroundPng, byte[] targetPng) {
        BufferedImage background;
        BufferedImage target;
        try {
            background = ImageOps.decode(backgroundPng);
            target = ImageOps.decode(targetPng);
        } catch (IOException e) {
            throw new WebotCaptchaUnsolvableException("cannot decode slider images: " + e, e);
        }
        return locate(background, target);
    }

    /**
     * 定位缺口。
     *
     * @param background 带缺口的背景图
     * @param target     滑块小图
     * @return 缺口位置，坐标相对背景图左上角
     * @throws WebotCaptchaUnsolvableException 尺寸不对或没有找到缺口
     */
    public static WebotSliderSolution locate(BufferedImage background, BufferedImage target) {
        int width = background.getWidth();
        int height = background.getHeight();
        int tw = target.getWidth();
        int th = target.getHeight();
        if (tw < 4 || th < 4 || tw > width || th > height) {
            throw new WebotCaptchaUnsolvableException("bad slider image size: background " + width + "x" + height
                    + ", target " + tw + "x" + th);
        }
        float[] bgEdges = ImageOps.canny(ImageOps.gray(background), width, height);
        float[] tgEdges = ImageOps.canny(ImageOps.gray(target), tw, th);
        float tgMean = mean(tgEdges);
        double tgNorm = 0;
        for (float v : tgEdges) {
            tgNorm += (v - tgMean) * (v - tgMean);
        }
        if (tgNorm < 1e-6) {
            throw new WebotCaptchaUnsolvableException("slider target has no edge");
        }
        // 背景边缘图的积分图，用来快速取任意窗口的和
        double[] integral = new double[(width + 1) * (height + 1)];
        for (int y = 0; y < height; y++) {
            double rowSum = 0;
            for (int x = 0; x < width; x++) {
                rowSum += bgEdges[y * width + x];
                integral[(y + 1) * (width + 1) + x + 1] = integral[y * (width + 1) + x + 1] + rowSum;
            }
        }
        int area = tw * th;
        double best = -1;
        int bestX = 0;
        int bestY = 0;
        for (int y = 0; y + th <= height; y++) {
            for (int x = 0; x + tw <= width; x++) {
                double windowSum = integral[(y + th) * (width + 1) + x + tw] - integral[y * (width + 1) + x + tw]
                        - integral[(y + th) * (width + 1) + x] + integral[y * (width + 1) + x];
                double cross = 0;
                for (int ty = 0; ty < th; ty++) {
                    int bgRow = (y + ty) * width + x;
                    int tgRow = ty * tw;
                    for (int tx = 0; tx < tw; tx++) {
                        cross += bgEdges[bgRow + tx] * tgEdges[tgRow + tx];
                    }
                }
                double bgMean = windowSum / area;
                // sum(bg*t) - meanBg*sum(t) - meanT*sum(bg) + n*meanBg*meanT = cross - meanT*windowSum（边缘非 0 即 1，sum(bg^2)=sum(bg)）
                double bgNorm = Math.max(1e-6, windowSum * (1 - bgMean));
                double numerator = cross - tgMean * windowSum;
                double score = numerator / Math.sqrt(bgNorm * tgNorm);
                if (score > best) {
                    best = score;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        if (best < MIN_CONFIDENCE) {
            throw new WebotCaptchaUnsolvableException("slider gap not found, confidence " + best);
        }
        return new WebotSliderSolution(bestX, bestY + th / 2, best);
    }

    /**
     * 平均值。
     *
     * @param values 数值
     * @return 平均值
     */
    private static float mean(float[] values) {
        double sum = 0;
        for (float v : values) {
            sum += v;
        }
        return (float) (sum / values.length);
    }

}
