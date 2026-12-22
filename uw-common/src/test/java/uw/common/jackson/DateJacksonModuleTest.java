package uw.common.jackson;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import uw.common.util.DateTools;
import uw.common.util.JsonUtils;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 日期模块：输出 ISO 字符串，解析交给 DateTools；关掉 ISO 后输出格式由 JsonMapper 的配置决定。JsonUtils 挂的是 ISO 这一种。
 */
class DateJacksonModuleTest {

    record Bean(Date date) {
    }

    /**
     * ISO 模式：输出与 DateTools.dateToString 一致，解析后是同一个时刻；JsonUtils 的行为与此相同。
     */
    @Test
    void isoOutputAndParse() {
        Date date = new Date(1760000000123L);
        String expected = DateTools.dateToString(date, DateTools.DATE_MILLIS_ISO);
        JsonMapper mapper = JsonMapper.builder().addModule(new DateJacksonModule()).build();
        assertEquals("{\"date\":\"" + expected + "\"}", mapper.writeValueAsString(new Bean(date)));
        assertEquals(date, mapper.readValue("{\"date\":\"" + expected + "\"}", Bean.class).date());
        assertEquals("{\"date\":\"" + expected + "\"}", JsonUtils.getJsonMapper().writeValueAsString(new Bean(date)));
        assertEquals(date, JsonUtils.getJsonMapper().readValue("{\"date\":\"" + expected + "\"}", Bean.class).date());
    }

    /**
     * 非 ISO 模式：不注册序列化器，输出格式由 JsonMapper 的配置决定（这里显式开启时间戳）；解析不受影响。
     */
    @Test
    void timestampOutputWhenIsoOff() {
        Date date = new Date(1760000000123L);
        JsonMapper mapper = JsonMapper.builder().addModule(new DateJacksonModule(false))
                .configure(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS, true).build();
        assertEquals("{\"date\":1760000000123}", mapper.writeValueAsString(new Bean(date)));
        assertEquals(date, mapper.readValue("{\"date\":1760000000123}", Bean.class).date());
    }

}
