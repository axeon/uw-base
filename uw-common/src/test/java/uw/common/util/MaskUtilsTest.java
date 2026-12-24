package uw.common.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import uw.common.annotation.MaskType;

import java.util.EnumMap;
import java.util.Map;

/**
 * {@link MaskUtils} 单元测试。
 */
public class MaskUtilsTest {

    // ==================== 通用 mask（固定掩码串） ====================

    @Test
    void testIsMaskEveryType() {
        // 每个类型：掩码方法对标准数据的输出必须被判为掩码（形状规则与掩码方法逐个对照）；真实值、空值不是掩码
        Map<MaskType, String> real = new EnumMap<>(MaskType.class);
        real.put(MaskType.PASSWORD, "p@ssw0rd!");
        real.put(MaskType.SECRET, "abcdefghijklmnopqrstuvwxyz0123456789");
        real.put(MaskType.CN_MOBILE, "13812345678");
        real.put(MaskType.TELEPHONE, "01012345678");
        real.put(MaskType.CN_ID_CARD, "110101199001011234");
        real.put(MaskType.PASSPORT, "E12345678");
        real.put(MaskType.CN_NAME, "张三丰");
        real.put(MaskType.BANK_CARD, "6222021234567890123");
        real.put(MaskType.EMAIL, "someone@example.com");
        real.put(MaskType.CN_PLATE_NO, "京A12345");
        real.put(MaskType.CN_USCC, "91110000MA01ABCD2X");
        real.put(MaskType.TAX_NO, "91110000MA01ABCD2X");
        real.put(MaskType.ADDRESS, "北京市朝阳区某某路1号");
        real.put(MaskType.IMEI, "490154203237518");
        real.put(MaskType.WECHAT_ID, "wxid_abcdef");
        real.put(MaskType.IPV4, "192.168.1.100");
        for (Map.Entry<MaskType, String> e : real.entrySet()) {
            MaskType type = e.getKey();
            String masked = type.mask(e.getValue(), 0, 0);
            Assertions.assertTrue(MaskUtils.isMask(type, masked), type + " 的掩码输出应判为掩码: " + masked);
            Assertions.assertFalse(MaskUtils.isMask(type, e.getValue()), type + " 的真实值不应判为掩码");
            Assertions.assertFalse(MaskUtils.isMask(type, null), type.name());
            Assertions.assertFalse(MaskUtils.isMask(type, ""), type.name());
            Assertions.assertFalse(MaskUtils.isMask(type, "  "), type.name());
            // **** 是各类型在原值太短时的整体输出
            Assertions.assertTrue(MaskUtils.isMask(type, "****"), type.name());
        }
        Assertions.assertTrue(MaskUtils.isMask(MaskType.CUSTOM_FIXED, MaskType.CUSTOM_FIXED.mask("abcdefghij", 2, 3), 2, 3));
        Assertions.assertTrue(MaskUtils.isMask(MaskType.CUSTOM_STARS, MaskType.CUSTOM_STARS.mask("abcdefghij", 2, 3), 2, 3));
    }

    @Test
    void testIsMaskExactShape() {
        // 口令：整个是星号
        t(MaskType.PASSWORD, "****", "******", "*");
        f(MaskType.PASSWORD, "a*", "*a*", "***a");
        Assertions.assertTrue(MaskUtils.isMask(MaskType.PASSWORD, " **** "), "首尾空白先去掉再判");

        // 手机号：3 位 + 恰好 4 个星号 + 4 位，共 11 位
        t(MaskType.CN_MOBILE, "138****5678");
        f(MaskType.CN_MOBILE, "138****567", "138*****678", "1381***5678", "138****56789", "138****56*", "*38****5678");

        // 身份证：6 位 + 恰好 8 个星号 + 4 位
        t(MaskType.CN_ID_CARD, "110101********1234");
        f(MaskType.CN_ID_CARD, "110101*******1234", "110101*********1234");

        // 统一社会信用代码：4 位 + 恰好 10 个星号 + 4 位
        t(MaskType.CN_USCC, "9111**********CD2X");
        f(MaskType.CN_USCC, "9111*********CD2X");

        // 税号：15、17、18、20 位四种长度
        t(MaskType.TAX_NO, "9111*******1234", "9111*********1234", "9111**********1234", "9111************1234");
        f(MaskType.TAX_NO, "9111********1234", "9111***********1234");

        // IMEI：6 位 + 恰好 7 个星号 + 2 位
        t(MaskType.IMEI, "490154*******18");
        f(MaskType.IMEI, "490154******18", "490154********18");

        // 车牌：3 位 + 至少 2 个星号 + 2 位
        t(MaskType.CN_PLATE_NO, "京A1**45", "京AD***45");
        f(MaskType.CN_PLATE_NO, "京A*****", "京A1*45", "京A12**5", "京*A1**45");

        // 银行卡：4 位 + 8 到 11 个星号 + 4 位
        t(MaskType.BANK_CARD, "6222********0123", "6222***********0123");
        f(MaskType.BANK_CARD, "6222*******0123", "6222************0123");

        // 不定长：保留位数固定，星号至少 1 个
        t(MaskType.TELEPHONE, "0101*****78", "0101*78");
        f(MaskType.TELEPHONE, "01012345678", "0101*****7", "010*****78");
        t(MaskType.PASSPORT, "E1*****78", "E1**78");
        f(MaskType.PASSPORT, "E12345678", "E1*****7");
        t(MaskType.WECHAT_ID, "w*********f", "w*f");
        f(MaskType.WECHAT_ID, "wxid_abcdef", "w*********", "*********f");
        t(MaskType.CN_NAME, "张**", "欧***");
        f(MaskType.CN_NAME, "张三", "***");
        t(MaskType.ADDRESS, "北京市朝阳区*****");
        f(MaskType.ADDRESS, "北京市朝阳区某某路1号", "北京市*****");

        // 凭证：固定掩码串，4 位 + 恰好 4 个星号 + 4 位
        t(MaskType.SECRET, "abcd****WXYZ");
        f(MaskType.SECRET, "abc****WXYZ", "abcd**WXYZ", "abcd*****WXYZ", "abcd****WXYZ1", "abc*****WXYZ");

        // 邮箱：@ 前后各一段保留首尾各 1 位，长度 2 的段是“首字符 + 1 个星号”
        t(MaskType.EMAIL, "a***e@e*****e.com", "a*@x.com", "a@x.com", "a***e@g***l.com", "t*m@mail.e*****e.com", "a***e@l*******t", "a***e@o****e.co.uk");
        f(MaskType.EMAIL, "someone@example.com", "a****@example.com", "a***e@exam*le.com", "a**ce@example.com", "**ice@example.com", "a***e@e*****e.com*");

        // IPv4：前两段原样、后两段各一个星号
        t(MaskType.IPV4, "192.168.*.*");
        f(MaskType.IPV4, "192.168.1.*", "192.168.1.100", "192.*.*.*");

        // 通用类型：保留位数由调用方给
        tc(MaskType.CUSTOM_FIXED, new String[]{"ab****cde", "2", "3"});
        fc(MaskType.CUSTOM_FIXED, new String[]{"ab**cde", "2", "3"});
        fc(MaskType.CUSTOM_FIXED, new String[]{"ab*****cde", "2", "3"});
        tc(MaskType.CUSTOM_STARS, new String[]{"ab**cde", "2", "3"});
        tc(MaskType.CUSTOM_STARS, new String[]{"ab****cde", "2", "3"});
        fc(MaskType.CUSTOM_STARS, new String[]{"abcdefg", "2", "3"});

        // 跨类型：一个类型的掩码不是另一个类型的掩码
        f(MaskType.SECRET, "138****5678");
        f(MaskType.CN_ID_CARD, "138****5678");
        f(MaskType.CN_MOBILE, "110101********1234");
        f(MaskType.CN_MOBILE, "s******@example.com");
        f(MaskType.EMAIL, "138****5678");
    }

    private static void t(MaskType type, String... values) {
        for (String v : values) {
            Assertions.assertTrue(MaskUtils.isMask(type, v), type + " 应判为掩码: " + v);
        }
    }

    private static void f(MaskType type, String... values) {
        for (String v : values) {
            Assertions.assertFalse(MaskUtils.isMask(type, v), type + " 不应判为掩码: " + v);
        }
    }

    private static void tc(MaskType type, String[] v) {
        Assertions.assertTrue(MaskUtils.isMask(type, v[0], Integer.parseInt(v[1]), Integer.parseInt(v[2])), type + " 应判为掩码: " + v[0]);
    }

    private static void fc(MaskType type, String[] v) {
        Assertions.assertFalse(MaskUtils.isMask(type, v[0], Integer.parseInt(v[1]), Integer.parseInt(v[2])), type + " 不应判为掩码: " + v[0]);
    }

    @Test
    void testMaskPassword() {
        // 固定输出 PASSWORD_MASK，不看长度
        Assertions.assertEquals("**********", MaskUtils.maskPassword("a"));
        Assertions.assertEquals("**********", MaskUtils.maskPassword("abcdefghijklmnop"));
        Assertions.assertEquals("**********", MaskUtils.maskPassword("**********"));
        // 空值返回 null：分得出"没设置"与"已设置"
        Assertions.assertNull(MaskUtils.maskPassword(null));
        Assertions.assertNull(MaskUtils.maskPassword(""));
        Assertions.assertNull(MaskUtils.maskPassword("  "));
    }

    @Test
    void testMaskBasic() {
        Assertions.assertEquals("138****5678", MaskUtils.mask("13812345678", 3, 4));
        Assertions.assertEquals("ab****yz", MaskUtils.mask("abcdefghijxyz", 2, 2));
    }

    @Test
    void testMaskCustomMask() {
        Assertions.assertEquals("ab----yz", MaskUtils.mask("abcdefghijxyz", 2, 2, "----"));
        // mask 为 null 时回退默认 FIXED_MASK
        Assertions.assertEquals("ab****yz", MaskUtils.mask("abcdefghijxyz", 2, 2, null));
    }

    @Test
    void testMaskNullInput() {
        Assertions.assertNull(MaskUtils.mask(null, 3, 4));
        Assertions.assertNull(MaskUtils.mask(null, 3, 4, "----"));
    }

    @Test
    void testMaskTooShort() {
        // keepPrefix + keepSuffix >= length，整体脱敏
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.mask("123", 2, 2));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.mask("1234", 2, 2));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.mask("", 2, 2));
    }

    @Test
    void testMaskNegativeKeep() {
        // 负数按 0 处理
        Assertions.assertEquals("****yz", MaskUtils.mask("abcdefghijxyz", -1, 2));
        Assertions.assertEquals("abc****", MaskUtils.mask("abcdefghijxyz", 3, -2));
    }

    // ==================== maskByLength（按原长填星） ====================

    @Test
    void testMaskByLength() {
        // 中间星号数 = 被掩码字符数
        Assertions.assertEquals("138****5678", MaskUtils.maskByLength("13812345678", 3, 4));
        Assertions.assertEquals("ab*********yz", MaskUtils.maskByLength("abcdefghijxyz", 2, 2));
        Assertions.assertNull(MaskUtils.maskByLength(null, 1, 1));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskByLength("123", 2, 2));
    }

    // ==================== secret（固定掩码，凭证类） ====================

    @Test
    void testSecret() {
        // 固定掩码，不随长度变化
        Assertions.assertEquals("abcd****wxyz", MaskUtils.maskSecret("abcdefghijklmnopwxyz"));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskSecret("short"));
        Assertions.assertNull(MaskUtils.maskSecret(null));
    }

    // ==================== chinaMobile ====================

    @Test
    void testChinaMobile() {
        Assertions.assertEquals("138****5678", MaskUtils.maskCnMobile("13812345678"));
        Assertions.assertNull(MaskUtils.maskCnMobile(null));
    }

    // ==================== telephone ====================

    @Test
    void testTelephone() {
        Assertions.assertEquals("0101*****78", MaskUtils.maskTelephone("01012345678"));
        Assertions.assertNull(MaskUtils.maskTelephone(null));
    }

    // ==================== chinaIdCard ====================

    @Test
    void testChinaIdCard() {
        Assertions.assertEquals("110101********1234", MaskUtils.maskCnIdCard("110101199001011234"));
        Assertions.assertNull(MaskUtils.maskCnIdCard(null));
    }

    // ==================== passport ====================

    @Test
    void testPassport() {
        Assertions.assertEquals("E1*****78", MaskUtils.maskPassport("E12345678"));
        Assertions.assertNull(MaskUtils.maskPassport(null));
    }

    // ==================== chinaName ====================

    @Test
    void testChinaName() {
        Assertions.assertEquals("张*", MaskUtils.maskCnName("张三"));
        Assertions.assertEquals("欧**", MaskUtils.maskCnName("欧阳修"));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskCnName("张"));
        Assertions.assertNull(MaskUtils.maskCnName(null));
    }

    // ==================== bankCard ====================

    @Test
    void testBankCard() {
        Assertions.assertEquals("6222********7890", MaskUtils.maskBankCard("6222021234567890"));
        Assertions.assertNull(MaskUtils.maskBankCard(null));
    }

    // ==================== email ====================

    @Test
    void testEmail() {
        Assertions.assertEquals("a***e@e*****e.com", MaskUtils.maskEmail("alice@example.com"));
        Assertions.assertEquals("a***e@o****e.co", MaskUtils.maskEmail("alice@office.co"));
        // 长度 2 的段：首字符 + 1 个星号
        Assertions.assertEquals("a*@x.com", MaskUtils.maskEmail("ab@x.com"));
        Assertions.assertEquals("a***n@g****e.com", MaskUtils.maskEmail("admin@google.com"));
        // 多级域名：只掩顶级域名之前的那一段
        Assertions.assertEquals("t*m@mail.e*****e.com", MaskUtils.maskEmail("tom@mail.example.com"));
        // 域名没有点时整段当一个词
        Assertions.assertEquals("a***e@l*******t", MaskUtils.maskEmail("alice@localhost"));
        Assertions.assertNull(MaskUtils.maskEmail(null));
        // 无 @
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskEmail("noatsign"));
    }

    @Test
    void testEmailLocalPartSingleChar() {
        // 本地部分仅 1 字符，保留该字符
        Assertions.assertEquals("a@x.com", MaskUtils.maskEmail("a@x.com"));
    }

    // ==================== chinaPlateNo ====================

    @Test
    void testChinaPlateNo() {
        Assertions.assertEquals("京A1**45", MaskUtils.maskCnPlateNo("京A12345"));
        // 新能源8位
        Assertions.assertEquals("京AD***45", MaskUtils.maskCnPlateNo("京AD12345"));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskCnPlateNo("京A123"));
        Assertions.assertNull(MaskUtils.maskCnPlateNo(null));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskCnPlateNo("京"));
    }

    // ==================== chinaUscc ====================

    @Test
    void testChinaUscc() {
        // 18 位统一社会信用代码示例
        Assertions.assertEquals("9111**********1234", MaskUtils.maskCnUscc("911101081234561234"));
        Assertions.assertNull(MaskUtils.maskCnUscc(null));
    }

    // ==================== chinaTaxNo ====================

    @Test
    void testChinaTaxNo() {
        // 18 位税号（与 CN_USCC 同形）
        Assertions.assertEquals("9111**********1234", MaskUtils.maskCnTaxNo("911101081234561234"));
        // 20 位税号兼容（中间 12 位填星）
        Assertions.assertEquals("1234************7890", MaskUtils.maskCnTaxNo("12345678901234567890"));
        Assertions.assertNull(MaskUtils.maskCnTaxNo(null));
    }

    // ==================== address ====================

    @Test
    void testAddress() {
        // 17 字，保留前6（北京市海淀区），其余11位填星
        Assertions.assertEquals("北京市海淀区***********", MaskUtils.maskAddress("北京市海淀区中关村大街1号院2号楼"));
        Assertions.assertNull(MaskUtils.maskAddress(null));
    }

    // ==================== imei ====================

    @Test
    void testImei() {
        // 15 位 IMEI，保留前6后2，中间7位填星
        Assertions.assertEquals("490154*******18", MaskUtils.maskImei("490154203237518"));
        Assertions.assertNull(MaskUtils.maskImei(null));
    }

    // ==================== wechatId ====================

    @Test
    void testWechatId() {
        Assertions.assertEquals("a******x", MaskUtils.maskWechatId("alice_wx"));
        Assertions.assertEquals("t*m", MaskUtils.maskWechatId("tom"));
        // 长度 ≤ 2 整体脱敏
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskWechatId("ab"));
        Assertions.assertNull(MaskUtils.maskWechatId(null));
    }

    // ==================== ipv4 ====================

    @Test
    void testIpv4() {
        Assertions.assertEquals("192.168.*.*", MaskUtils.maskIpv4("192.168.1.100"));
        Assertions.assertNull(MaskUtils.maskIpv4(null));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskIpv4("not-an-ip"));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskIpv4("192.168.1"));
        Assertions.assertEquals(MaskUtils.TOO_SHORT_MASK, MaskUtils.maskIpv4("192.168.1.abc"));
    }
}
