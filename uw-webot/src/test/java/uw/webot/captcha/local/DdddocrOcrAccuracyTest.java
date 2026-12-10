package uw.webot.captcha.local;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import uw.webot.captcha.local.DdddocrOcr;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地 OCR 的真实识别测试。需要模型文件：环境变量 WEBOT_MODEL_DIR 指向放有 common_old.onnx 的目录。
 * 模型不随模块分发，所以没有这个环境变量时整类跳过。
 */
@EnabledIfEnvironmentVariable(named = "WEBOT_MODEL_DIR", matches = ".+")
class DdddocrOcrAccuracyTest {

    private static final String CHARS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private static final int SAMPLES = 200;

    @Test
    void testRecognize_RenderedAlphanumeric_MostlyExact() throws IOException {
        DdddocrOcr ocr = new DdddocrOcr(System.getenv("WEBOT_MODEL_DIR"));
        Random random = new Random(7);
        int exact = 0;
        int chars = 0;
        int charHits = 0;
        StringBuilder misses = new StringBuilder();
        for (int i = 0; i < SAMPLES; i++) {
            int length = 4 + random.nextInt(2);
            StringBuilder text = new StringBuilder();
            for (int k = 0; k < length; k++) {
                text.append(CHARS.charAt(random.nextInt(CHARS.length())));
            }
            String expected = text.toString();
            String actual = ocr.recognize(render(expected, random));
            if (actual.equalsIgnoreCase(expected)) {
                exact++;
            } else if (misses.length() < 600) {
                misses.append(expected).append("->").append(actual).append(' ');
            }
            chars += length;
            charHits += hits(expected.toLowerCase(), actual.toLowerCase());
        }
        System.out.println("OCR exact=" + exact + "/" + SAMPLES + " charAccuracy=" + (charHits * 100.0 / chars)
                + "% misses: " + misses);
        // 阈值只防回归到"完全不可用"，真实准确率见输出的 exact 与 charAccuracy
        assertTrue(exact * 100 >= SAMPLES * 60, "exact " + exact + "/" + SAMPLES);
        assertTrue(charHits * 100 >= chars * 90, "char accuracy " + charHits * 100.0 / chars);
    }

    @Test
    void testRecognize_GarbageBytes_Unsolvable() {
        DdddocrOcr ocr = new DdddocrOcr(System.getenv("WEBOT_MODEL_DIR"));
        assertThrows(WebotCaptchaUnsolvableException.class, () -> ocr.recognize(new byte[]{1, 2, 3}));
    }

    @Test
    void testRecognize_TransparentPngBackground_CompositedOnWhite() throws IOException {
        DdddocrOcr ocr = new DdddocrOcr(System.getenv("WEBOT_MODEL_DIR"));
        BufferedImage image = new BufferedImage(130, 53, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setFont(new Font("Dialog", Font.BOLD, 34));
            graphics.setColor(Color.BLACK);
            graphics.drawString("7k2m", 10, 40);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        String text = ocr.recognize(out.toByteArray());
        assertFalse(text.isBlank());
    }

    private static int hits(String expected, String actual) {
        int hit = 0;
        for (int i = 0; i < Math.min(expected.length(), actual.length()); i++) {
            if (expected.charAt(i) == actual.charAt(i)) {
                hit++;
            }
        }
        return hit;
    }

    /**
     * 画一张接近常见验证码的图：浅色底、随机色字符、轻微倾斜、若干干扰线与噪点。
     */
    private static byte[] render(String text, Random random) throws IOException {
        int width = 20 + text.length() * 26;
        int height = 60;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(235 + random.nextInt(20), 235 + random.nextInt(20), 235 + random.nextInt(20)));
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int x = 8;
            for (char c : text.toCharArray()) {
                graphics.setColor(new Color(random.nextInt(120), random.nextInt(120), random.nextInt(120)));
                graphics.setFont(new Font("Dialog", random.nextBoolean() ? Font.BOLD : Font.PLAIN, 34 + random.nextInt(6)));
                double angle = (random.nextDouble() - 0.5) * 0.6;
                int y = 40 + random.nextInt(8) - 4;
                graphics.rotate(angle, x, y);
                graphics.drawString(String.valueOf(c), x, y);
                graphics.rotate(-angle, x, y);
                x += 24;
            }
            for (int i = 0; i < 4; i++) {
                graphics.setColor(new Color(random.nextInt(200), random.nextInt(200), random.nextInt(200)));
                graphics.drawLine(random.nextInt(width), random.nextInt(height), random.nextInt(width), random.nextInt(height));
            }
            for (int i = 0; i < 80; i++) {
                graphics.setColor(new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
                graphics.fillOval(random.nextInt(width), random.nextInt(height), 2, 2);
            }
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

}
