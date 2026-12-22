package uw.dao.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import uw.common.annotation.MaskData;
import uw.common.annotation.MaskType;
import uw.common.jackson.MaskJacksonModule;
import uw.dao.DataEntity;
import uw.dao.DataUpdateInfo;
import uw.dao.TransactionException;
import uw.dao.annotation.ColumnMeta;
import uw.dao.annotation.TableMeta;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * uw-dao 写库前的掩码判定：带 @MaskData（或字段名命中按名规则）的字符串字段，值是掩码时不能落库。
 */
class EntityMaskGuardTest {

    /**
     * 测试实体：注解、通用类型、豁免、按名规则、非字符串各占一列。
     */
    @TableMeta(tableName = "uw_dao_mask_guard_test", tableType = "table")
    public static class GuardEntity implements DataEntity {

        @ColumnMeta(columnName = "id", dataType = "long", dataSize = 19, nullable = false, primaryKey = true)
        private long id;

        @ColumnMeta(columnName = "pass_col", dataType = "String", dataSize = 128, nullable = true)
        @MaskData
        private String pass;

        @ColumnMeta(columnName = "fixed_col", dataType = "String", dataSize = 128, nullable = true)
        @MaskData(value = MaskType.CUSTOM_FIXED, keepPrefix = 2, keepSuffix = 3)
        private String fixed;

        @ColumnMeta(columnName = "mobile_col", dataType = "String", dataSize = 32, nullable = true)
        @MaskData(MaskType.CN_MOBILE)
        private String mobile;

        @ColumnMeta(columnName = "note_col", dataType = "String", dataSize = 128, nullable = true)
        @MaskData(enabled = false)
        private String passNote;

        @ColumnMeta(columnName = "name_rule_col", dataType = "String", dataSize = 128, nullable = true)
        private String authPass;

        @ColumnMeta(columnName = "plain_col", dataType = "String", dataSize = 128, nullable = true)
        private String plain;

        @ColumnMeta(columnName = "count_col", dataType = "int", dataSize = 10, nullable = false)
        @MaskData
        private int secretCount;

        private transient DataUpdateInfo _UPDATED_INFO = null;

        private transient boolean _IS_LOADED;

        public long getId() {
            return id;
        }

        public void setId(long id) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "id", this.id, id, !_IS_LOADED);
            this.id = id;
        }

        public String getPass() {
            return pass;
        }

        public void setPass(String pass) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "pass", this.pass, pass, !_IS_LOADED);
            this.pass = pass;
        }

        public String getFixed() {
            return fixed;
        }

        public void setFixed(String fixed) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "fixed", this.fixed, fixed, !_IS_LOADED);
            this.fixed = fixed;
        }

        public String getMobile() {
            return mobile;
        }

        public void setMobile(String mobile) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "mobile", this.mobile, mobile, !_IS_LOADED);
            this.mobile = mobile;
        }

        public String getPassNote() {
            return passNote;
        }

        public void setPassNote(String passNote) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "passNote", this.passNote, passNote, !_IS_LOADED);
            this.passNote = passNote;
        }

        public String getAuthPass() {
            return authPass;
        }

        public void setAuthPass(String authPass) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "authPass", this.authPass, authPass, !_IS_LOADED);
            this.authPass = authPass;
        }

        public String getPlain() {
            return plain;
        }

        public void setPlain(String plain) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "plain", this.plain, plain, !_IS_LOADED);
            this.plain = plain;
        }

        public int getSecretCount() {
            return secretCount;
        }

        public void setSecretCount(int secretCount) {
            _UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "secretCount", this.secretCount, secretCount, !_IS_LOADED);
            this.secretCount = secretCount;
        }

        @Override
        public String ENTITY_TABLE() {
            return "uw_dao_mask_guard_test";
        }

        @Override
        public String ENTITY_NAME() {
            return "掩码写库兜底测试";
        }

        @Override
        public Serializable ENTITY_ID() {
            return getId();
        }

        @Override
        public DataUpdateInfo GET_UPDATED_INFO() {
            return _UPDATED_INFO;
        }

        @Override
        public void CLEAR_UPDATED_INFO() {
            _UPDATED_INFO = null;
        }

    }

    /**
     * 按名规则是全局静态，用完清掉，不带到别的测试。
     */
    @AfterEach
    void clearNameRules() {
        MaskJacksonModule.replaceNameRules(Map.of());
    }

    static boolean masked(GuardEntity entity, String field) throws Exception {
        Field f = GuardEntity.class.getDeclaredField(field);
        f.setAccessible(true);
        try {
            return EntityCommandImpl.isMaskedForUpdate(f, entity);
        } catch (TransactionException e) {
            throw new IllegalStateException(e);
        }
    }

    static GuardEntity of(String pass, String fixed, String mobile, String passNote, String authPass, String plain) {
        GuardEntity e = new GuardEntity();
        e.setPass(pass);
        e.setFixed(fixed);
        e.setMobile(mobile);
        e.setPassNote(passNote);
        e.setAuthPass(authPass);
        e.setPlain(plain);
        e.setSecretCount(3);
        return e;
    }

    static boolean maskedOnInsert(GuardEntity entity, String field) throws Exception {
        Field f = GuardEntity.class.getDeclaredField(field);
        f.setAccessible(true);
        try {
            return EntityCommandImpl.isMasked(f, entity);
        } catch (TransactionException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 注解的口令列：update 时掩码与空白都不写，null、真值可以；insert 只拒掩码，空白口令不拦。
     */
    @Test
    void passwordColumn() throws Exception {
        assertTrue(masked(of("****", null, null, null, null, null), "pass"));
        assertTrue(masked(of("******", null, null, null, null, null), "pass"));
        assertTrue(masked(of(" **** ", null, null, null, null, null), "pass"));
        assertTrue(masked(of("", null, null, null, null, null), "pass"));
        assertTrue(masked(of("  ", null, null, null, null, null), "pass"));
        assertFalse(masked(of(null, null, null, null, null, null), "pass"));
        assertFalse(masked(of("real", null, null, null, null, null), "pass"));
        assertFalse(masked(of("a*", null, null, null, null, null), "pass"));

        assertTrue(maskedOnInsert(of("****", null, null, null, null, null), "pass"));
        assertFalse(maskedOnInsert(of("", null, null, null, null, null), "pass"));
        assertFalse(maskedOnInsert(of("  ", null, null, null, null, null), "pass"));
        assertFalse(maskedOnInsert(of(null, null, null, null, null, null), "pass"));
        assertFalse(maskedOnInsert(of("real", null, null, null, null, null), "pass"));
    }

    /**
     * 其它类型按各自的类型判：只有符合该类型掩码形状的不能写，空白与真值可以。
     */
    @Test
    void otherTypesFollowTheirOwnShape() throws Exception {
        // CUSTOM_FIXED(2,3)
        assertTrue(masked(of(null, "ab****cde", null, null, null, null), "fixed"));
        assertFalse(masked(of(null, "ab**cde", null, null, null, null), "fixed"));
        assertFalse(masked(of(null, "", null, null, null, null), "fixed"));
        assertFalse(masked(of(null, null, null, null, null, null), "fixed"));
        assertFalse(masked(of(null, "real-value", null, null, null, null), "fixed"));
        // CN_MOBILE
        assertTrue(masked(of(null, null, "138****5678", null, null, null), "mobile"));
        assertFalse(masked(of(null, null, "13812345678", null, null, null), "mobile"));
        assertFalse(masked(of(null, null, "", null, null, null), "mobile"));
    }

    /**
     * enabled = false 的字段即使值是掩码、字段名像口令，也不拦。
     */
    @Test
    void disabledAnnotationIsNeverBlocked() throws Exception {
        MaskJacksonModule.registerNameRules(Map.of("pass", MaskType.PASSWORD));
        assertFalse(masked(of(null, null, null, "****", null, null), "passNote"));
    }

    /**
     * 没打注解的字段：没登记按名规则时不拦；登记后字段名含词干的按规则拦，真值与 null 不拦。
     */
    @Test
    void nameRule() throws Exception {
        assertFalse(masked(of(null, null, null, null, "****", null), "authPass"));

        MaskJacksonModule.registerNameRules(Map.of("PASS", MaskType.PASSWORD));
        assertTrue(masked(of(null, null, null, null, "******", null), "authPass"));
        assertTrue(masked(of(null, null, null, null, "  ", null), "authPass"));
        assertFalse(masked(of(null, null, null, null, "real", null), "authPass"));
        assertFalse(masked(of(null, null, null, null, null, null), "authPass"));
        // 不含词干的字段不受影响
        assertFalse(masked(of(null, null, null, null, null, "****"), "plain"));
    }

    /**
     * 非字符串字段打了注解也不拦。
     */
    @Test
    void nonStringIsIgnored() throws Exception {
        assertFalse(masked(of(null, null, null, null, null, null), "secretCount"));
    }

}
