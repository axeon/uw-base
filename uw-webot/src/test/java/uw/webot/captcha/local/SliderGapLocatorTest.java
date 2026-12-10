package uw.webot.captcha.local;

import org.junit.jupiter.api.Test;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SliderGapLocatorTest {

    private static final int WIDTH = 320;

    private static final int HEIGHT = 160;

    private static final int PIECE = 50;

    @Test
    void testLocate_GapAtKnownPosition_FindsIt() throws IOException {
        int gapX = 180;
        WebotSliderSolution solution = SliderGapLocator.locate(background(gapX), piece(gapX));
        assertTrue(Math.abs(solution.left() - gapX) <= 2, "expected near " + gapX + " but got " + solution);
        assertTrue(Math.abs(solution.centerY() - 80) <= 3, "centerY " + solution);
        assertTrue(solution.confidence() >= 0.3);
    }

    @Test
    void testLocate_GapAtVariousPositions_FindsEach() throws IOException {
        for (int gapX : new int[]{20, 75, 130, 220, 268}) {
            WebotSliderSolution solution = SliderGapLocator.locate(background(gapX), piece(gapX));
            assertTrue(Math.abs(solution.left() - gapX) <= 2, "gap " + gapX + " but got " + solution);
        }
    }

    @Test
    void testLocate_TargetLargerThanBackground_Unsolvable() throws IOException {
        byte[] small = png(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB));
        byte[] big = png(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB));
        assertThrows(WebotCaptchaUnsolvableException.class, () -> SliderGapLocator.locate(small, big));
    }

    @Test
    void testLocate_GarbageBytes_Unsolvable() {
        assertThrows(WebotCaptchaUnsolvableException.class, () -> SliderGapLocator.locate(new byte[]{1, 2, 3}, new byte[]{4}));
    }

    @Test
    void testLocate_FlatImages_Unsolvable() throws IOException {
        byte[] flat = png(new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB));
        assertThrows(WebotCaptchaUnsolvableException.class, () -> SliderGapLocator.locate(flat, flat));
    }

    /**
     * 生成背景图：随机纹理与线条，在 gapX 处挖一块深色缺口。
     */
    private static BufferedImage background(int gapX) {
        Random random = new Random(42);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            for (int y = 0; y < HEIGHT; y += 4) {
                graphics.setColor(new Color(90 + random.nextInt(120), 90 + random.nextInt(120), 90 + random.nextInt(120)));
                graphics.fillRect(0, y, WIDTH, 4);
            }
            for (int i = 0; i < 40; i++) {
                graphics.setColor(new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
                graphics.fillOval(random.nextInt(WIDTH), random.nextInt(HEIGHT), 20 + random.nextInt(40), 10 + random.nextInt(30));
            }
            // 缺口：深色方块加一圈亮边
            graphics.setColor(Color.BLACK);
            graphics.fillRect(gapX, 55, PIECE, PIECE);
            graphics.setColor(Color.WHITE);
            graphics.drawRect(gapX, 55, PIECE - 1, PIECE - 1);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    /**
     * 生成滑块小图：与缺口同位置的方块，带同样的亮边。
     */
    private static BufferedImage piece(int gapX) {
        BufferedImage piece = new BufferedImage(PIECE, PIECE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = piece.createGraphics();
        try {
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, PIECE, PIECE);
            graphics.setColor(Color.WHITE);
            graphics.drawRect(0, 0, PIECE - 1, PIECE - 1);
        } finally {
            graphics.dispose();
        }
        return piece;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

}
