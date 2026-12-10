package uw.dao;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.data.PageList;
import uw.common.data.PageRowSet;
import uw.common.dto.PageQueryParam;
import uw.common.dto.QueryParam;
import uw.common.response.ResponseData;
import uw.common.util.ExceptionUtils;
import uw.dao.util.DaoPropertiesManager;
import uw.dao.constant.DaoResponseCode;
import uw.dao.vo.QueryParamResult;
import uw.dao.vo.SqlExecuteStats;

import java.io.Serializable;
import java.lang.ref.SoftReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * DaoManager 是 DAO 的推荐入口类，提供了一系列 DAO 操作方法，统一以 {@link ResponseData} 返回结果。
 * <p>DaoManager 是 DaoFactory 的代理，相比直接使用 DaoFactory：
 * <ul>
 *   <li>用 {@link ResponseData} 包装返回值，调用方无需 try/catch {@link TransactionException}；</li>
 *   <li>生产环境异常只返回错误码，不向调用方泄漏 SQL 与参数；</li>
 *   <li>支持 {@code ResponseData} 的链式后处理（onSuccess/onError 等）。</li>
 * </ul>
 * 生产环境异常只返回固定文案；后台程序需要失败原因时，在 dao 调用返回失败后取 {@link #getLatestErrors()}。
 * <b>新代码统一使用 DaoManager</b>；事务与批量更新等定义在 DaoFactory 上的 API，可通过
 * {@link #getDaoFactory()} 获取。</p>
 * <p>注意：{@link #getInstance()} 每次返回新实例，持有独立的事务/批量状态，勿作为共享单例跨线程使用。</p>
 *
 * @author axeon
 */
public class DaoManager {

    /**
     * logger.
     */
    private static final Logger logger = LoggerFactory.getLogger(DaoManager.class);

    /**
     * 当前线程上自上次取走以来报错的 dao 调用的原始异常（按发生顺序，最多 {@link #LATEST_ERRORS_MAX} 条）。
     * 每个线程各一份、只在失败时写、取走即删，线程结束后随线程回收。
     * 用软引用持有：没人取时内存紧张会被回收，不会一直占着内存；内存充足时一直在，调用方不会取空。
     */
    private static final ThreadLocal<SoftReference<List<Throwable>>> LATEST_ERRORS = new ThreadLocal<>();

    /** {@link #LATEST_ERRORS} 最多留的条数：没人取时也不无限涨，满了丢最早的。 */
    private static final int LATEST_ERRORS_MAX = 8;

    /**
     * DaoFactory实例.
     */
    private final DaoFactory daoFactory;

    /**
     * 构造函数.
     *
     * @param daoFactory
     */
    private DaoManager(DaoFactory daoFactory) {
        this.daoFactory = daoFactory;
    }

    /**
     * 获取一个DaoManager实例。
     * <p>每次调用都返回新实例（内部包装一个新的 DaoFactory），持有独立的事务与批量更新状态，
     * 请勿作为共享单例跨线程使用。</p>
     *
     * @return DaoManager
     */
    public static DaoManager getInstance() {
        return new DaoManager(DaoFactory.getInstance());
    }

    /**
     * 获取一个DaoFactory实例.
     * <p>事务与批量更新 API 定义在 DaoFactory 上；DaoManager 已通过
     * {@link #beginTransaction()} / {@link #beginBatchUpdate()} 直接委派，通常无需手动调用本方法。</p>
     *
     * @return DaoFactory 实例
     */
    public DaoFactory getDaoFactory() {
        return daoFactory;
    }

    /**
     * 开启一个数据库事务，委派到内部 DaoFactory。
     * <p>事务状态绑定在当前 DaoManager 持有的 DaoFactory 实例上，本实例内所有 CRUD 操作
     * 自动纳入该事务；事务必须用同一个 DaoManager 实例操作，勿跨实例混用。</p>
     * <p>注意：{@link TransactionManager#commit()} / {@link TransactionManager#rollback()}
     * 仍可能抛出 {@link TransactionException}，调用方需 try/catch 处理（与 ResponseData 风格不同）。</p>
     *
     * @return TransactionManager 对象
     */
    public TransactionManager beginTransaction() {
        return daoFactory.beginTransaction();
    }

    /**
     * 开启批量更新，委派到内部 DaoFactory。
     * <p>批量更新<b>必须在事务中运行</b>：请先 {@link #beginTransaction()} 再 {@link #beginBatchUpdate()}，
     * 否则 PreparedStatement 处于 autoCommit，addBatch 的数据会被立即提交。</p>
     * <p>批量状态绑定在当前 DaoManager 持有的 DaoFactory 实例上，本实例内的 save/update/delete
     * 会自动走 addBatch；满 batchSize 自动 executeBatch，剩余批次由 {@code submit()} 提交。</p>
     *
     * @return BatchUpdateManager 对象
     */
    public BatchUpdateManager beginBatchUpdate() {
        return daoFactory.beginBatchUpdate();
    }

    /**
     * 获取一个java.sql.Connection连接。 请注意，这是一个原生的Connection对象，需确保手工关闭.
     *
     * @param configName 配置名
     * @return Connection对象
     * @throws SQLException SQL异常
     */
    public Connection getConnection(String configName) throws SQLException {
        return daoFactory.getConnection(configName);
    }

    /**
     * 根据表名和访问类型获取一个java.sql.Connection。 请注意，这是一个原生的Connection对象，需确保手工关闭.
     *
     * @param table  表名
     * @param access 访问类型。支持all/read/write
     * @return Connection对象
     * @throws SQLException SQL异常
     */
    public Connection getConnection(String table, String access) throws SQLException {
        return daoFactory.getConnection(table, access);
    }

    /**
     * 根据Entity来获取seq序列。 此序列通过一个系统数据库来维护，可以保证在分布式下的可用性.
     *
     * @param entityCls 实体类类型
     * @return seq序列
     */
    public long getSequenceId(Class<?> entityCls) {
        return daoFactory.getSequenceId(entityCls);
    }

    /**
     * 根据表名来获取seq序列。 此序列通过一个系统数据库来维护，可以保证在分布式下的可用性.
     *
     * @param seqName 表名
     * @return seq序列
     */
    public long getSequenceId(String seqName) {
        return daoFactory.getSequenceId(seqName);
    }

    /**
     * 根据表名和访问类型获取一个数据库连接配置名.
     *
     * @param table  表名
     * @param access 访问类型。支持all/read/write
     * @return 数据库连接配置名
     */
    public String getConnectionName(String table, String access) {
        return daoFactory.getConnectionName(table, access);
    }

    /**
     * 获取当前DaoManager实例下sql执行次数.
     *
     * @return sql执行次数
     */
    public Integer getInvokeCount() {
        return daoFactory.getInvokeCount();
    }

    /**
     * 获取当前DaoManager实例下的sql执行统计列表.
     *
     * @return 统计列表
     */
    public List<SqlExecuteStats> getSqlExecuteStatsList() {
        return daoFactory.getSqlExecuteStatsList();
    }

    /**
     * 关闭sql执行统计，将会影响getSqlExecuteStatsList的数据.
     */
    public void disableSqlExecuteStats() {
        daoFactory.disableSqlExecuteStats();
    }

    /**
     * 打开sql执行统计，将会影响getSqlExecuteStatsList的数据.
     */
    public void enableSqlExecuteStats() {
        daoFactory.enableSqlExecuteStats();
    }


    // save相关方法

    /**
     * 保存一个Entity实例，等效于insert.
     *
     * @param entity 要更新的对象
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> save(T entity) {
        try {
            return responseData(daoFactory.save(entity));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 保存一个Entity实例，等效于insert.
     *
     * @param connName 连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity   要更新的对象
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> save(String connName, T entity) {
        try {
            return responseData(daoFactory.save(connName, entity));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 保存一个Entity实例，等效于insert.
     *
     * @param entity    要更新的对象
     * @param tableName 指定表名
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> save(T entity, String tableName) {
        try {
            return responseData(daoFactory.save(entity, tableName));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 保存一个Entity实例，等效于insert.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity    要更新的对象
     * @param tableName 指定表名
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> save(String connName, T entity, String tableName) {
        try {
            return responseData(daoFactory.save(connName, entity, tableName));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 保存多个Entity实例，等效于insert values()().
     *
     * @param entityList 要保存的Entity实例集合
     * @return Entity实例集合
     */
    public <T extends DataEntity> ResponseData<List<T>> save(List<T> entityList) {
        try {
            return responseData(daoFactory.save(entityList));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 保存多个Entity实例，等效于insert values()().
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityList 要保存的Entity实例集合
     * @return Entity实例集合
     */
    public <T extends DataEntity> ResponseData<List<T>> save(String connName, List<T> entityList) {
        try {
            return responseData(daoFactory.save(connName, entityList));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 保存多个Entity实例，等效于insert values()().
     *
     * @param entityList 要保存的Entity实例集合
     * @param tableName  指定表名
     * @return Entity实例集合
     */
    public <T extends DataEntity> ResponseData<List<T>> save(List<T> entityList, String tableName) {
        try {
            return responseData(daoFactory.save(entityList, tableName));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 保存多个Entity实例，等效于insert values()().
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityList 要保存的Entity实例集合
     * @param tableName  指定表名
     * @return Entity实例集合
     */
    public <T extends DataEntity> ResponseData<List<T>> save(String connName, List<T> entityList, String tableName) {
        try {
            return responseData(daoFactory.save(connName, entityList, tableName));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    // update相关方法

    /**
     * 根据主键更新一个Entity实例，等效于update.
     *
     * @param entity 要更新的对象
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> update(T entity) {
        try {
            int effectedNum = daoFactory.update(entity);
            if (effectedNum < 1) {
                return ResponseData.warnCode(DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(entity);
            }
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据主键更新一个Entity实例，等效于update.
     *
     * @param connName 连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity   要更新的对象
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> update(String connName, T entity) {
        try {
            int effectedNum = daoFactory.update(connName, entity);
            if (effectedNum < 1) {
                return ResponseData.warnCode(DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(entity);
            }
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据主键更新一个Entity实例，等效于update.
     *
     * @param entity    要更新的对象
     * @param tableName 指定表名
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> update(T entity, String tableName) {
        try {
            int effectedNum = daoFactory.update(entity, tableName);
            if (effectedNum < 1) {
                return ResponseData.warnCode(DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(entity);
            }
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据主键更新一个Entity实例，等效于update.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity    要更新的对象
     * @param tableName 指定表名
     * @return Entity实例
     */
    public <T extends DataEntity> ResponseData<T> update(String connName, T entity, String tableName) {
        try {
            int effectedNum = daoFactory.update(connName, entity, tableName);
            if (effectedNum < 1) {
                return ResponseData.warnCode(DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(entity);
            }
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据QueryParam更新一个Entity实例，等效于update.
     *
     * @param entity     要更新的对象
     * @param queryParam 查询条件
     * @return 影响行数（0 行时返回 DATA_NOT_FOUND_WARN）
     */
    public <T extends DataEntity> ResponseData<Integer> update(T entity, QueryParam queryParam) {
        try {
            int effectedNum = daoFactory.update(entity, queryParam);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据QueryParam更新一个Entity实例，等效于update.
     *
     * @param entity     要更新的对象
     * @param queryParam 查询条件
     * @return int
     */
    public <T extends DataEntity> ResponseData<Integer> update(String connName, T entity, QueryParam queryParam) {
        try {
            int effectedNum = daoFactory.update(connName, entity, queryParam);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据QueryParam更新一个Entity实例，等效于update.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity     要更新的对象
     * @param tableName  指定表名
     * @param queryParam 查询条件
     * @return 影响行数（0 行时返回 DATA_NOT_FOUND_WARN）
     */
    public <T extends DataEntity> ResponseData<Integer> update(String connName, T entity, String tableName, QueryParam queryParam) {
        try {
            int effectedNum = daoFactory.update(connName, entity, tableName, queryParam);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    // delete相关方法

    /**
     * 根据主键删除一个Entity实例，等效于delete.
     *
     * @param entity 要更新的对象
     * @return int
     */
    public <T extends DataEntity> ResponseData<Integer> delete(T entity) {
        try {
            int effectedNum = daoFactory.delete(entity);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据主键删除一个Entity实例，等效于delete.
     *
     * @param connName 连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity   要更新的对象
     * @return int
     */
    public <T extends DataEntity> ResponseData<Integer> delete(String connName, T entity) {
        try {
            int effectedNum = daoFactory.delete(connName, entity);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据主键删除一个Entity实例，等效于delete.
     *
     * @param entity    要更新的对象
     * @param tableName 指定表名
     * @return int
     */
    public <T extends DataEntity> ResponseData<Integer> delete(T entity, String tableName) {
        try {
            int effectedNum = daoFactory.delete(entity, tableName);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据主键删除一个Entity实例，等效于delete.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entity    要更新的对象
     * @param tableName 指定表名
     * @return int
     */
    public <T extends DataEntity> ResponseData<Integer> delete(String connName, T entity, String tableName) {
        try {
            int effectedNum = daoFactory.delete(connName, entity, tableName);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据QueryParam删除信息，等效于delete.
     *
     * @param entityCls  实体类类型
     * @param queryParam 查询条件
     * @return 影响行数（0 行时返回 DATA_NOT_FOUND_WARN）
     */
    public <T extends DataEntity> ResponseData<Integer> delete(Class<T> entityCls, QueryParam queryParam) {
        try {
            int effectedNum = daoFactory.delete(entityCls, queryParam);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据QueryParam删除信息，等效于delete.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  实体类类型
     * @param queryParam 查询条件
     * @return 影响行数（0 行时返回 DATA_NOT_FOUND_WARN）
     */
    public <T extends DataEntity> ResponseData<Integer> delete(String connName, Class<T> entityCls, QueryParam queryParam) {
        try {
            int effectedNum = daoFactory.delete(connName, entityCls, queryParam);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 根据QueryParam删除信息，等效于delete.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  实体类类型
     * @param tableName  指定表名
     * @param queryParam 查询条件
     * @return 影响行数（0 行时返回 DATA_NOT_FOUND_WARN）
     */
    public <T extends DataEntity> ResponseData<Integer> delete(String connName, Class<T> entityCls, String tableName, QueryParam queryParam) {
        try {
            int effectedNum = daoFactory.delete(connName, entityCls, tableName, queryParam);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    // load相关方法

    /**
     * 根据指定的主键ID载入一个Entity实例.
     *
     * @param entityCls 要映射的对象类型
     * @param id        主键数值
     * @return PageList对象
     */
    public <T> ResponseData<T> load(Class<T> entityCls, Serializable id) {
        try {
            return responseData(daoFactory.load(entityCls, id));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据指定的主键ID载入一个Entity实例.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls 要映射的对象类型
     * @param id        主键数值
     * @return PageList对象
     */
    public <T> ResponseData<T> load(String connName, Class<T> entityCls, Serializable id) {
        try {
            return responseData(daoFactory.load(connName, entityCls, id));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据指定的主键ID载入一个Entity实例.
     *
     * @param entityCls 要映射的对象类型
     * @param tableName 指定表名
     * @param id        主键数值
     * @return PageList对象
     */
    public <T> ResponseData<T> load(Class<T> entityCls, String tableName, Serializable id) {
        try {
            return responseData(daoFactory.load(entityCls, tableName, id));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 根据指定的主键ID载入一个Entity实例.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls 要映射的对象类型
     * @param tableName 指定表名
     * @param id        主键数值
     * @return PageList对象
     */
    public <T> ResponseData<T> load(String connName, Class<T> entityCls, String tableName, Serializable id) {
        try {
            return responseData(daoFactory.load(connName, entityCls, tableName, id));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    // list相关方法

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String selectSql) {
        try {
            return responseData(daoFactory.list(entityCls, selectSql));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String selectSql, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.list(entityCls, selectSql, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageList列表
     * @throws TransactionException 事务异常
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String selectSql, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.list(entityCls, selectSql, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String selectSql) {
        try {
            return responseData(daoFactory.list(connName, entityCls, selectSql));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String selectSql, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.list(connName, entityCls, selectSql, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageList列表
     * @throws TransactionException 事务异常
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String selectSql, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.list(connName, entityCls, selectSql, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @param paramList 查询SQL的绑定参数
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String selectSql, Object[] paramList) {
        try {
            return responseData(daoFactory.list(entityCls, selectSql, paramList));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @param paramList 查询SQL的绑定参数
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String selectSql, Object[] paramList) {
        try {
            return responseData(daoFactory.list(connName, entityCls, selectSql, paramList));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.list(entityCls, selectSql, paramList, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.list(connName, entityCls, selectSql, paramList, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.list(entityCls, selectSql, paramList, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  要映射的对象类型
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.list(connName, entityCls, selectSql, paramList, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls      要映射的对象类型
     * @param pageQueryParam 分页查询对象
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, PageQueryParam pageQueryParam) {
        try {
            return responseData(daoFactory.list(entityCls, pageQueryParam));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param entityCls      要映射的对象类型
     * @param tableName      附加表名，在特定分表情况下。
     * @param pageQueryParam 分页查询对象
     * @return PageList列表
     * @throws TransactionException 事务异常
     */
    public <T> ResponseData<PageList<T>> list(Class<T> entityCls, String tableName, PageQueryParam pageQueryParam) {
        try {
            return responseData(daoFactory.list(entityCls, tableName, pageQueryParam));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName
     * @param entityCls      要映射的对象类型
     * @param pageQueryParam 分页查询对象
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, PageQueryParam pageQueryParam) {
        try {
            return responseData(daoFactory.list(connName, entityCls, pageQueryParam));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    /**
     * 根据指定的映射类型，返回一个PageList列表.
     *
     * @param connName
     * @param entityCls      要映射的对象类型
     * @param tableName      附加表名，在特定分表情况下。
     * @param pageQueryParam 分页查询对象
     * @return PageList列表
     */
    public <T> ResponseData<PageList<T>> list(String connName, Class<T> entityCls, String tableName, PageQueryParam pageQueryParam) {
        try {
            return responseData(daoFactory.list(connName, entityCls, tableName, pageQueryParam));
        } catch (TransactionException e) {
            return responseError(PageList.empty(), e);
        }
    }

    // ===== queryForList: 委托到 list() 方法 =====

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String selectSql) {
        return list(entityCls, selectSql);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String selectSql, int startIndex, int resultNum) {
        return list(entityCls, selectSql, startIndex, resultNum);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String selectSql, int startIndex, int resultNum, boolean autoCount) {
        return list(entityCls, selectSql, startIndex, resultNum, autoCount);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String selectSql, Object[] paramList) {
        return list(entityCls, selectSql, paramList);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum) {
        return list(entityCls, selectSql, paramList, startIndex, resultNum);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum, boolean autoCount) {
        return list(entityCls, selectSql, paramList, startIndex, resultNum, autoCount);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String selectSql) {
        return list(connName, entityCls, selectSql);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String selectSql, int startIndex, int resultNum) {
        return list(connName, entityCls, selectSql, startIndex, resultNum);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String selectSql, int startIndex, int resultNum, boolean autoCount) {
        return list(connName, entityCls, selectSql, startIndex, resultNum, autoCount);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String selectSql, Object[] paramList) {
        return list(connName, entityCls, selectSql, paramList);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum) {
        return list(connName, entityCls, selectSql, paramList, startIndex, resultNum);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String selectSql, Object[] paramList, int startIndex, int resultNum, boolean autoCount) {
        return list(connName, entityCls, selectSql, paramList, startIndex, resultNum, autoCount);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, PageQueryParam pageQueryParam) {
        return list(entityCls, pageQueryParam);
    }

    public <T> ResponseData<PageList<T>> queryForList(Class<T> entityCls, String tableName, PageQueryParam pageQueryParam) {
        return list(entityCls, tableName, pageQueryParam);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, PageQueryParam pageQueryParam) {
        return list(connName, entityCls, pageQueryParam);
    }

    public <T> ResponseData<PageList<T>> queryForList(String connName, Class<T> entityCls, String tableName, PageQueryParam pageQueryParam) {
        return list(connName, entityCls, tableName, pageQueryParam);
    }

    // query相关方法

    /**
     * 查询单个基本数值（单个字段）.
     *
     * @param cls 要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql 查询的SQL
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForValue(Class<T> cls, String sql) {
        try {
            return responseData(daoFactory.queryForValue(cls, sql));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个基本数值（单个字段）.
     *
     * @param connName 连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param cls      要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql      查询的SQL
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForValue(String connName, Class<T> cls, String sql) {
        try {
            return responseData(daoFactory.queryForValue(connName, cls, sql));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个基本数值（单个字段）.
     *
     * @param cls       要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql       查询的SQL
     * @param paramList 查询SQL的参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForValue(Class<T> cls, String sql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForValue(cls, sql, paramList));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个基本数值（单个字段）.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param cls       要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql       查询的SQL
     * @param paramList 查询SQL的参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForValue(String connName, Class<T> cls, String sql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForValue(connName, cls, sql, paramList));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个基本数值（单个字段）.
     *
     * @param valueCls   要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param queryParam 查询参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForValue(Class<T> valueCls, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForValue(valueCls, queryParam));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个基本数值（单个字段）.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param valueCls   要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param queryParam 查询参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForValue(String connName, Class<T> valueCls, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForValue(connName, valueCls, queryParam));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个基本数值列表（多行单个字段）.
     *
     * @param valueCls 要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql      查询的SQL
     * @return PageRowSet对象
     */
    public <T> ResponseData<List<T>> queryForValueList(Class<T> valueCls, String sql) {
        try {
            return responseData(daoFactory.queryForValueList(valueCls, sql));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 查询单个基本数值列表（多行单个字段）.
     *
     * @param connName 连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param valueCls 要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql      查询的SQL
     * @return 单个对象
     */
    public <T> ResponseData<List<T>> queryForValueList(String connName, Class<T> valueCls, String sql) {
        try {
            return responseData(daoFactory.queryForValueList(connName, valueCls, sql));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 查询单个基本数值列表（多行单个字段）.
     *
     * @param valueCls   要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param queryParam 查询参数
     * @return PageRowSet数据列表
     */
    public <T> ResponseData<List<T>> queryForValueList(Class<T> valueCls, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForValueList(valueCls, queryParam));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 查询单个基本数值列表（多行单个字段）.
     *
     * @param connName
     * @param valueCls   要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param queryParam 查询参数
     * @return PageRowSet数据列表
     * @throws TransactionException 事务异常
     */
    public <T> ResponseData<List<T>> queryForValueList(String connName, Class<T> valueCls, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForValueList(connName, valueCls, queryParam));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 查询单个基本数值列表（多行单个字段）.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param valueCls  要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql       查询的SQL
     * @param paramList 查询SQL的参数
     * @return 单个对象
     */
    public <T> ResponseData<List<T>> queryForValueList(String connName, Class<T> valueCls, String sql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForValueList(connName, valueCls, sql, paramList));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 查询单个基本数值列表（多行单个字段）.
     *
     * @param valueCls  要映射的基础类型，如int.class,long.class,String.class,Date.class
     * @param sql       查询的SQL
     * @param paramList 查询SQL的参数
     * @return 单个对象
     */
    public <T> ResponseData<List<T>> queryForValueList(Class<T> valueCls, String sql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForValueList(valueCls, sql, paramList));
        } catch (TransactionException e) {
            return responseError(Collections.emptyList(), e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(Class<T> entityCls, String selectSql) {
        try {
            return responseData(daoFactory.queryForObject(entityCls, selectSql));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(String connName, Class<T> entityCls, String selectSql) {
        try {
            return responseData(daoFactory.queryForObject(connName, entityCls, selectSql));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param entityCls  要映射的对象类型
     * @param queryParam 查询参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(Class<T> entityCls, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForObject(entityCls, queryParam));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param entityCls  要映射的对象类型
     * @param tableName  指定表名
     * @param queryParam 查询参数
     * @return 单个对象
     * @throws TransactionException 事务异常
     */
    public <T> ResponseData<T> queryForObject(Class<T> entityCls, String tableName, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForObject(entityCls, tableName, queryParam));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  要映射的对象类型
     * @param queryParam 查询参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(String connName, Class<T> entityCls, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForObject(connName, entityCls, queryParam));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @param paramList 查询SQL的参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(Class<T> entityCls, String selectSql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForObject(entityCls, selectSql, paramList));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls 要映射的对象类型
     * @param selectSql 查询的SQL
     * @param paramList 查询SQL的参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(String connName, Class<T> entityCls, String selectSql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForObject(connName, entityCls, selectSql, paramList));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 查询单个对象（单行数据）.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param entityCls  要映射的对象类型
     * @param tableName
     * @param queryParam 查询参数
     * @return 单个对象
     */
    public <T> ResponseData<T> queryForObject(String connName, Class<T> entityCls, String tableName, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForObject(connName, entityCls, tableName, queryParam));
        } catch (TransactionException e) {
            return responseError(null, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param selectSql 查询的SQL
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String selectSql) {
        try {
            return responseData(daoFactory.queryForRowSet(selectSql));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName  连接名，当设置为null时候，根据sql语句或表名确定
     * @param selectSql 查询的SQL
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, String selectSql) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, selectSql));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String selectSql, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.queryForRowSet(selectSql, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param selectSql 查询的SQL
     * @param paramList 查询SQL的绑定参数
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String selectSql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForRowSet(selectSql, paramList));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, String selectSql, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, selectSql, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageRowSet数据列表
     * @throws TransactionException 事务异常
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, String selectSql, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, selectSql, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param selectSql 查询的SQL
     * @param paramList 查询SQL的绑定参数
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, String selectSql, Object[] paramList) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, selectSql, paramList));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageRowSet数据列表
     * @throws TransactionException 事务异常
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, String selectSql, Object[] paramList, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, selectSql, paramList, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String selectSql, Object[] paramList, int startIndex, int resultNum) {
        try {
            return responseData(daoFactory.queryForRowSet(selectSql, paramList, startIndex, resultNum));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageRowSet数据列表
     * @throws TransactionException 事务异常
     */
    public ResponseData<PageRowSet> queryForRowSet(String selectSql, Object[] paramList, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.queryForRowSet(selectSql, paramList, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param selectSql  查询的SQL
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String selectSql, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.queryForRowSet(selectSql, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param selectSql  查询的SQL
     * @param paramList  查询SQL的绑定参数
     * @param startIndex 开始位置，默认为0
     * @param resultNum  结果集大小，默认为0，获取全部数据
     * @param autoCount  是否统计全部数据（用于分页算法），默认为false。
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, String selectSql, Object[] paramList, int startIndex, int resultNum, boolean autoCount) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, selectSql, paramList, startIndex, resultNum, autoCount));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param connName   连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param queryParam 查询参数
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(String connName, QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForRowSet(connName, queryParam));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    /**
     * 返回一个PageRowSet数据列表。 相比较PageList列表，这不是一个强类型列表，但是更加灵活.
     *
     * @param queryParam 查询参数
     * @return PageRowSet数据列表
     */
    public ResponseData<PageRowSet> queryForRowSet(QueryParam queryParam) {
        try {
            return responseData(daoFactory.queryForRowSet(queryParam));
        } catch (TransactionException e) {
            return responseError(PageRowSet.EMPTY, e);
        }
    }

    // 其他方法

    /**
     * 执行一条SQL语句.
     *
     * @param sql 查询的SQL
     * @return 影响的行数
     */
    public ResponseData<Integer> execute(String sql) {
        try {
            int effectedNum = daoFactory.execute(sql);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 执行一条SQL语句.
     *
     * @param connName 连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param sql      查询的SQL
     * @return 影响的行数
     */
    public ResponseData<Integer> execute(String connName, String sql) {
        try {
            int effectedNum = daoFactory.execute(connName, sql);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 执行一条SQL语句.
     *
     * @param sql       查询的SQL
     * @param paramList 查询SQL的参数
     * @return 影响的行数
     */
    public ResponseData<Integer> execute(String sql, Object[] paramList) {
        try {
            int effectedNum = daoFactory.execute(sql, paramList);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }


    /**
     * 执行一条SQL语句.
     *
     * @param connName  连接名，如设置为null，则根据sql语句或表名动态路由确定
     * @param sql       查询的SQL
     * @param paramList 查询SQL的参数
     * @return 影响的行数
     */
    public ResponseData<Integer> execute(String connName, String sql, Object[] paramList) {
        try {
            int effectedNum = daoFactory.execute(connName, sql, paramList);
            if (effectedNum < 1) {
                return ResponseData.warn(effectedNum, DaoResponseCode.DATA_NOT_FOUND_WARN);
            } else {
                return responseData(effectedNum);
            }
        } catch (TransactionException e) {
            return responseError(-1, e);
        }
    }

    /**
     * 解析QueryParam信息。
     *
     * @param queryParam 查询参数类。
     * @return
     * @throws TransactionException
     */
    public QueryParamResult parseQueryParam(QueryParam queryParam) {
        return daoFactory.parseQueryParam(queryParam);
    }

    /**
     * 解析QueryParam信息。
     *
     * @param cls        要返回的对象。
     * @param queryParam 查询参数类。
     * @return
     * @throws TransactionException
     */
    public QueryParamResult parseQueryParam(Class cls, QueryParam queryParam) {
        return daoFactory.parseQueryParam(cls, queryParam);
    }

    /**
     * 解析QueryParam信息。
     *
     * @param cls        要返回的对象。
     * @param tableName  附加表名，用于特殊的分表场景。
     * @param queryParam 查询参数类。
     * @return
     * @throws TransactionException
     */
    public QueryParamResult parseQueryParam(Class cls, String tableName, QueryParam queryParam) {
        return daoFactory.parseQueryParam(cls, tableName, queryParam);
    }


    /**
     * 把data封装成ResponseData。
     *
     * @param data
     * @param <T>
     * @return
     */
    private <T> ResponseData<T> responseData(T data) {
        if (data == null) {
            return ResponseData.warnCode(DaoResponseCode.DATA_NOT_FOUND_WARN);
        } else {
            return ResponseData.success(data);
        }
    }

    /**
     * 封装错误ResponseData：提示语按环境口径（堆栈只在 dev/debug/test）；失败的原始异常另留给 {@link #getLatestErrors()}。
     *
     * @param <T>
     * @return
     */
    private <T> ResponseData<T> responseError(T data, TransactionException e) {
        // 记录错误日志
        logger.error(e.getMessage(), e);
        // 原始异常留给当前线程上事后要原因的调用方：按发生顺序累积，取走即清（软引用，没人取也不会一直占着内存）
        // 只有走到这里的报错响应才记：warn（如影响 0 行）不经此处
        SoftReference<List<Throwable>> reference = LATEST_ERRORS.get();
        List<Throwable> errors = reference == null ? null : reference.get();
        if (errors == null) {
            errors = new ArrayList<>();
            LATEST_ERRORS.set(new SoftReference<>(errors));
        }
        if (errors.size() >= LATEST_ERRORS_MAX) {
            errors.remove(0);
        }
        errors.add(e.getCause() != null ? e.getCause() : e);
        // 堆栈会暴露类名、包结构与 SQL：只在 dev/debug/test 环境随提示语返回，其他环境只返回固定文案
        if (DaoPropertiesManager.isDevProfile()) {
            return ResponseData.error(data, DaoResponseCode.TRANSACTION_ERROR.getCode(),
                    DaoResponseCode.TRANSACTION_ERROR.getLocalizedMessage() + ExceptionUtils.exceptionToString(e));
        }
        return ResponseData.error(data, DaoResponseCode.TRANSACTION_ERROR);
    }

    /**
     * 取走当前线程上自上次取走以来报错的 dao 调用的原始异常（带堆栈）：驱动或连接池抛给 dao 的那个
     * （{@link TransactionException} 的 cause；没有 cause 时是 dao 自己的异常，其 message 带连接池名、SQL 与参数）。
     * 非 dev/debug/test 环境的提示语恒为固定文案，后台程序需要失败原因时（如写进业务记录）取它。
     * <p>
     * 只有报错（{@code ResponseData#isError()}）的 dao 调用才记，warn（如影响 0 行）不记；每个报错的响应都对应
     * 刚记下的一条，所以失败后立即取、最后一条就是这次失败。连续多条 dao 调用也可以都执行完再统一取。
     * <p>
     * 注意三点：
     * <ul>
     *   <li>记在当前线程上：必须在执行 dao 调用的同一线程上取，另起的线程、线程池里提交的任务取不到；</li>
     *   <li>线程池的线程会被复用：此前在这个线程上没人取的失败会一并取到，取走后这个线程才干净——
     *       不要在取之前隔着别人的代码（回调、拦截器）也在这个线程上跑 dao；</li>
     *   <li>最多留 {@link #LATEST_ERRORS_MAX} 条，满了丢最早的；软引用被内存回收后取到空列表。</li>
     * </ul>
     * 堆栈与 dao 自己异常的 message 会暴露类名、SQL 与参数，只用于记日志或按类型、错误码判断；
     * 写进业务记录或对外响应的文本由调用方自己从异常里取（如 {@link SQLException} 的错误码与报错）。
     *
     * @return 原始异常列表，按发生顺序，可为空列表（不为 null）；是副本，改动不影响后续取
     */
    public static List<Throwable> getLatestErrors() {
        SoftReference<List<Throwable>> reference = LATEST_ERRORS.get();
        if (reference == null) {
            return new ArrayList<>();
        }
        LATEST_ERRORS.remove();
        List<Throwable> errors = reference.get();
        return errors == null ? new ArrayList<>() : new ArrayList<>(errors);
    }

}
