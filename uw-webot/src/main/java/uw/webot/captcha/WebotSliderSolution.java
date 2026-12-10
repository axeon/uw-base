package uw.webot.captcha;

/**
 * 滑块缺口的定位结果。
 *
 * @param left       缺口左边缘的横坐标（图片像素）
 * @param centerY    缺口中心的纵坐标（图片像素），未知时为 -1
 * @param confidence 置信度，0 到 1
 * @author axeon
 * @since 1.0.25
 */
public record WebotSliderSolution(int left, int centerY, double confidence) {
}
