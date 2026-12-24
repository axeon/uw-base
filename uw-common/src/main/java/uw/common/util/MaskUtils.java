package uw.common.util;

import java.util.Arrays;
import java.util.regex.Pattern;

import uw.common.annotation.MaskType;

/**
 * 数据脱敏工具类，对敏感信息（手机号、身份证、银行卡、邮箱、姓名、车牌、Token 等）做掩码处理。
 * <p>
 * 约定：
 * <ul>
 *   <li>所有方法对 {@code null} 输入返回 {@code null}，不抛异常。</li>
 *   <li>过短无法脱敏的输入（长度不足以保留明文片段时），整体替换为 {@link #TOO_SHORT_MASK}。</li>
 *   <li>脱敏仅用于回显、日志、展示等非安全存储场景；不可作为加密手段。</li>
 * </ul>
 * <p>
 * 两类 API：
 * <ul>
 *   <li>通用 {@link #mask(String, int, int, String)} —— 中间填充<strong>固定掩码串</strong>（默认 {@link #FIXED_MASK}），
 *       不随原文长度变化，不泄漏长度结构，适合凭证/密钥。</li>
 *   <li>业务语义化方法（{@link #maskCnMobile(String)} 等）—— 中间<strong>按原文长度逐位填星</strong>，
 *       符合「138****5678」的直觉展示，适用于固定格式字段。</li>
 * </ul>
 * <p>
 * 中国特有脱敏方法以 {@code Cn} 前缀命名，
 * 如 {@link #maskCnMobile(String)}、{@link #maskCnIdCard(String)}、{@link #maskCnName(String)}。
 *
 * @see ValidateUtils
 */
public final class MaskUtils {

    /**
     * 口令脱敏固定输出的掩码（十个星号）。口令字段在页面上常常单独占一行，四个星号太短不好看，所以比 {@link #FIXED_MASK} 长。
     */
    public static final String PASSWORD_MASK = "**********";

    /**
     * 输入过短、保留不下首尾时的整体输出（四个星号）；口令以外的类型都用它。
     */
    public static final String TOO_SHORT_MASK = "****";

    /**
     * 固定掩码串（四个星号）：{@link #mask(String, int, int)}、{@link #maskSecret(String)} 等类型填在保留的首尾之间，不随原值长度变化。
     */
    public static final String FIXED_MASK = "****";

    /**
     * IPv4 掩码的形状，如 {@code 192.168.*.*}。
     */
    private static final Pattern IPV4_MASK = Pattern.compile("^\\d{1,3}\\.\\d{1,3}\\.\\*\\.\\*$");

    /**
     * 邮箱掩码的形状：本地部分与域名里顶级域名之前的那一段各自保留首尾各 1 位、中间是星号，更前面的子域与顶级域名原样，
     * 如 {@code a***e@e*****e.com}；长度 1 的段原样，长度 2 的段是“首字符 + 1 个星号”。
     */
    private static final Pattern EMAIL_MASK = Pattern.compile("^[^*@.](\\*+[^*@.]?)?@([^.@*]+\\.)?[^*@.](\\*+[^*@.]?)?(\\.[^*@]+)*$");

    private MaskUtils() {
    }

    // ==================== 通用脱敏（固定掩码串） ====================

    /**
     * 通用字符串脱敏：保留前 {@code keepPrefix} 位与后 {@code keepSuffix} 位，中间以 {@code mask} 填充。
     * <p>
     * 规则：
     * <ul>
     *   <li>{@code input} 为 {@code null} 返回 {@code null}。</li>
     *   <li>{@code keepPrefix}/{@code keepSuffix} 小于 0 按 0 处理。</li>
     *   <li>当 {@code keepPrefix + keepSuffix >= input.length()} 时（无法保留中间段），整体返回 {@link #TOO_SHORT_MASK}。</li>
     *   <li>{@code mask} 为 {@code null} 时使用默认 {@link #FIXED_MASK}。</li>
     * </ul>
     * <p>
     * 注意：中间填充的是<strong>固定掩码串</strong>，不随原文长度变化（不泄漏长度结构）。
     * 若需要「按原文长度逐位填星」（如手机号展示），请使用 {@link #maskByLength(String, int, int)}
     * 或对应的业务语义化方法。
     *
     * @param input      原始字符串
     * @param keepPrefix 保留前缀长度
     * @param keepSuffix 保留后缀长度
     * @param mask       中间填充的掩码字符串
     * @return 脱敏后的字符串
     */
    public static String mask(String input, int keepPrefix, int keepSuffix, String mask) {
        if (input == null) {
            return null;
        }
        int prefix = Math.max(keepPrefix, 0);
        int suffix = Math.max(keepSuffix, 0);
        int len = input.length();
        if (prefix + suffix >= len) {
            return TOO_SHORT_MASK;
        }
        String middle = (mask == null) ? FIXED_MASK : mask;
        StringBuilder sb = new StringBuilder(prefix + middle.length() + suffix);
        if (prefix > 0) {
            sb.append(input, 0, prefix);
        }
        sb.append(middle);
        if (suffix > 0) {
            sb.append(input, len - suffix, len);
        }
        return sb.toString();
    }

    /**
     * 通用字符串脱敏：保留前后指定位数，中间填充默认 {@link #FIXED_MASK}。
     *
     * @param input      原始字符串
     * @param keepPrefix 保留前缀长度
     * @param keepSuffix 保留后缀长度
     * @return 脱敏后的字符串
     */
    public static String mask(String input, int keepPrefix, int keepSuffix) {
        return mask(input, keepPrefix, keepSuffix, FIXED_MASK);
    }

    /**
     * 通用字符串脱敏：保留前 {@code keepPrefix} 位与后 {@code keepSuffix} 位，中间按原文长度逐位填星。
     * <p>
     * 示例：{@code maskByLength("13812345678", 3, 4) -> "138****5678"}，
     * 星号数量等于被掩码的字符数。
     *
     * @param input      原始字符串
     * @param keepPrefix 保留前缀长度
     * @param keepSuffix 保留后缀长度
     * @return 脱敏后的字符串
     */
    public static String maskByLength(String input, int keepPrefix, int keepSuffix) {
        if (input == null) {
            return null;
        }
        int prefix = Math.max(keepPrefix, 0);
        int suffix = Math.max(keepSuffix, 0);
        int len = input.length();
        if (prefix + suffix >= len) {
            return TOO_SHORT_MASK;
        }
        int masked = len - prefix - suffix;
        StringBuilder sb = new StringBuilder(len);
        if (prefix > 0) {
            sb.append(input, 0, prefix);
        }
        for (int i = 0; i < masked; i++) {
            sb.append('*');
        }
        if (suffix > 0) {
            sb.append(input, len - suffix, len);
        }
        return sb.toString();
    }

    /**
     * 凭证类脱敏（Token / 密钥 / 密文等）：保留前4后4，中间固定掩码（不泄漏长度）。
     * 输入长度 ≤ 8 时整体返回 {@link #TOO_SHORT_MASK}。
     *
     * @param secret 凭证字符串
     * @return 脱敏后的字符串
     */
    public static String maskSecret(String secret) {
        return mask(secret, 4, 4);
    }

    /**
     * 口令脱敏：固定输出 {@link #PASSWORD_MASK}，不看原值长度（口令的长度本身是信息），也不保留任何一位。
     * 与其它方法不同，入参为 null、空串或空白时返回 null，接口上分得出“没设置”与“已设置”。
     *
     * @param password 口令
     * @return 固定的 {@link #PASSWORD_MASK}
     */
    public static String maskPassword(String password) {
        return password == null || password.isBlank() ? null : PASSWORD_MASK;
    }

    /**
     * 判断一个值是不是指定类型掩码后的输出，用于修改接口区分“前端回传的掩码”与“用户新填的值”。
     * <p>
     * <b>只看形状，不校验原值</b>：掩码输出是确定的“头部保留位 + 星号 + 尾部保留位”，一个值要同时满足三条才算该类型的掩码：
     * <ol>
     *   <li>总长度是该类型的（定长类型）。</li>
     *   <li>星号只出现在被掩区间，且个数正好是该类型会输出的个数。</li>
     *   <li>头尾的保留位里没有星号。</li>
     * </ol>
     * 掩码方法本身不校验输入，对位数不对的输入也会照掩，所以星号个数与总长度在这里按标准数据显式写出，
     * 由单测逐个类型与掩码方法的输出对照。例如手机号是 3 位 + 恰好 4 个星号 + 4 位，共 11 位：
     * {@code 138****5678} 是掩码，{@code 138****567}（10 位）、{@code 138*****678}（5 个星号）都不是。
     * <p>
     * 几个特殊形状：
     * <ul>
     *   <li>{@link MaskType#PASSWORD}：不保留任何位，整个是星号即是，{@code ****}、{@code ******} 都算。</li>
     *   <li>{@link MaskType#EMAIL}：{@code @} 前后各有一段保留首尾各 1 位，如 {@code a***e@e*****e.com}。</li>
     *   <li>{@link MaskType#IPV4}：前两段原样、后两段各一个星号，如 {@code 192.168.*.*}。</li>
     *   <li>{@link #TOO_SHORT_MASK} 即 {@code ****}：各类型在原值太短、保留不下时的整体输出，对哪个类型都算掩码。</li>
     * </ul>
     * 不定长的类型（固话、护照、银行卡等）只限定长度范围，范围内的星号个数随原值长度变化。
     * <p>
     * null、空串、空白都返回 false。值的首尾空白会先去掉再判。
     * <p>
     * 典型用法（没提交或回传掩码都不覆盖）：
     * <pre>{@code
     * if (StringUtils.isNotBlank(pass) && !MaskUtils.isMask(MaskType.PASSWORD, pass)) {
     *     db.setAuthPass(pass);
     * }
     * }</pre>
     *
     * @param type       掩码类型
     * @param value      待判定的值
     * @param keepPrefix 保留前几位，只对 {@link MaskType#CUSTOM_FIXED} 与 {@link MaskType#CUSTOM_STARS} 有意义
     * @param keepSuffix 保留后几位，只对 {@link MaskType#CUSTOM_FIXED} 与 {@link MaskType#CUSTOM_STARS} 有意义
     * @return true = 是该类型的掩码
     */
    public static boolean isMask(MaskType type, String value, int keepPrefix, int keepSuffix) {
        if (value == null) {
            return false;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            return false;
        }
        if (TOO_SHORT_MASK.equals(v)) {
            return true;
        }
        return switch (type) {
            case PASSWORD -> v.chars().allMatch(c -> c == '*');
            case SECRET -> hasMaskShape(v, 4, 4, 4, 4);
            case CN_MOBILE -> hasMaskShape(v, 3, 4, 4, 4);
            case CN_ID_CARD -> hasMaskShape(v, 6, 8, 8, 4);
            case CN_USCC -> hasMaskShape(v, 4, 10, 10, 4);
            case CN_PLATE_NO -> hasMaskShape(v, 3, 2, Integer.MAX_VALUE, 2);
            case IMEI -> hasMaskShape(v, 6, 7, 7, 2);
            case TAX_NO -> (v.length() == 15 || v.length() == 17 || v.length() == 18 || v.length() == 20) && hasMaskShape(v, 4, 1, Integer.MAX_VALUE, 4);
            case BANK_CARD -> hasMaskShape(v, 4, 8, 11, 4);
            case TELEPHONE -> hasMaskShape(v, 4, 1, Integer.MAX_VALUE, 2);
            case PASSPORT -> hasMaskShape(v, 2, 1, Integer.MAX_VALUE, 2);
            case WECHAT_ID -> hasMaskShape(v, 1, 1, Integer.MAX_VALUE, 1);
            case CN_NAME -> hasMaskShape(v, 1, 1, Integer.MAX_VALUE, 0);
            case ADDRESS -> hasMaskShape(v, 6, 1, Integer.MAX_VALUE, 0);
            case EMAIL -> EMAIL_MASK.matcher(v).matches();
            case IPV4 -> IPV4_MASK.matcher(v).matches();
            case CUSTOM_FIXED -> hasMaskShape(v, keepPrefix, 4, 4, keepSuffix);
            case CUSTOM_STARS -> hasMaskShape(v, keepPrefix, 1, Integer.MAX_VALUE, keepSuffix);
        };
    }

    /**
     * 判断是否为“头部 + 星号 + 尾部”的掩码形状：头部与尾部不含星号，中间的星号个数在给定范围内。
     *
     * @param value         去掉首尾空白后的值
     * @param head          头部保留几位
     * @param minStars      星号最少几个
     * @param maxStars      星号最多几个
     * @param tail          尾部保留几位
     * @return true = 符合形状
     */
    private static boolean hasMaskShape(String value, int head, int minStars, int maxStars, int tail) {
        int stars = value.length() - head - tail;
        if (stars < minStars || stars > maxStars) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            boolean star = value.charAt(i) == '*';
            if (star != (i >= head && i < head + stars)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断一个值是不是指定预设类型的掩码，规则见 {@link #isMask(MaskType, String, int, int)}。
     *
     * @param type  掩码类型
     * @param value 待判定的值
     * @return true = 是该类型的掩码
     */
    public static boolean isMask(MaskType type, String value) {
        return isMask(type, value, 0, 0);
    }

    // ==================== 业务语义化脱敏（按原长填星） ====================

    /**
     * 中国大陆手机号脱敏：保留前3后4，中间4位逐位填星。
     * 示例：{@code 13812345678 -> 138****5678}。
     *
     * @param mobile 手机号
     * @return 脱敏后的手机号
     */
    public static String maskCnMobile(String mobile) {
        return maskByLength(mobile, 3, 4);
    }

    /**
     * 固定电话脱敏：保留区号（前4位）与末尾2位，中间逐位填星。
     * 示例：{@code 01012345678 -> 0101****78}。
     *
     * @param telephone 固定电话
     * @return 脱敏后的固定电话
     */
    public static String maskTelephone(String telephone) {
        return maskByLength(telephone, 4, 2);
    }

    /**
     * 中国大陆身份证号脱敏（18位）：保留前6后4，中间8位逐位填星。
     * 示例：{@code 110101199001011234 -> 110101********1234}。
     *
     * @param idCard 身份证号
     * @return 脱敏后的身份证号
     */
    public static String maskCnIdCard(String idCard) {
        return maskByLength(idCard, 6, 4);
    }

    /**
     * 护照号脱敏：保留前2后2，中间逐位填星。
     * 示例：{@code E12345678 -> E1******78}。
     *
     * @param passport 护照号
     * @return 脱敏后的护照号
     */
    public static String maskPassport(String passport) {
        return maskByLength(passport, 2, 2);
    }

    /**
     * 中文姓名脱敏：保留首字，其余逐位填星。
     * 示例：{@code 张三 -> 张*}，{@code 欧阳修 -> 欧**}。
     *
     * @param name 姓名
     * @return 脱敏后的姓名
     */
    public static String maskCnName(String name) {
        if (name == null) {
            return null;
        }
        if (name.length() <= 1) {
            return TOO_SHORT_MASK;
        }
        return maskByLength(name, 1, 0);
    }

    /**
     * 银行卡号脱敏：保留前4后4，中间逐位填星。
     * 示例：{@code 6222021234567890 -> 6222********7890}。
     *
     * @param bankCard 银行卡号
     * @return 脱敏后的银行卡号
     */
    public static String maskBankCard(String bankCard) {
        return maskByLength(bankCard, 4, 4);
    }

    /**
     * 邮箱脱敏：{@code @} 前的本地部分、{@code @} 后域名里顶级域名之前的那一段，都保留首尾各 1 位，中间逐位填星；
     * 更前面的子域与顶级域名原样。
     * 示例：{@code alice@example.com -> a***e@e*****e.com}，{@code ab@x.com -> a*@x.com}，
     * {@code tom@mail.example.com -> t*m@mail.e*****e.com}。
     * 无 {@code @} 或本地部分为空时整体返回 {@link #TOO_SHORT_MASK}。
     *
     * @param email 邮箱
     * @return 脱敏后的邮箱
     */
    public static String maskEmail(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            // 无 @ 或本地部分为空
            return TOO_SHORT_MASK;
        }
        String local = maskEmailSegment(email.substring(0, at));
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        if (dot < 0) {
            return local + "@" + maskEmailSegment(domain);
        }
        int start = domain.lastIndexOf('.', dot - 1) + 1;
        return local + "@" + domain.substring(0, start) + maskEmailSegment(domain.substring(start, dot)) + domain.substring(dot);
    }

    /**
     * 邮箱里一个词（本地部分或一个域名词）的掩码：保留首尾各 1 位，中间逐位填星。
     * 长度 1 时原样；长度 2 时保留首字符，第 2 位换成 1 个星号。
     */
    private static String maskEmailSegment(String segment) {
        if (segment.length() <= 2) {
            return segment.charAt(0) + repeat('*', segment.length() - 1);
        }
        return segment.charAt(0) + repeat('*', segment.length() - 2) + segment.charAt(segment.length() - 1);
    }

    /**
     * 中国车牌号脱敏：保留前3位（省份简称+字母+第1位序号）与末2位，中间逐位填星。
     * 示例：{@code 京A12345 -> 京A1**45}，{@code 京AD12345（新能源8位）-> 京AD***45}。
     * 长度 ≤ 5 时整体返回 {@link #TOO_SHORT_MASK}。
     *
     * @param plateNo 车牌号
     * @return 脱敏后的车牌号
     */
    public static String maskCnPlateNo(String plateNo) {
        if (plateNo == null) {
            return null;
        }
        if (plateNo.length() <= 5) {
            return TOO_SHORT_MASK;
        }
        return maskByLength(plateNo, 3, 2);
    }

    /**
     * 统一社会信用代码脱敏（18位）：保留前4后4，中间逐位填星。
     * 示例：{@code 911101081234561234 -> 9111**********1234}。
     *
     * @param uscc 统一社会信用代码
     * @return 脱敏后的统一社会信用代码
     */
    public static String maskCnUscc(String uscc) {
        return maskByLength(uscc, 4, 4);
    }

    /**
     * 纳税人识别号（税号）脱敏：保留前4后4，中间逐位填星。
     * <p>
     * 中国纳税人识别号长度不固定（常见 15、18、20 位，企业常与统一社会信用代码相同），
     * 本方法按原长逐位填星，兼容各类长度。若确知为 18 位 CN_USCC，可优先使用 {@link #maskCnUscc(String)}。
     * 示例：{@code 911101081234561234 -> 9111**********1234}。
     *
     * @param taxNo 纳税人识别号
     * @return 脱敏后的纳税人识别号
     * @see #maskCnUscc(String)
     */
    public static String maskCnTaxNo(String taxNo) {
        return maskByLength(taxNo, 4, 4);
    }

    /**
     * 详细地址脱敏：保留前6位（通常含省市区关键信息），其余逐位填星。
     * <p>
     * 注意：地址脱敏粒度较粗，若需精确到「保留省市区」需结合具体地址格式。
     *
     * @param address 详细地址
     * @return 脱敏后的地址
     */
    public static String maskAddress(String address) {
        return maskByLength(address, 6, 0);
    }

    /**
     * IMEI（国际移动设备识别码）脱敏：保留前6（TAC 型号核准号）后2（备查尾号），中间逐位填星。
     * <p>
     * 兼容 15 位 IMEI 与 16 位 IMEISV。
     * 示例：{@code 490154203237518 -> 490154*******18}。
     *
     * @param imei IMEI
     * @return 脱敏后的 IMEI
     */
    public static String maskImei(String imei) {
        return maskByLength(imei, 6, 2);
    }

    /**
     * 微信号脱敏：保留首字符与末1位，中间逐位填星。
     * <p>
     * 微信号长度 6~20 位、字母开头，保留首字符符合社交展示惯例。
     * 示例：{@code alice_wx -> a******x}，{@code tom -> t*m}。
     * 长度 ≤ 2 时整体返回 {@link #TOO_SHORT_MASK}。
     *
     * @param wechatId 微信号
     * @return 脱敏后的微信号
     */
    public static String maskWechatId(String wechatId) {
        if (wechatId == null) {
            return null;
        }
        if (wechatId.length() <= 2) {
            return TOO_SHORT_MASK;
        }
        return maskByLength(wechatId, 1, 1);
    }

    /**
     * IPv4 地址脱敏：保留前两段，后两段替换为 {@code *.*}。
     * 示例：{@code 192.168.1.100 -> 192.168.*.*}。
     * 非标准 IPv4 格式（非 4 段数字）时整体返回 {@link #TOO_SHORT_MASK}。
     *
     * @param ip IPv4 地址
     * @return 脱敏后的 IP
     */
    public static String maskIpv4(String ip) {
        if (ip == null) {
            return null;
        }
        String[] parts = ip.split("\\.", -1);
        if (parts.length != 4 || Arrays.stream(parts).anyMatch(p -> p.isEmpty() || !isDigits(p))) {
            return TOO_SHORT_MASK;
        }
        return parts[0] + "." + parts[1] + ".*.*";
    }

    // ==================== 内部方法 ====================

    /**
     * 判断字符串是否全为数字。
     *
     * @param s 字符串
     * @return 全为数字返回 true
     */
    private static boolean isDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * 重复字符 {@code n} 次。
     *
     * @param c 字符
     * @param n 重复次数，小于 0 按 0 处理
     * @return 由 {@code n} 个 {@code c} 组成的字符串
     */
    private static String repeat(char c, int n) {
        if (n <= 0) {
            return "";
        }
        char[] arr = new char[n];
        Arrays.fill(arr, c);
        return new String(arr);
    }
}
