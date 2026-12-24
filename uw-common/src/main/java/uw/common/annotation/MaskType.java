package uw.common.annotation;

import uw.common.util.MaskUtils;

/**
 * 掩码类型，每个值对应 {@link MaskUtils} 的一个方法；业务语义预设的保留位数以该方法为准。
 * <p>
 * 掩码形态分三种：
 * <ul>
 *   <li>固定长度全掩（{@link #PASSWORD}）：不保留任何原值，也不暴露长度。</li>
 *   <li>固定掩码串（{@link #SECRET}、{@link #CUSTOM_FIXED}）：保留首尾若干位，中间是固定的 {@code ****}，不暴露长度。</li>
 *   <li>按原长填星（其余）：保留首尾若干位，中间逐位填星，输出长度与原值相同。</li>
 * </ul>
 * 原值太短、保留不下首尾时，各方法整体返回 {@link MaskUtils#TOO_SHORT_MASK}。
 */
public enum MaskType {

    /**
     * 口令。固定输出 {@code **********}，不看原值长度：口令多长本身就是信息。空串或空白同样输出 null。
     */
    PASSWORD {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskPassword(input);
        }
    },

    /**
     * 凭证：Token、密钥、密文等较长的字符串。
     */
    SECRET {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskSecret(input);
        }
    },

    /**
     * 中国大陆手机号。
     */
    CN_MOBILE {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskCnMobile(input);
        }
    },

    /**
     * 固定电话。
     */
    TELEPHONE {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskTelephone(input);
        }
    },

    /**
     * 中国大陆身份证号。
     */
    CN_ID_CARD {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskCnIdCard(input);
        }
    },

    /**
     * 护照号。
     */
    PASSPORT {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskPassport(input);
        }
    },

    /**
     * 中国大陆姓名，保留姓氏。
     */
    CN_NAME {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskCnName(input);
        }
    },

    /**
     * 银行卡号。
     */
    BANK_CARD {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskBankCard(input);
        }
    },

    /**
     * 电子邮箱。
     */
    EMAIL {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskEmail(input);
        }
    },

    /**
     * 中国大陆车牌号。
     */
    CN_PLATE_NO {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskCnPlateNo(input);
        }
    },

    /**
     * 统一社会信用代码。
     */
    CN_USCC {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskCnUscc(input);
        }
    },

    /**
     * 纳税人识别号。
     */
    TAX_NO {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskCnTaxNo(input);
        }
    },

    /**
     * 地址。
     */
    ADDRESS {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskAddress(input);
        }
    },

    /**
     * 手机 IMEI。
     */
    IMEI {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskImei(input);
        }
    },

    /**
     * 微信号。
     */
    WECHAT_ID {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskWechatId(input);
        }
    },

    /**
     * IPv4 地址。
     */
    IPV4 {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskIpv4(input);
        }
    },

    /**
     * 通用，固定掩码串：保留前 {@code keepPrefix} 位与后 {@code keepSuffix} 位，中间填 {@code ****}。不泄露原值长度。
     */
    CUSTOM_FIXED {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.mask(input, keepPrefix, keepSuffix);
        }
    },

    /**
     * 通用，按原长填星：保留前 {@code keepPrefix} 位与后 {@code keepSuffix} 位，中间逐位填星。输出长度与原值相同。
     */
    CUSTOM_STARS {
        @Override
        public String mask(String input, int keepPrefix, int keepSuffix) {
            return MaskUtils.maskByLength(input, keepPrefix, keepSuffix);
        }
    };

    /**
     * 按本类型掩码。
     *
     * @param input      原值，为 null 时返回 null
     * @param keepPrefix 保留前几位，只有 {@link #CUSTOM_FIXED} 与 {@link #CUSTOM_STARS} 使用
     * @param keepSuffix 保留后几位，只有 {@link #CUSTOM_FIXED} 与 {@link #CUSTOM_STARS} 使用
     * @return 掩码结果
     */
    public abstract String mask(String input, int keepPrefix, int keepSuffix);

}
