package uw.common.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 掩码标记：标在字符串属性上，经 Jackson 序列化时自动输出掩码。
 * <p>
 * {@code uw-common} 的 {@code JsonUtils} 与 Spring 容器的 JsonMapper 都挂了掩码模块，所以接口响应、
 * 数据历史快照、日志里经它们输出的对象都会掩码；库里仍存明文，程序内部读到的仍是真值。
 * 自己 {@code new} 出来的 JsonMapper 没有这个模块。
 * <p>
 * 掩码类型是 {@link MaskType} 的常量，静态导入后可以直接写 {@code @MaskData(CN_MOBILE)}。
 * <p>
 * 用法：
 * <pre>{@code
 * import static uw.common.annotation.MaskType.PASSWORD;
 * import static uw.common.annotation.MaskType.CN_MOBILE;
 *
 * public class Host {
 *
 *     @MaskData                                  // 口令，固定输出 ****；等于 @MaskData(PASSWORD)
 *     private String agentSecret;
 *
 *     @MaskData(CN_MOBILE)                       // 其它数据，按类型输出
 *     private String mobile;
 *
 *     @MaskData(value = CUSTOM_FIXED, keepPrefix = 2, keepSuffix = 3)
 *     private String apiKey;
 *
 *     @MaskData(enabled = false)                 // 字段名像口令但不是，登记了按名规则时用它豁免
 *     private String secretTips;
 * }
 * }</pre>
 * <p>
 * 只对 String 生效，标在别的类型上不处理并记一条警告。值为 null 时输出 null，接口上看得出“没设置”与“已设置”。
 * 空串或空白对口令类型同样输出 null。
 * <p>
 * <b>只管出口，不管入口</b>：反序列化时提交什么值就是什么值。前端把出口的掩码原样回传时，修改接口要自己识别，
 * 写法固定为“非空且不是掩码才覆盖”：
 * <pre>{@code
 * if (StringUtils.isNotBlank(pass) && !MaskUtils.isMask(MaskType.PASSWORD, pass)) {
 *     db.setAgentSecret(pass);
 * }
 * }</pre>
 * uw-dao 在写库时另有兜底：带本注解（或命中按名规则）的列，值是掩码时 update 不写这一列、insert 直接报错，
 * 所以漏写了上面的判断也不会把掩码存进库。口令列的值是空白时 update 同样不写。
 * <p>
 * <b>不能往返</b>：带本注解的对象经 JSON 序列化再解析回来，口令是掩码串，不是真值。
 * 要把真值转成 JSON 存下来再读回的地方，用没挂模块的 JsonMapper。
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface MaskData {

    /**
     * 掩码类型，缺省口令。
     *
     * @return 掩码类型
     */
    MaskType value() default MaskType.PASSWORD;

    /**
     * 保留前几位，只对 {@link MaskType#CUSTOM_FIXED} 与 {@link MaskType#CUSTOM_STARS} 有意义，其它类型忽略。
     *
     * @return 保留前几位
     */
    int keepPrefix() default 0;

    /**
     * 保留后几位，只对 {@link MaskType#CUSTOM_FIXED} 与 {@link MaskType#CUSTOM_STARS} 有意义，其它类型忽略。
     *
     * @return 保留后几位
     */
    int keepSuffix() default 0;

    /**
     * 是否掩码。false 表示显式声明“这个属性不掩码”：序列化原样输出，
     * 登记了按名规则时字段名命中词干也不处理，uw-dao 的写库兜底对它也不生效。
     *
     * @return 是否掩码
     */
    boolean enabled() default true;

}
