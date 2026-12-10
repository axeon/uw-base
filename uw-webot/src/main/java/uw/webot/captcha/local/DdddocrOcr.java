package uw.webot.captcha.local;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

/**
 * ddddocr 旧版模型（common_old.onnx）的本地图片字符识别。
 * <p>
 * 预处理与解码与 ddddocr 一致：等比缩放到高 64、转灰度、归一到 0 到 1、CTC 解码（去掉连续重复与空白符）。
 * 模型文件由使用方从 ddddocr 安装包里取出来放到 {@code model-dir}，本模块不带模型；字符集随模块自带。
 * 识别在调用方线程上执行，模型会话线程安全。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class DdddocrOcr {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(DdddocrOcr.class);

    /**
     * 模型输入高度。
     */
    private static final int INPUT_HEIGHT = 64;

    /**
     * 模型文件名。
     */
    public static final String MODEL_FILE = "common_old.onnx";

    /**
     * 模型会话，加载失败时为 null。
     */
    private final OrtSession session;

    /**
     * 字符集，下标是模型输出的类别号。
     */
    private final String[] charset;

    /**
     * 模型输入的名字。
     */
    private final String inputName;

    /**
     * ONNX 运行环境，随会话释放。
     */
    private final OrtEnvironment environment;

    /**
     * 加载模型。
     *
     * @param modelDir 模型所在目录
     * @throws WebotCaptchaUnsolvableException 模型或字符集加载失败
     */
    public DdddocrOcr(String modelDir) {
        this.charset = loadCharset();
        try {
            environment = OrtEnvironment.getEnvironment();
            Path file = Path.of(modelDir == null || modelDir.isBlank() ? "." : modelDir, MODEL_FILE);
            if (!Files.isRegularFile(file)) {
                throw new WebotCaptchaUnsolvableException("model not found: " + file);
            }
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                session = environment.createSession(file.toString(), options);
            }
            inputName = session.getInputNames().iterator().next();
            log.info("Local captcha OCR loaded: {}", file);
        } catch (OrtException e) {
            throw new WebotCaptchaUnsolvableException("cannot load OCR model: " + e, e);
        }
    }

    /**
     * 识别图片字符。
     *
     * @param imagePng 图片字节（PNG / JPEG / GIF / BMP）
     * @return 识别出的文字，可能为空串
     * @throws WebotCaptchaUnsolvableException 无法解码或推理失败
     */
    public synchronized String recognize(byte[] imagePng) {
        BufferedImage image;
        try {
            image = ImageOps.decode(imagePng);
        } catch (IOException e) {
            throw new WebotCaptchaUnsolvableException("cannot decode captcha image: " + e, e);
        }
        BufferedImage scaled = ImageOps.resizeToHeight(image, INPUT_HEIGHT);
        int width = scaled.getWidth();
        int height = scaled.getHeight();
        float[] input = new float[width * height];
        scaled.getRaster().getPixels(0, 0, width, height, input);
        for (int i = 0; i < input.length; i++) {
            input[i] /= 255f;
        }
        try {
            FloatBuffer buffer = FloatBuffer.allocate(input.length);
            buffer.put(input);
            buffer.rewind();
            OnnxTensor tensor = OnnxTensor.createTensor(environment, buffer, new long[]{1, 1, height, width});
            try (OrtSession.Result result = session.run(Collections.singletonMap(inputName, tensor))) {
                return decode(result.get(0).getValue());
            } finally {
                tensor.close();
            }
        } catch (OrtException e) {
            throw new WebotCaptchaUnsolvableException("OCR inference failed: " + e, e);
        }
    }

    /**
     * CTC 解码：对每个时间步取概率最大的类别，去掉空白符（类别 0）与连续重复，再映射成字符。
     * 模型输出是 [时间步, 1, 类别数]（批大小为 1 夹在中间），也可能遇到 [1, 时间步, 类别数]，两种都按时间步展开。
     */
    private String decode(Object output) {
        int[] indexes;
        if (output instanceof float[][][] tensor) {
            indexes = argmax(steps(tensor));
        } else if (output instanceof float[][][][] tensor) {
            indexes = argmax(steps(tensor[0]));
        } else if (output instanceof long[][][] tensor) {
            indexes = toIndexes(steps(tensor));
        } else if (output instanceof long[][][][] tensor) {
            indexes = toIndexes(steps(tensor[0]));
        } else {
            throw new WebotCaptchaUnsolvableException("unexpected OCR output type: " + output.getClass().getName());
        }
        StringBuilder text = new StringBuilder();
        int previous = -1;
        for (int index : indexes) {
            if (index != previous && index != 0 && index < charset.length) {
                text.append(charset[index]);
            }
            previous = index;
        }
        return text.toString();
    }

    /**
     * 把 [时间步, 1, 类别数] 或 [1, 时间步, 类别数] 整理成 [时间步][类别数]。
     */
    private static float[][] steps(float[][][] tensor) {
        if (tensor.length == 1) {
            return tensor[0];
        }
        float[][] result = new float[tensor.length][];
        for (int i = 0; i < tensor.length; i++) {
            result[i] = tensor[i][0];
        }
        return result;
    }

    /**
     * 模型输出的时间步：多个输入时取第一个。
     *
     * @param tensor 模型输出
     * @return 时间步
     */
    private static long[][] steps(long[][][] tensor) {
        if (tensor.length == 1) {
            return tensor[0];
        }
        long[][] result = new long[tensor.length][];
        for (int i = 0; i < tensor.length; i++) {
            result[i] = tensor[i][0];
        }
        return result;
    }

    /**
     * 每个时间步取得分最高的字符下标。
     *
     * @param steps 时间步
     * @return 字符下标
     */
    private static int[] argmax(float[][] steps) {
        int[] indexes = new int[steps.length];
        for (int i = 0; i < steps.length; i++) {
            int best = 0;
            for (int c = 1; c < steps[i].length; c++) {
                if (steps[i][c] > steps[i][best]) {
                    best = c;
                }
            }
            indexes[i] = best;
        }
        return indexes;
    }

    /**
     * 模型直接输出字符下标时原样取出。
     *
     * @param steps 时间步
     * @return 字符下标
     */
    private static int[] toIndexes(long[][] steps) {
        int[] indexes = new int[steps.length];
        for (int i = 0; i < steps.length; i++) {
            indexes[i] = (int) steps[i][0];
        }
        return indexes;
    }

    /**
     * 读取随模块自带的字符集：每行一个字符，行号即类别号，首行是空白符。
     */
    private static String[] loadCharset() {
        try (InputStream in = DdddocrOcr.class.getResourceAsStream("/uw/webot/captcha/ddddocr-charset-old.txt")) {
            if (in == null) {
                throw new WebotCaptchaUnsolvableException("charset resource not found");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n", -1);
        } catch (IOException e) {
            throw new WebotCaptchaUnsolvableException("cannot load charset: " + e, e);
        }
    }

}
