package uw.webot.captcha.local;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * 本地识别用的图片工具：解码、灰度、缩放、边缘检测。
 *
 * @author axeon
 * @since 1.0.0
 */
final class ImageOps {

    /**
     * 只有静态方法。
     */
    private ImageOps() {
    }

    /**
     * 解码图片并去掉透明通道：透明像素按白底合成。
     *
     * @param png 图片字节
     * @return RGB 图像
     * @throws IOException 无法解码
     */
    static BufferedImage decode(byte[] png) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(png));
        if (source == null) {
            throw new IOException("not a decodable image");
        }
        BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int argb = source.getRGB(x, y);
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha == 255) {
                    rgb.setRGB(x, y, argb & 0xFFFFFF);
                } else {
                    // 白底合成
                    int r = (((argb >> 16) & 0xFF) * alpha + 255 * (255 - alpha)) / 255;
                    int g = (((argb >> 8) & 0xFF) * alpha + 255 * (255 - alpha)) / 255;
                    int b = ((argb & 0xFF) * alpha + 255 * (255 - alpha)) / 255;
                    rgb.setRGB(x, y, r << 16 | g << 8 | b);
                }
            }
        }
        return rgb;
    }

    /**
     * 转灰度，返回按行展开的亮度数组。
     *
     * @param image RGB 图像
     * @return 灰度数组，行优先
     */
    static float[] gray(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        float[] gray = new float[width * height];
        int[] rgb = image.getRGB(0, 0, width, height, null, 0, width);
        for (int i = 0; i < rgb.length; i++) {
            gray[i] = 0.299f * ((rgb[i] >> 16) & 0xFF) + 0.587f * ((rgb[i] >> 8) & 0xFF) + 0.114f * (rgb[i] & 0xFF);
        }
        return gray;
    }

    /**
     * 等比缩放到给定高度，宽度按比例取整，至少 1。
     *
     * @param image        图像
     * @param targetHeight 目标高度
     * @return 缩放后的图像
     */
    static BufferedImage resizeToHeight(BufferedImage image, int targetHeight) {
        int width = Math.max(1, (int) (image.getWidth() * ((double) targetHeight / image.getHeight())));
        BufferedImage target = new BufferedImage(width, targetHeight, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(image, 0, 0, width, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    /**
     * Canny 边缘检测，参数与 OpenCV 默认一致（高斯核 5x5、低阈值 50、高阈值 150）。边缘为 1，其余为 0。
     *
     * @param gray 灰度数组，行优先
     * @param width  宽
     * @param height 高
     * @return 边缘数组，行优先
     */
    static float[] canny(float[] gray, int width, int height) {
        float[] blur = gaussian(gray, width, height);
        int size = width * height;
        float[] magnitude = new float[size];
        byte[] direction = new byte[size];
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int i = y * width + x;
                float gx = -blur[i - width - 1] - 2 * blur[i - 1] - blur[i + width - 1]
                        + blur[i - width + 1] + 2 * blur[i + 1] + blur[i + width + 1];
                float gy = -blur[i - width - 1] - 2 * blur[i - width] - blur[i - width + 1]
                        + blur[i + width - 1] + 2 * blur[i + width] + blur[i + width + 1];
                magnitude[i] = (float) Math.hypot(gx, gy);
                double angle = Math.toDegrees(Math.atan2(gy, gx)) % 180;
                direction[i] = (byte) ((angle + 22.5) % 180 / 45);
            }
        }
        // 非极大值抑制
        float[] suppressed = new float[size];
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int i = y * width + x;
                float m = magnitude[i];
                float a;
                float b;
                switch (direction[i]) {
                    case 1 -> {
                        a = magnitude[i - width - 1];
                        b = magnitude[i + width + 1];
                    }
                    case 2 -> {
                        a = magnitude[i - width];
                        b = magnitude[i + width];
                    }
                    case 3 -> {
                        a = magnitude[i - width + 1];
                        b = magnitude[i + width - 1];
                    }
                    default -> {
                        a = magnitude[i - 1];
                        b = magnitude[i + 1];
                    }
                }
                if (m >= a && m >= b) {
                    suppressed[i] = m;
                }
            }
        }
        // 滞后阈值：强边缘出发，沿 8 邻域收纳弱边缘
        float[] edges = new float[size];
        // 栈给所有种子共用：已标记的点直接跳过，不会重复入栈
        int[] stack = new int[size];
        for (int i = 0; i < size; i++) {
            if (suppressed[i] >= 150) {
                grow(suppressed, edges, stack, width, height, i);
            }
        }
        return edges;
    }

    /**
     * 从一个强边缘点出发做区域生长，把连着的弱边缘也标进 edges。
     *
     * @param suppressed 非极大值抑制后的梯度
     * @param edges      输出的边缘图，已标记的点值为 1
     * @param stack      栈，调用方分配、各起点共用
     * @param width      宽
     * @param height     高
     * @param start      起点下标
     */
    private static void grow(float[] suppressed, float[] edges, int[] stack, int width, int height, int start) {
        int top = 0;
        stack[top++] = start;
        while (top > 0) {
            int i = stack[--top];
            if (edges[i] != 0 || suppressed[i] < 50) {
                continue;
            }
            edges[i] = 1;
            int x = i % width;
            int y = i / width;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx;
                    int ny = y + dy;
                    if (nx >= 0 && nx < width && ny >= 0 && ny < height) {
                        int n = ny * width + nx;
                        if (edges[n] == 0 && suppressed[n] >= 50) {
                            stack[top++] = n;
                        }
                    }
                }
            }
        }
    }

    /**
     * 5x5 高斯模糊，sigma 1.4，边界复制。核可分离，行、列各做一次一维卷积。
     */
    private static float[] gaussian(float[] gray, int width, int height) {
        // 可分离核：行、列各做一次一维卷积
        float[] line = new float[5];
        float lineSum = 0;
        for (int x = -2; x <= 2; x++) {
            line[x + 2] = (float) Math.exp(-x * x / (2 * 1.4 * 1.4));
            lineSum += line[x + 2];
        }
        for (int i = 0; i < 5; i++) {
            line[i] /= lineSum;
        }
        float[] temp = new float[width * height];
        float[] result = new float[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float acc = 0;
                for (int k = -2; k <= 2; k++) {
                    int sx = Math.min(width - 1, Math.max(0, x + k));
                    acc += gray[y * width + sx] * line[k + 2];
                }
                temp[y * width + x] = acc;
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float acc = 0;
                for (int k = -2; k <= 2; k++) {
                    int sy = Math.min(height - 1, Math.max(0, y + k));
                    acc += temp[sy * width + x] * line[k + 2];
                }
                result[y * width + x] = acc;
            }
        }
        return result;
    }

}
