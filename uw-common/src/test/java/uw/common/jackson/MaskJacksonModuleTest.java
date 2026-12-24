package uw.common.jackson;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.ser.std.ToStringSerializer;
import uw.common.annotation.MaskData;
import uw.common.annotation.MaskType;
import uw.common.util.JsonUtils;
import uw.common.util.MaskUtils;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 掩码模块：出按注解或按名规则掩码，进原样接收。
 */
class MaskJacksonModuleTest {

    record Bean(@MaskData String password, @MaskData(MaskType.CN_MOBILE) String mobile,
                @MaskData(value = MaskType.CUSTOM_FIXED, keepPrefix = 2, keepSuffix = 3) String fixed,
                @MaskData(value = MaskType.CUSTOM_STARS, keepPrefix = 2, keepSuffix = 3) String byLength,
                @MaskData(enabled = false) String passNote, String plain) {
    }

    record Off(String authPass, String cookie) {
    }

    record Named(String authPass, String cookie) {
    }

    record Renamed(@JsonProperty("secretValue") String password, @JsonProperty("plain") String pwd,
                   @MaskData(enabled = false) String passNote) {
    }

    /**
     * 私有字段加 getter 的普通 bean：序列化成员是 getter，按名规则要按字段名判，与 uw-dao 写库兜底同一个名字。
     */
    static class PlainBean {

        private String password = "real";

        public String getPassword() {
            return password;
        }

    }

    static class PlainBean2 {

        private String password = "real";

        public String getPassword() {
            return password;
        }

    }

    static class NoFieldBean {

        public String getTpassword() {
            return "real";
        }

    }

    static class ComputedBean {

        private final String name = "n";

        public String getPassword() {
            return "computed-" + name;
        }

    }

    record OwnSerializer(@MaskData @JsonSerialize(using = ToStringSerializer.class) String password) {
    }

    /**
     * 按名规则是全局静态，用完清掉，不带到别的测试。
     */
    @AfterEach
    void clearNameRules() {
        MaskJacksonModule.replaceNameRules(Map.of());
    }

    static Map<String, Object> map(JsonMapper mapper, Object bean) {
        return mapper.readValue(mapper.writeValueAsString(bean), new TypeReference<Map<String, Object>>() {
        });
    }

    static String field(JsonMapper mapper, Object bean, String name) {
        return (String) map(mapper, bean).get(name);
    }

    /**
     * 注解：各类型的输出形态，enabled = false 与没标的不处理；空串输出 null。
     */
    @Test
    void annotationMasksOnOutputAndKeepsNull() {
        JsonMapper mapper = JsonUtils.getJsonMapper();
        Bean bean = new Bean("p@ss", "13812345678", "abcdefg", "abcdefg", "note", "text");
        assertEquals("**********", field(mapper, bean, "password"));
        assertEquals("138****5678", field(mapper, bean, "mobile"));
        assertEquals("ab****efg", field(mapper, bean, "fixed"));
        assertEquals("ab**efg", field(mapper, bean, "byLength"));
        assertEquals("note", field(mapper, bean, "passNote"));
        assertEquals("text", field(mapper, bean, "plain"));

        Map<String, Object> empty = map(mapper, new Bean("", null, null, null, null, null));
        assertTrue(empty.containsKey("password"));
        assertNull(empty.get("password"));
    }

    /**
     * 每个类型与其对应的 MaskUtils 方法输出一致。
     */
    @Test
    void everyTypeFollowsMaskUtils() {
        String sample = "13812345678-abc-王";
        for (MaskType type : MaskType.values()) {
            String expected = switch (type) {
                case PASSWORD -> MaskUtils.maskPassword(sample);
                case SECRET -> MaskUtils.maskSecret(sample);
                case CN_MOBILE -> MaskUtils.maskCnMobile(sample);
                case TELEPHONE -> MaskUtils.maskTelephone(sample);
                case CN_ID_CARD -> MaskUtils.maskCnIdCard(sample);
                case PASSPORT -> MaskUtils.maskPassport(sample);
                case CN_NAME -> MaskUtils.maskCnName(sample);
                case BANK_CARD -> MaskUtils.maskBankCard(sample);
                case EMAIL -> MaskUtils.maskEmail(sample);
                case CN_PLATE_NO -> MaskUtils.maskCnPlateNo(sample);
                case CN_USCC -> MaskUtils.maskCnUscc(sample);
                case TAX_NO -> MaskUtils.maskCnTaxNo(sample);
                case ADDRESS -> MaskUtils.maskAddress(sample);
                case IMEI -> MaskUtils.maskImei(sample);
                case WECHAT_ID -> MaskUtils.maskWechatId(sample);
                case IPV4 -> MaskUtils.maskIpv4(sample);
                case CUSTOM_FIXED -> MaskUtils.mask(sample, 2, 3);
                case CUSTOM_STARS -> MaskUtils.maskByLength(sample, 2, 3);
            };
            assertEquals(expected, type.mask(sample, 2, 3), type.name());
            assertNull(type.mask(null, 2, 3), type.name());
        }
    }

    /**
     * 进：模块只管出口，反序列化时提交什么值就是什么值，掩码、空值都不改；识别掩码是修改接口与 uw-dao 的事。
     */
    @Test
    void inputIsTakenAsIs() {
        JsonMapper mapper = JsonUtils.getJsonMapper();
        assertEquals("****", mapper.readValue("{\"password\":\"****\",\"plain\":\"x\"}", Bean.class).password());
        assertEquals("******", mapper.readValue("{\"password\":\"******\",\"plain\":\"x\"}", Bean.class).password());
        assertEquals("  ", mapper.readValue("{\"password\":\"  \",\"plain\":\"x\"}", Bean.class).password());
        assertEquals(" p@ss ", mapper.readValue("{\"password\":\" p@ss \",\"plain\":\"x\"}", Bean.class).password());
        assertEquals("138****5678", mapper.readValue("{\"mobile\":\"138****5678\",\"plain\":\"x\"}", Bean.class).mobile());
        assertNull(mapper.readValue("{\"plain\":\"x\"}", Bean.class).password());
    }

    /**
     * 属性自带序列化器时不处理、不报错。
     */
    @Test
    void ownSerializerWinsOverMask() {
        JsonMapper mapper = JsonMapper.builder().addModule(new MaskJacksonModule()).build();
        assertEquals("{\"password\":\"real\"}", mapper.writeValueAsString(new OwnSerializer("real")));
    }

    /**
     * 按名规则：登记前不掩码，登记后字段名含词干的掩码、enabled = false 的豁免，JSON 里改了名仍按原字段名匹配。
     */
    @Test
    void nameRulesAreOffUntilRegisteredAndMatchFieldName() {
        JsonMapper off = JsonMapper.builder().addModule(new MaskJacksonModule()).build();
        assertEquals("real", field(off, new Off("real", "c=1"), "authPass"));
        assertEquals("c=1", field(off, new Off("real", "c=1"), "cookie"));

        // 规则是全局静态，关的场景要在登记之前验，用单独的类免得被前一个 mapper 的结果干扰
        MaskJacksonModule.registerNameRules(Map.of("PASS", MaskType.PASSWORD, "PWD", MaskType.PASSWORD, "cOoKiE", MaskType.PASSWORD));
        JsonMapper on = JsonMapper.builder().addModule(new MaskJacksonModule()).build();
        assertEquals("{\"authPass\":\"**********\",\"cookie\":\"**********\"}", on.writeValueAsString(new Named("real", "c=1")));

        // 规则按原字段名匹配，不按 JSON 里的键
        Renamed bean = new Renamed("a", "b", "note");
        assertEquals("{\"secretValue\":\"**********\",\"plain\":\"**********\",\"passNote\":\"note\"}", on.writeValueAsString(bean));
    }

    /**
     * 普通 bean 的按名规则按字段名判，与 uw-dao 写库兜底用同一个名字；没有字段只有 getter 的按 getter 去掉前缀后的名字判。
     * 序列化器按类型缓存，换规则后要用没序列化过的类。
     */
    @Test
    void nameRuleMatchesFieldNameOfPlainBean() {
        // 字段 password、getter getPassword：按字段名命中
        MaskJacksonModule.replaceNameRules(Map.of("pass", MaskType.PASSWORD));
        assertEquals("{\"password\":\"**********\"}", JsonUtils.toString(new PlainBean()));
        assertEquals(MaskType.PASSWORD, MaskJacksonModule.maskTypeOf(fieldOf(PlainBean.class, "password")));

        // 词干 dpass 只出现在 getter 名 getPassword 里，字段名 password 不含它：出口不掩码，与写库兜底一致
        MaskJacksonModule.replaceNameRules(Map.of("dpass", MaskType.PASSWORD));
        assertEquals("{\"password\":\"real\"}", JsonUtils.toString(new PlainBean2()));
        assertNull(MaskJacksonModule.maskTypeOf(fieldOf(PlainBean2.class, "password")));

        // 只有 getter、没有同名字段的属性
        MaskJacksonModule.replaceNameRules(Map.of("pass", MaskType.PASSWORD));
        assertEquals("{\"tpassword\":\"**********\"}", JsonUtils.toString(new NoFieldBean()));
        assertEquals("{\"password\":\"**********\"}", JsonUtils.toString(new ComputedBean()));
        assertNull(MaskJacksonModule.maskTypeOf(fieldOf(ComputedBean.class, "name")));
    }

    static Field fieldOf(Class<?> clazz, String name) {
        try {
            return clazz.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

}
