package uw.dao;

import org.junit.jupiter.api.Test;
import uw.common.response.ResponseData;
import uw.dao.util.DaoPropertiesManager;

import java.lang.ref.SoftReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.sql.SQLSyntaxErrorException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link DaoManager#getLatestErrors()}：当前线程上报错的 dao 调用的原始异常按发生顺序累积、取走即清、最多 8 条（软引用持有）；
 * 提示语的环境口径不变。不起连接池，经反射调用私有方法模拟失败。
 */
class DaoManagerLatestErrorsTest {

    /**
     * 一次失败：取到的是异常链里的原始异常（带堆栈），取走后再取为空。
     */
    @Test
    void getLatestErrors_returnsRootCauseThenClears() throws Exception {
        SQLSyntaxErrorException cause = new SQLSyntaxErrorException("boom", "42000", 1064);
        fail(new TransactionException("boom", cause));

        List<Throwable> errors = DaoManager.getLatestErrors();
        assertThat(errors).containsExactly(cause);
        assertThat(((SQLException) errors.get(0)).getErrorCode()).isEqualTo(1064);
        assertThat(DaoManager.getLatestErrors()).isEmpty();
    }

    /**
     * 异常链里没有原因时收 dao 自己的异常。
     */
    @Test
    void getLatestErrors_keepsDaoExceptionWhenNoCause() throws Exception {
        fail(new TransactionException("TableMetaInfo not found"));

        assertThat(DaoManager.getLatestErrors()).extracting(Throwable::getMessage).containsExactly("TableMetaInfo not found");
    }

    /**
     * 多次失败按发生顺序累积：连续多条 dao 调用都执行完再统一取（不超过上限时一条不丢），最后一条是最近一次。
     */
    @Test
    void getLatestErrors_accumulatesUntilTaken() throws Exception {
        fail(new TransactionException("a", new SQLException("first")));
        fail(new TransactionException("b", new SQLException("second")));

        List<Throwable> errors = DaoManager.getLatestErrors();
        assertThat(errors).extracting(Throwable::getMessage).containsExactly("first", "second");
        assertThat(errors.get(errors.size() - 1).getMessage()).isEqualTo("second");
    }

    /**
     * 没人取时条数不无限涨：超出上限后丢掉最早的，最近的一次始终留着。
     */
    @Test
    void getLatestErrors_isBounded() throws Exception {
        for (int i = 0; i < 200; i++) {
            fail(new TransactionException("e" + i));
        }

        List<Throwable> errors = DaoManager.getLatestErrors();
        assertThat(errors).hasSize(8);
        assertThat(errors.get(0).getMessage()).isEqualTo("e192");
        assertThat(errors.get(errors.size() - 1).getMessage()).isEqualTo("e199");
    }

    /**
     * 没有失败过、或此前都已取走时为空列表（不为 null）。
     */
    @Test
    void getLatestErrors_emptyWithoutFailure() {
        assertThat(DaoManager.getLatestErrors()).isEmpty();
    }

    /**
     * 失败记在当前线程上：子线程的失败只在子线程上取得到，主线程取不到。
     */
    @Test
    void getLatestErrors_isPerThread() throws Exception {
        List<String> childSeen = new ArrayList<>();
        Thread child = Thread.ofPlatform().start(() -> {
            try {
                fail(new TransactionException("child", new SQLException("from child")));
                childSeen.add(DaoManager.getLatestErrors().get(0).getMessage());
            } catch (Exception e) {
                childSeen.add(e.toString());
            }
        });
        child.join();

        assertThat(childSeen).containsExactly("from child");
        assertThat(DaoManager.getLatestErrors()).isEmpty();
    }

    /**
     * 虚拟线程上同样有效：记在虚拟线程自己身上。
     */
    @Test
    void getLatestErrors_worksOnVirtualThread() throws Exception {
        List<List<Throwable>> seen = new ArrayList<>();
        Thread virtual = Thread.ofVirtual().start(() -> {
            try {
                fail(new TransactionException("v", new SQLException("from virtual thread")));
                seen.add(DaoManager.getLatestErrors());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        virtual.join();

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0)).extracting(Throwable::getMessage).containsExactly("from virtual thread");
    }

    /**
     * 那条异常被内存回收后（软引用被清掉）取到空列表，不抛异常。
     */
    @Test
    @SuppressWarnings("unchecked")
    void getLatestErrors_emptyWhenReclaimed() throws Exception {
        fail(new TransactionException("a", new SQLException("a")));
        Field field = DaoManager.class.getDeclaredField("LATEST_ERRORS");
        field.setAccessible(true);
        ThreadLocal<SoftReference<List<Throwable>>> local = (ThreadLocal<SoftReference<List<Throwable>>>) field.get(null);
        local.set(new SoftReference<>(null));

        assertThat(DaoManager.getLatestErrors()).isEmpty();
    }

    /**
     * 记了根因，提示语的环境口径不变：非 dev/debug/test 仍是固定文案，data 为空。
     */
    @Test
    void responseTextUnchangedOutsideDevProfiles() throws Exception {
        DaoManager instance = instance();
        DaoPropertiesManager.setDevProfile(false);
        try {
            ResponseData<String> data = responseError(instance,
                    new TransactionException("x", new SQLSyntaxErrorException("boom", "42000", 1064)));
            assertThat(data.getMsg()).isEqualTo("数据库操作执行失败！");
            assertThat(data.getData()).isNull();
            assertThat(DaoManager.getLatestErrors()).hasSize(1);
        } finally {
            DaoPropertiesManager.setDevProfile(false);
        }
    }

    /** 模拟 dao 的一次失败：经私有的 responseError 产出失败响应。 */
    private static void fail(TransactionException ex) throws Exception {
        new DaoManagerLatestErrorsTest().responseError(new DaoManagerLatestErrorsTest().instance(), ex);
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
    ResponseData<String> responseError(DaoManager instance, TransactionException ex) throws Exception {
        Method method = DaoManager.class.getDeclaredMethod("responseError", Object.class, TransactionException.class);
        method.setAccessible(true);
        return (ResponseData<String>) method.invoke(instance, null, ex);
    }
}
