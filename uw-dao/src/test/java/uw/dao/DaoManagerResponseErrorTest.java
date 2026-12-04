package uw.dao;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uw.common.response.ResponseData;
import uw.dao.util.DaoPropertiesManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DaoManager 的异常封装：仅 dev/debug/test 环境在提示语里带完整堆栈，其他环境只返回固定错误文案。
 * 不起连接池，通过反射调用私有方法。
 */
class DaoManagerResponseErrorTest {

    /**
     * 按环境校验提示语。
     *
     * @param profiles 生效的 profile，空串表示无
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "uat", "dev", "debug", "test"})
    void responseError_stackOnlyInDevDebug(String profiles) {
        DaoManager instance = instance();
        TransactionException ex = new TransactionException("boom", new IllegalStateException("cause"));

        DaoPropertiesManager.setDevProfile(!profiles.isEmpty() && !"uat".equals(profiles));
        ResponseData<String> data = responseError(instance, ex);
        DaoPropertiesManager.setDevProfile(false);

        assertThat(data.getCode()).isEqualTo("uw.dao.transaction.error");
        assertThat(data.getData()).isNull();
        if (profiles.isEmpty() || "uat".equals(profiles)) {
            assertThat(data.getMsg()).isEqualTo("数据库操作执行失败！");
        } else {
            assertThat(data.getMsg()).startsWith("数据库操作执行失败！").contains("IllegalStateException: cause").contains("at uw.dao.DaoManagerResponseErrorTest");
        }
    }

    DaoManager instance() {
        try {
            Constructor<DaoManager> constructor = DaoManager.class.getDeclaredConstructor(DaoFactory.class);
            constructor.setAccessible(true);
            return constructor.newInstance((DaoFactory) null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    ResponseData<String> responseError(DaoManager instance, TransactionException ex) {
        try {
            Method method = DaoManager.class.getDeclaredMethod("responseError", Object.class, TransactionException.class);
            method.setAccessible(true);
            return (ResponseData<String>) method.invoke(instance, null, ex);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
