package uw.common.jackson;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;
import uw.common.util.DateTools;

import java.util.Date;

/**
 * Jackson 日期模块：{@link Date} 序列化为 ISO 字符串（{@code yyyy-MM-dd'T'HH:mm:ss.SSSZZ}），解析时交给
 * {@link DateTools#stringToDate}，支持它认得的各种格式。
 * <p>
 * {@code uw.common.util.JsonUtils} 与 uw-common-app 的 Spring JsonMapper 都挂了本模块，两边的日期格式由此保持一致；
 * 改格式只改这里。uw-httpclient 调外部 HTTP 接口的那个 JsonMapper 也挂本模块，但有意不挂掩码模块（请求体是发往第三方的真值）。
 * <p>
 * {@link #DateJacksonModule(boolean)} 传 false 时不注册序列化器，日期的输出格式交给 JsonMapper 自己的配置：
 * Jackson 3 默认同样输出 ISO 字符串，开启了 {@code WRITE_DATES_AS_TIMESTAMPS} 才输出毫秒时间戳。反序列化器两种情况都注册。
 */
public class DateJacksonModule extends SimpleModule {

    private static final long serialVersionUID = 1L;

    /**
     * 构造模块，日期输出 ISO 字符串。
     */
    public DateJacksonModule() {
        this(true);
    }

    /**
     * 构造模块。
     *
     * @param iso true = 用 DateTools 的格式输出 ISO 字符串；false = 不注册序列化器，输出格式由 JsonMapper 的配置决定
     */
    public DateJacksonModule(boolean iso) {
        super("UwDateJacksonModule");
        // 注意：Jackson 3 的所有 JsonGenerator/JsonParser 方法只抛出 unchecked 的 JacksonException，
        // 所以 serialize/deserialize 重写不再声明 checked IOException（父类也未声明）
        addDeserializer(Date.class, new ValueDeserializer<Date>() {
            @Override
            public Date deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) {
                String dateString = jsonParser.getString();
                return DateTools.stringToDate(dateString);
            }
        });
        if (iso) {
            addSerializer(Date.class, new ValueSerializer<Date>() {
                @Override
                public void serialize(Date date, JsonGenerator jsonGenerator, SerializationContext serializationContext) {
                    jsonGenerator.writeString(DateTools.dateToString(date, DateTools.DATE_MILLIS_ISO));
                }
            });
        }
    }

}
