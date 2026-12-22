package uw.common.jackson;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.ValueSerializerModifier;
import uw.common.annotation.MaskData;
import uw.common.annotation.MaskType;
import uw.common.util.MaskUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Jackson 掩码模块：序列化时给带 {@link MaskData}（或命中按名规则）的字符串属性换上输出掩码的序列化器。
 * <p>
 * 只管出口，不管入口：反序列化时提交什么值就是什么值，不改成 null、不丢弃。前端回传的掩码要由修改接口自己识别，
 * 用 {@link MaskUtils#isMask(MaskType, String)}；uw-dao 在写库时另有兜底，掩码值不会被写进库。
 * <p>
 * {@code uw.common.util.JsonUtils} 与 uw-common-app 的 Spring JsonMapper 都挂了本模块。没打注解、没登记按名规则时它不做任何事。
 * <p>
 * 每个字符串属性按顺序判定：
 * <ol>
 *   <li>{@code @MaskData(enabled = false)}：不处理。</li>
 *   <li>带 {@link MaskData}：按注解的类型与保留位数掩码。属性自己带 {@code @JsonSerialize} 时以它为准，不处理并记警告。</li>
 *   <li>没有注解，但登记了按名规则且<b>原字段名</b>（不分大小写）含规则词干：按该词干的类型掩码，没有保留位数。
 *      JSON 里用 {@code @JsonProperty} 改了名的，仍按原字段名匹配。</li>
 *   <li>其它：不处理。</li>
 * </ol>
 * <p>
 * <b>按名规则</b>默认没有，由各中心经 {@link #registerNameRules(Map)} 登记。序列化器按类型缓存，
 * 登记必须早于该序列化器第一次序列化这些类型，所以放在启动类的静态块里。
 */
public class MaskJacksonModule extends SimpleModule {

    private static final Logger logger = LoggerFactory.getLogger(MaskJacksonModule.class);

    private static final long serialVersionUID = 1L;

    private static final Map<String, MaskType> NAME_RULES = new ConcurrentHashMap<>();

    /**
     * 登记按名规则：字段名（不分大小写；JSON 里改了名的按原字段名）含词干的，按该类型掩码，多次登记为累加。
     * 按名规则没有保留位数，登记通用类型等于全掩；多个词干同时命中时命中哪条不确定。
     * <p>
     * 没登记规则的中心靠单测守：扫描本中心的实体，字段名含口令词干的字符串字段必须带 {@link MaskData}。
     *
     * @param rules 词干 → 类型
     */
    public static void registerNameRules(Map<String, MaskType> rules) {
        rules.forEach((stem, maskType) -> NAME_RULES.put(stem.toLowerCase(), Objects.requireNonNull(maskType, "maskType")));
    }

    /**
     * 清空已有规则后重新登记。按名规则是全局静态，单测里登记过就要在收尾时清掉，不带到别的测试。
     *
     * @param rules 词干 → 类型
     */
    public static void replaceNameRules(Map<String, MaskType> rules) {
        NAME_RULES.clear();
        registerNameRules(rules);
    }

    /**
     * 按原字段名找按名规则。uw-dao 写库前的兜底也用它，和这里的掩码判定用同一份规则。
     *
     * @param fieldName 原字段名
     * @return 命中的类型，没有规则或没命中返回 null
     */
    public static MaskType nameRuleOf(String fieldName) {
        if (NAME_RULES.isEmpty()) {
            return null;
        }
        String lower = fieldName.toLowerCase();
        for (Map.Entry<String, MaskType> rule : NAME_RULES.entrySet()) {
            if (lower.contains(rule.getKey())) {
                return rule.getValue();
            }
        }
        return null;
    }

    /**
     * 取原字段名。成员是字段时就是字段名；成员是访问器（私有字段加 getter 的普通 bean）时先找它对应的字段，
     * 找不到（计算属性）才用访问器名。按名规则要和 uw-dao 写库兜底用的字段名对得上，所以这里不能直接用访问器名。
     *
     * @param member 属性对应的字段或访问器
     * @return 原字段名
     */
    private static String fieldName(AnnotatedMember member) {
        String name = member.getName();
        if (!(member.getMember() instanceof Method accessor)) {
            return name;
        }
        int prefixLength = name.startsWith("get") ? 3 : name.startsWith("is") ? 2 : 0;
        for (Class<?> clazz = member.getDeclaringClass(); clazz != null; clazz = clazz.getSuperclass()) {
            for (Field field : clazz.getDeclaredFields()) {
                String fieldName = field.getName();
                if (fieldName.equals(name) || fieldName.equalsIgnoreCase(prefixLength == 0 ? name : name.substring(prefixLength))) {
                    return fieldName;
                }
            }
        }
        return name;
    }

    /**
     * 判定一个实体字段要不要掩码、用哪个类型：非 String 不处理；带 {@link MaskData} 时 {@code enabled = false} 不处理，
     * 否则用注解的类型；没有注解时看字段名有没有命中按名规则。
     * <p>
     * 出口掩码与 uw-dao 写库前的兜底都走这里，两边对同一个字段的结论一致。
     *
     * @param field 实体字段
     * @return 掩码类型，不掩码返回 null
     */
    public static MaskType maskTypeOf(Field field) {
        return maskTypeOf(field.getName(), field.getType(), field.getAnnotation(MaskData.class));
    }

    /**
     * 判定一个属性要不要掩码、用哪个类型。注解优先，其次按名规则。
     *
     * @param name 原字段名
     * @param type 属性类型，只处理 String
     * @param mask 属性上的注解，没有为 null
     * @return 掩码类型，不掩码返回 null
     */
    private static MaskType maskTypeOf(String name, Class<?> type, MaskData mask) {
        if (!String.class.isAssignableFrom(type)) {
            if (mask != null) {
                logger.warn("MaskData ignored, not a String property: {}", name);
            }
            return null;
        }
        if (mask != null) {
            return mask.enabled() ? mask.value() : null;
        }
        return nameRuleOf(name);
    }

    /**
     * 构造模块。同一个模块可以挂到多个序列化器上。
     */
    public MaskJacksonModule() {
        super("UwMaskJacksonModule");
        setSerializerModifier(new ValueSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(SerializationConfig config, BeanDescription.Supplier beanDesc, List<BeanPropertyWriter> props) {
                for (BeanPropertyWriter prop : props) {
                    MaskData mask = prop.getAnnotation(MaskData.class);
                    String name = prop.getMember() == null ? prop.getName() : fieldName(prop.getMember());
                    MaskType maskType = maskTypeOf(name, prop.getType().getRawClass(), mask);
                    if (maskType != null && prop.getSerializer() != null) {
                        logger.warn("MaskData not applied, property has its own serializer: {}", name);
                    } else if (maskType != null) {
                        prop.assignSerializer(new MaskSerializer(value -> maskType.mask(value, mask == null ? 0 : mask.keepPrefix(), mask == null ? 0 : mask.keepSuffix())));
                    }
                }
                return props;
            }
        });
    }

    /**
     * 输出掩码的序列化器，每个属性一个，绑定该属性的类型与保留位数。
     */
    private static final class MaskSerializer extends ValueSerializer<Object> {

        private final UnaryOperator<String> masker;

        private MaskSerializer(UnaryOperator<String> masker) {
            this.masker = masker;
        }

        @Override
        public void serialize(Object value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString(masker.apply((String) value));
        }

    }

}
