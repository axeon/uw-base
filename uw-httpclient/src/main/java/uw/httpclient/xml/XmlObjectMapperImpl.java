package uw.httpclient.xml;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.*;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.dataformat.xml.XmlMapper;
import uw.common.jackson.DateJacksonModule;
import uw.httpclient.exception.DataMapperException;
import uw.httpclient.http.DataObjectMapper;

import java.io.OutputStream;
import java.util.TimeZone;

/**
 * 基于 Jackson XML 的 {@link DataObjectMapper} XML 实现。
 * <p>
 * 内部持有一个全局共享的 {@link XmlMapper}，预配置：
 * 关闭未知属性报错、关闭日期时间戳、按统一 ISO 毫秒格式序列化 {@link java.util.Date}、使用系统默认时区。
 * <p>
 * 日期格式用 uw-common 的 {@link DateJacksonModule}，与 {@code JsonUtils}、Spring 的 JsonMapper、
 * {@link uw.httpclient.json.JsonObjectMapperImpl} 是同一个模块。有意不挂掩码模块：请求体是发往外部接口的真值。
 * <p>
 *
 * @since 2018-03-01
 */
public class XmlObjectMapperImpl implements DataObjectMapper {

    /**
     * 共享的 Jackson XmlMapper 实例，由 {@link #xmlMapperInit()} 初始化。
     */
    private final static XmlMapper xmlMapper = xmlMapperInit();

    /**
     * {@inheritDoc}
     */
    @Override
    public JavaType constructParametricType(Class<?> parametrized, Class<?>... parameterClasses) {
        return xmlMapper.getTypeFactory().constructParametricType(parametrized, parameterClasses);
    }

    /**
     * {@inheritDoc}
     * <p>当目标类型为 String 时直接透传；content 为 null 时返回 null。</p>
     */
    @Override
    public <T> T parse(String content, Class<T> classType) throws DataMapperException {
        if (classType == String.class) return (T) content;
        if (content == null) return null;
        try {
            return (T) xmlMapper.readValue(content, classType);
        } catch (Exception e) {
            throw new DataMapperException(e.getMessage() + ",data: " + content, e);
        }
    }

    /**
     * {@inheritDoc}
     * <p>content 为 null 时返回 null。</p>
     */
    @SuppressWarnings("unchecked")
    @Override
    public <T> T parse(String content, TypeReference<T> typeRef) throws DataMapperException {
        if (content == null) return null;
        try {
            return (T) xmlMapper.readValue(content, typeRef);
        } catch (Exception e) {
            throw new DataMapperException(e.getMessage() + ",data: " + content, e);
        }
    }

    /**
     * {@inheritDoc}
     * <p>content 为 null 时返回 null。</p>
     */
    @Override
    public <T> T parse(String content, JavaType type) throws DataMapperException {
        if (content == null) return null;
        try {
            return xmlMapper.readValue(content, type);
        } catch (Exception e) {
            throw new DataMapperException(e.getMessage() + ",data: " + content, e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void write(OutputStream out, Object value) throws DataMapperException {
        try {
            xmlMapper.writeValue(out, value);
        } catch (Exception e) {
            throw new DataMapperException(e.getMessage() + ",data: " + value, e);
        }
    }

    /**
     * {@inheritDoc}
     * <p>若对象已是 String 则直接返回。</p>
     */
    @Override
    public String toString(Object object) throws DataMapperException {
        if (object instanceof String string) return string;
        try {
            return xmlMapper.writeValueAsString(object);
        } catch (Throwable t) {
            throw new DataMapperException(t);
        }
    }

    /**
     * 初始化并返回预配置的 Jackson XmlMapper。
     *
     * @return 预配置的 XmlMapper。
     */
    private static XmlMapper xmlMapperInit() {
        // Jackson 3 中 XmlMapper 同样构建后不可变，通过 XmlMapper.builder() 链式配置。
        return XmlMapper.builder()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .addModule(new DateJacksonModule(true))
                // 设置默认时区
                .defaultTimeZone(TimeZone.getDefault())
                .build();
    }
}
