package uw.common.util;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import uw.common.jackson.DateJacksonModule;
import uw.common.jackson.MaskJacksonModule;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.TimeZone;

/**
 * 基于Jackson 3 的Json工具类。
 * <p>
 * 序列化时带 {@link uw.common.annotation.MaskData}（或命中按名规则）的字符串属性输出掩码，反序列化原样接收、不改任何值；
 * 详见 {@link MaskJacksonModule}。
 * <p>
 * 这里的 JsonMapper 挂了掩码模块，所以 {@link #toString(Object)} 等所有序列化出口（含 {@code valueToTree} / {@code convertValue}）
 * 都会掩码。要把真值转成 JSON 存起来、转发出去再读回的地方，用没挂掩码模块的 {@link #getRawJsonMapper()}。
 *
 * @since 2018-03-01
 */
public class JsonUtils {

    private static final JsonMapper jsonMapper = jsonMapperInit(true);

    private static final JsonMapper rawJsonMapper = jsonMapperInit(false);

    /**
     * 初始化JsonMapper。
     *
     * @return
     */
    public static JsonMapper getJsonMapper() {
        return jsonMapper;
    }

    /**
     * 没挂掩码模块的 JsonMapper：其余配置与 {@link #getJsonMapper()} 相同，序列化输出真值。
     * 给“真值转成 JSON 再读回”的调用方用，比如任务参数、缓存值；对外响应仍走挂了掩码模块的那个。
     *
     * @return 不掩码的 JsonMapper
     */
    public static JsonMapper getRawJsonMapper() {
        return rawJsonMapper;
    }

    /**
     * Java 泛型绑定。
     *
     * @param parametrized
     * @param parameterClasses
     * @return
     */
    public static JavaType constructParametricType(Class<?> parametrized, Class<?>... parameterClasses) {
        return jsonMapper.getTypeFactory().constructParametricType(parametrized, parameterClasses);
    }

    /**
     * 解析json字节数组为对象。
     *
     * @param data
     * @param classType
     * @param <T>
     * @return
     */
    public static <T> T parse(byte[] data, Class<T> classType) throws RuntimeException {
        try {
            return (T) jsonMapper.readValue(data, classType);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + Arrays.toString(data), e);
        }
    }

    /**
     * 解析json字节数组为对象。
     *
     * @param data
     * @param typeRef
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T parse(byte[] data, TypeReference<T> typeRef) throws RuntimeException {
        try {
            return (T) jsonMapper.readValue(data, typeRef);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + Arrays.toString(data), e);
        }
    }

    /**
     * 解析json字节数组为对象。
     *
     * @param data
     * @param type
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T parse(byte[] data, JavaType type) throws RuntimeException {
        try {
            return jsonMapper.readValue(data, type);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + Arrays.toString(data), e);
        }
    }

    /**
     * 解析json字符串为对象。
     *
     * @param data
     * @param classType
     * @param <T>
     * @return
     */
    public static <T> T parse(String data, Class<T> classType) throws RuntimeException {
        try {
            return (T) jsonMapper.readValue(data, classType);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + data, e);
        }
    }

    /**
     * 解析json字符串为对象。
     *
     * @param data
     * @param typeRef
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T parse(String data, TypeReference<T> typeRef) throws RuntimeException {
        try {
            return (T) jsonMapper.readValue(data, typeRef);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + data, e);
        }
    }

    /**
     * 解析json字符串为对象。
     *
     * @param data
     * @param type
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T parse(String data, JavaType type) throws RuntimeException {
        try {
            return jsonMapper.readValue(data, type);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + data, e);
        }
    }


    /**
     * 解析json输入流为对象。
     *
     * @param inputStream
     * @param classType
     * @param <T>
     * @return
     */
    public static <T> T parse(InputStream inputStream, Class<T> classType) throws RuntimeException {
        try {
            return (T) jsonMapper.readValue(inputStream, classType);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + inputStream, e);
        }
    }

    /**
     * 解析json输入流为对象。
     *
     * @param inputStream
     * @param typeRef
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T parse(InputStream inputStream, TypeReference<T> typeRef) throws RuntimeException {
        try {
            return (T) jsonMapper.readValue(inputStream, typeRef);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + inputStream, e);
        }
    }

    /**
     * 解析json输入流为对象。
     *
     * @param content
     * @param type
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T parse(InputStream content, JavaType type) throws RuntimeException {
        try {
            return jsonMapper.readValue(content, type);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: InputStream", e);
        }
    }

    /**
     * 转换对象。
     *
     * @param object
     * @param classType
     * @param <T>
     * @return
     */
    public static <T> T convert(Object object, Class<T> classType) throws RuntimeException {
        try {
            return (T) jsonMapper.convertValue(object, classType);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + toString(object), e);
        }
    }

    /**
     * 转换对象。
     *
     * @param object
     * @param typeRef
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T convert(Object object, TypeReference<T> typeRef) throws RuntimeException {
        try {
            return (T) jsonMapper.convertValue(object, typeRef);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + toString(object), e);
        }
    }

    /**
     * 转换对象。
     *
     * @param object
     * @param type
     * @param <T>
     * @return
     * @throws RuntimeException
     */
    public static <T> T convert(Object object, JavaType type) throws RuntimeException {
        try {
            return jsonMapper.convertValue(object, type);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + toString(object), e);
        }
    }

    /**
     * 将对象序列化写入输出流。
     *
     * @param object
     * @throws RuntimeException
     */
    public static void write(Object object, OutputStream out) throws RuntimeException {
        try {
            jsonMapper.writeValue(out, object);
        } catch (Throwable e) {
            throw new RuntimeException(e.getMessage() + "! data: " + toString(object), e);
        }
    }


    /**
     * 将对象序列化为json字节数组。
     *
     * @param object
     * @return
     * @throws RuntimeException
     */
    public static byte[] toBytes(Object object) throws RuntimeException {
        try {
            return jsonMapper.writeValueAsBytes(object);
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    /**
     * 将对象序列化为json字符串。
     *
     * @param object
     * @return
     * @throws RuntimeException
     */
    public static String toString(Object object) throws RuntimeException {
        if (object instanceof String string) return string;
        try {
            return jsonMapper.writeValueAsString(object);
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    /**
     * 初始化jsonMapper。
     *
     * @return
     */
    private static JsonMapper jsonMapperInit(boolean mask) {
        // Jackson 3 中 ObjectMapper 构建后不可变，统一通过 JsonMapper.builder() 链式配置。
        JsonMapper.Builder builder = JsonMapper.builder()
                // 关闭未知属性报错
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .addModule(new DateJacksonModule(true))
                // 设置默认时区
                .defaultTimeZone(TimeZone.getDefault());
        // 只有对外输出用的那个挂掩码模块，存真值 JSON 的那个不挂
        if (mask) {
            builder.addModule(new MaskJacksonModule());
        }
        return builder.build();
    }

}
