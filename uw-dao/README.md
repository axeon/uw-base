# uw-dao

> 比 Hibernate 更高效，比 MyBatis 更简单的 Java 数据访问层类库

## 目录

- [1. 项目概述](#1-项目概述)
    - [1.1 简介](#11-简介)
    - [1.2 核心特性](#12-核心特性)
    - [1.3 架构总览](#13-架构总览)
- [2. 技术栈](#2-技术栈)
- [3. 安装与配置](#3-安装与配置)
    - [3.1 Maven 依赖](#31-maven-依赖)
    - [3.2 完整配置参考](#32-完整配置参考)
    - [3.3 配置项详解](#33-配置项详解)
- [4. 核心概念](#4-核心概念)
    - [4.1 DaoManager vs DaoFactory](#41-daomanager-vs-daofactory)
    - [4.2 实体类定义（DataEntity）](#42-实体类定义dataentity)
    - [4.3 注解说明](#43-注解说明)
- [5. CRUD 操作](#5-crud-操作)
    - [5.1 新增（save）](#51-新增save)
    - [5.2 查询（load）](#52-查询load)
    - [5.3 更新（update）](#53-更新update)
    - [5.4 删除（delete）](#54-删除delete)
- [6. 查询参数（QueryParam）](#6-查询参数queryparam)
    - [6.1 PageQueryParam 分页查询](#61-pagequaryparam-分页查询)
    - [6.2 QueryParam 条件查询](#62-queryparam-条件查询)
    - [6.3 @QueryMeta 注解表达式](#63-querymeta-注解表达式)
    - [6.4 排序支持](#64-排序支持)
- [7. 原生 SQL 操作](#7-原生-sql-操作)
    - [7.1 PageRowSet 结果集](#71-dataset-结果集)
    - [7.2 execute 执行更新](#72-execute-执行更新)
    - [7.3 queryForValue / queryForValueList](#73-queryforvalue--queryforvaluelist)
- [8. 事务管理](#8-事务管理)
- [9. 批量更新（BatchUpdateManager）](#9-批量更新batchupdatemanager)
- [10. 分布式序列（SequenceFactory）](#10-分布式序列sequencefactory)
- [11. 多数据源与路由](#11-多数据源与路由)
- [12. 分表（Table Sharding）](#12-分表table-sharding)
- [13. SQL 执行监控](#13-sql-执行监控)
- [14. 数据库表结构](#14-数据库表结构)
- [15. 最佳实践](#15-最佳实践)
- [16. 常见问题](#16-常见问题)

---

## 1. 项目概述

### 1.1 简介

`uw-dao` 是 `uw-base` 基础平台的数据访问层（DAL）类库，基于原生 JDBC 封装，提供 JPA 风格的 ORM 操作和原生 SQL
映射能力。以注解驱动 + 反射缓存为核心，兼顾开发效率和运行性能。

- **GroupId**: `com.umtone`
- **ArtifactId**: `uw-dao`
- **Java 版本**: 21
- **Spring Boot**: 自动配置（`AutoConfiguration`），零侵入集成

### 1.2 核心特性

| 特性               | 说明                                                                         |
|------------------|----------------------------------------------------------------------------|
| **注解驱动 ORM**     | `@TableMeta` / `@ColumnMeta` 定义实体映射，反射元数据全局缓存，无需 XML                       |
| **差量更新**         | 实体字段级变更追踪（`DataUpdateInfo`），UPDATE 时只更新已修改的字段                              |
| **多数据源路由**       | 按表名前缀路由到不同连接池，支持读写分离，轮询负载均衡                                                |
| **HikariCP 连接池** | 每个数据源独立 HikariCP 池，可配置最小/最大连接、超时、最大存活时间                                    |
| **多方言支持**        | 内置 MySQL / Oracle / SQL Server / PostgreSQL 分页方言，自动识别驱动类型                          |
| **自动分表**         | 按日期（天/月/年）或 ID 范围自动创建分片表，后台定时预创建                                           |
| **分布式序列**        | DB 乐观锁序列（`DaoSequenceFactory`）+ Redis `INCR` 高速序列（`FusionSequenceFactory`） |
| **事务管理**         | 轻量 `TransactionManager`，支持标准隔离级别                                           |
| **批量更新**         | `BatchUpdateManager` 复用 `PreparedStatement`，自动按批次提交                        |
| **SQL 执行监控**     | 慢 SQL 统计写入按天分片的 `dao_sql_stats_YYYYMMDD` 表，自动清理过期数据                        |
| **双入口设计**        | `DaoManager`（推荐，`ResponseData` 包装）+ `DaoFactory`（传统，抛异常风格）            |
| **国际化**          | 错误码消息支持 12 种语言（zh-CN/zh-TW/en/ja/ko/de/fr/es/it/pt/ar/ru）                  |

### 1.3 架构总览

```
调用层
  DaoManager (ResponseData 包装)   DaoFactory (抛出 TransactionException)
        └───────────────┬───────────────┘
                  DaoFactoryImpl
                  ┌──────┴──────┐
         EntityCommandImpl   SQLCommandImpl   BatchUpdateManagerImpl
                  └──────┬──────┘
             TransactionManagerImpl
                        │
              ConnectionManager (HikariCP)
                        │
              DaoPropertiesManager (路由表/分表配置)

后台服务 (DaoService, 单守护线程)
  ├── TableShardingTask    -- 每 3600s 预建分片表
  ├── StatsLogWriteTask    -- 每 30s 将慢 SQL 写入统计表
  └── StatsCleanDataTask   -- 每 86400s 清理过期统计表
```

---

## 2. 技术栈

| 技术/库                        | 版本  | 用途                                       |
|-----------------------------|-----|------------------------------------------|
| Java                        | 21  | 编程语言                                     |
| Spring Boot                 | 3.x | 自动配置、生命周期管理                              |
| HikariCP                    | —   | JDBC 连接池                                 |
| MySQL Connector/J           | —   | MySQL JDBC 驱动                            |
| Spring Data Redis / Lettuce | —   | FusionSequenceFactory Redis 支持（可选）       |
| Apache Commons Lang3        | —   | 字符串工具                                    |
| Apache Commons Pool2        | —   | Lettuce 连接池                              |
| Jackson                     | —   | 实体/结果 JSON 序列化                           |
| Swagger / OpenAPI 3         | —   | `@Schema` 注解支持                           |
| `uw-common`                 | —   | `ResponseData`、`JsonUtils`、`SystemClock` |
| JMH                         | —   | 微基准测试（test scope）                        |

---

## 3. 安装与配置

### 3.1 Maven 依赖

```xml
<dependency>
    <groupId>pub.xili</groupId>
    <artifactId>uw-dao</artifactId>
    <version>${uw-dao.version}</version>
</dependency>
```

### 3.2 完整配置参考

```yaml
uw:
  dao:
    # 连接池配置
    conn-pool:
      # root 为默认连接池，所有 list 中未指定的参数继承 root
      root:
        driver: com.mysql.cj.jdbc.Driver
        url: jdbc:mysql://localhost:3306/mydb?useSSL=false&serverTimezone=Asia/Shanghai
        username: root
        password: secret
        test-sql: select 1
        min-conn: 1
        max-conn: 10
        conn-idle-timeout: 300      # 连接最大空闲时间（秒），默认 300
        conn-busy-timeout: 1800     # 连接最大占用时间（秒），默认 1800
        conn-max-age: 3600          # 连接最大存活时间（秒），默认 3600
      list:
        # 额外命名连接池，未填项继承 root 配置
        order-write:
          url: jdbc:mysql://order-db:3306/order?useSSL=false&serverTimezone=Asia/Shanghai
          max-conn: 20
        order-read:
          url: jdbc:mysql://order-db-replica:3306/order?useSSL=false&serverTimezone=Asia/Shanghai
          max-conn: 30

    # 数据源路由配置
    conn-route:
      # root 为默认路由（未匹配表前缀时使用）
      root:
        write-pools:
          - root                    # 写库连接池名（支持多个，轮询）
        read-pools:
          - root                    # 读库连接池名（支持多个，轮询）
      list:
        # key 为表名前缀
        order_:
          write-pools:
            - order-write
          read-pools:
            - order-read

    # 自动分表配置
    table-shard:
      # key 为基表名（不含后缀）
      task_runner_log:
        shard-type: date            # date | id
        shard-rule: day             # date: day/month/year；id: 每批次数量（整数）
        auto-gen: true              # 是否自动建表，默认 true
      order_item:
        shard-type: id
        shard-rule: 1000000         # 每 100 万 ID 一张表

    # SQL 执行统计配置
    sql-stats:
      enable: true
      sql-cost-min: 100             # 仅记录执行时间 >= 此值（毫秒）的 SQL，默认 100
      data-keep-days: 100           # 统计数据保留天数，默认 100

    # Redis 配置（可选，启用后激活 FusionSequenceFactory）
    redis:
      host: localhost
      port: 6379
      password: ""
      database: 0
      timeout: 3000
      lettuce:
        pool:
          min-idle: 1
          max-idle: 8
          max-active: 8
```

### 3.3 配置项详解

#### ConnPoolConfig（连接池）

| 属性                  | 默认值        | 说明          |
|---------------------|------------|-------------|
| `driver`            | —          | JDBC 驱动类名   |
| `url`               | —          | JDBC 连接 URL |
| `username`          | —          | 数据库用户名      |
| `password`          | —          | 数据库密码       |
| `test-sql`          | `select 1` | 连接健康检测 SQL  |
| `min-conn`          | `1`        | 最小连接数       |
| `max-conn`          | `1`        | 最大连接数       |
| `conn-idle-timeout` | `300`      | 空闲连接超时（秒）   |
| `conn-busy-timeout` | `1800`     | 繁忙连接超时（秒）   |
| `conn-max-age`      | `3600`     | 连接最大存活时间（秒） |

#### ConnRouteConfig（路由）

| 属性            | 说明            |
|---------------|---------------|
| `write-pools` | 写操作连接池名列表（轮询） |
| `read-pools`  | 读操作连接池名列表（轮询） |

路由匹配规则：`conn-route.list` 中的 key 作为**表名前缀**（如 `order_` 匹配 `order_2024`、`order_item` 等），未命中任何前缀时使用
`root` 路由。

#### TableShardConfig（分表）

| 属性           | 可选值                           | 说明              |
|--------------|-------------------------------|-----------------|
| `shard-type` | `date` / `id`                 | 分片类型            |
| `shard-rule` | `day` / `month` / `year` / 整数 | 日期粒度或每片 ID 数量   |
| `auto-gen`   | `true` / `false`              | 是否自动建表（默认 true） |

#### SqlStatsConfig（SQL 统计）

| 属性               | 默认值     | 说明           |
|------------------|---------|--------------|
| `enable`         | `false` | 是否启用 SQL 统计  |
| `sql-cost-min`   | `100`   | 慢 SQL 阈值（毫秒） |
| `data-keep-days` | `100`   | 统计数据保留天数     |

---

## 4. 核心概念

### 4.1 DaoManager vs DaoFactory

> **推荐使用 `DaoManager`**。`DaoFactory` 为传统入口，仅供历史代码兼容与需要细粒度异常控制的场景，
> 新代码统一用 `DaoManager`。

| 对比项     | `DaoManager`（推荐）                              | `DaoFactory`（传统，不推荐）      |
|---------|-------------------------------------------------|----------------------------|
| 获取实例    | `DaoManager.getInstance()`                      | `DaoFactory.getInstance()` |
| 返回类型    | `ResponseData<T>`                               | 直接返回值                      |
| 异常处理    | 异常封装在 `ResponseData` 中                          | 抛出 `TransactionException`  |
| 查询无数据/更新0行 | 返回 `ResponseData.warnCode(DATA_NOT_FOUND_WARN)`，`getData()` 为 null | load 返回 `null`；更新返回 `0` |
| 异常提示    | 非 dev/debug/test 环境只返回固定错误文案，不泄漏 SQL/参数；dev/debug/test 环境提示语带完整堆栈 | 抛异常含完整 SQL+参数              |
| 事务/批量    | 直接 `beginTransaction()` / `beginBatchUpdate()`（委派 DaoFactory） | 直接 `beginTransaction()`    |
| 适用场景    | 新项目、Spring MVC 服务层、Helper 静态工具类                 | 历史代码、细粒度异常控制               |

> **注意**：每次调用 `getInstance()` 都会创建一个新的实例（非单例），每个实例持有独立的事务状态和批量更新状态，请勿将实例存储为
> Spring Bean 的成员变量用于共享。

```java
// DaoManager（推荐）
DaoManager dao = DaoManager.getInstance();
ResponseData<User> resp = dao.load(User.class, userId);
if (resp.isSuccess() && resp.getData() != null) {
    User user = resp.getData();
}

// DaoFactory（传统，不推荐新代码使用）
DaoFactory dao = DaoFactory.getInstance();
try {
    User user = dao.load(User.class, userId);
} catch (TransactionException e) {
    // 处理异常
}
```

### 4.2 实体类定义（DataEntity）

所有用于 save / update / delete 操作的实体类必须：

1. 使用 `@TableMeta` 注解指定表名
2. 字段使用 `@ColumnMeta` 注解描述列元数据
3. 实现 `DataEntity` 接口的 5 个方法
4. 在 setter 中通过 `DataUpdateInfo.addUpdateInfo(...)` 记录字段变更（启用差量更新）
5. 声明 `transient boolean _IS_LOADED` 标志位（框架 load 后自动置 true，触发差量更新模式）

```java
@TableMeta(tableName = "sys_user", tableType = "table")
public class User implements DataEntity {

    // 加载标志，框架通过反射设置，勿手动修改
    private transient boolean _IS_LOADED;

    // 变更追踪对象，transient 防止序列化
    private transient DataUpdateInfo _UPDATED_INFO;

    @ColumnMeta(columnName = "id", primaryKey = true, autoIncrement = false)
    private long id;

    @ColumnMeta(columnName = "username", dataSize = 50, nullable = false)
    private String username;

    @ColumnMeta(columnName = "email", dataSize = 100)
    private String email;

    @ColumnMeta(columnName = "create_date")
    private Date createDate;

    @ColumnMeta(columnName = "state")
    private int state;

    // ---------- DataEntity 接口实现 ----------

    @Override
    public String ENTITY_TABLE() { return "sys_user"; }

    @Override
    public String ENTITY_NAME() { return "用户"; }

    @Override
    public Serializable ENTITY_ID() { return id; }

    @Override
    public DataUpdateInfo GET_UPDATED_INFO() { return _UPDATED_INFO; }

    @Override
    public void CLEAR_UPDATED_INFO() { _UPDATED_INFO = null; }

    // ---------- Getter / Setter（Setter 中记录变更） ----------

    public long getId() { return id; }

    public User setId(long id) {
        // 初始赋值不追踪（_IS_LOADED=false 时）
        this._UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "id", this.id, id, _IS_LOADED);
        this.id = id;
        return this;
    }

    public String getUsername() { return username; }

    public User setUsername(String username) {
        this._UPDATED_INFO = DataUpdateInfo.addUpdateInfo(_UPDATED_INFO, "username", this.username, username, _IS_LOADED);
        this.username = username;
        return this;
    }

    // ... 其他 getter/setter 同理
}
```

> **差量更新原理**：调用 `load()` 后，框架将 `_IS_LOADED` 置为 `true`。此后每次调用 setter，变更记录到 `DataUpdateInfo`。执行
`update()` 时，框架仅对有变更的字段生成 `SET col=?`，大幅减少无效更新。

### 4.3 注解说明

#### @TableMeta（类级别）

```java
@TableMeta(
    tableName = "sys_user",   // 数据库表名（必填）
    tableType = "table",      // "table"（默认）或 "view"
    sql = ""                  // 自定义 SELECT 前缀，覆盖默认的 "select * from tableName"
)
```

#### @ColumnMeta（字段级别）

```java
@ColumnMeta(
    columnName    = "id",     // 数据库列名（默认等于字段名）
    dataType      = "long",   // Java 类型提示（可选，用于文档）
    dataSize      = 0,        // 最大长度（0 表示不限）
    primaryKey    = false,    // 是否主键
    nullable      = true,     // 是否可为 null
    autoIncrement = false     // 是否自增主键（自增主键 save 后自动回填）
)
```

#### @QueryMeta（QueryParam 子类字段/方法级别）

```java
@QueryMeta(expr = "username like ?")
private String username;
```

详见 [第 6 节](#6-查询参数queryparam)。

---

## 5. CRUD 操作

### 5.1 新增（save）

```java
DaoManager dao = DaoManager.getInstance();

// 保存单个实体（使用实体 @TableMeta 中的表名）
User user = new User();
user.setId(SequenceFactory.getSequenceId(User.class));
user.setUsername("alice");
user.setCreateDate(new Date());
ResponseData<User> resp = dao.save(user);

// 保存到指定表（分表场景）
String tableName = ShardingTableUtils.getTableNameByDate("sys_user", new Date());
ResponseData<User> resp2 = dao.save(user, tableName);

// 批量保存（单次 INSERT INTO ... VALUES (...),(...),...）
List<User> users = buildUserList();
ResponseData<List<User>> batchResp = dao.save(users);
```

### 5.2 查询（load）

```java
// 按主键加载（加载成功后 _IS_LOADED 自动置 true，后续 update 启用差量更新）
ResponseData<User> resp = dao.load(User.class, userId);

// 加载指定分表中的数据
ResponseData<User> resp2 = dao.load(User.class, "sys_user_20240101", userId);
```

> **读库路由**：`load()` 本质为读操作，路由到读库（`read-pools`）；未配置读库时自动回退写库。
> 配置读写分离时注意从库复制延迟，"写后立即读自身"场景可能读到旧数据，必要时手动指定写库 connName。

**分页列表查询**：

```java
// 使用 PageQueryParam
UserQueryParam param = new UserQueryParam();
param.setUsername("alice");   // 对应 @QueryMeta(expr="username like ?") 字段
param.PAGE(1).RESULT_NUM(20);

ResponseData<PageList<User>> resp = dao.list(User.class, param);
PageList<User> list = resp.getData();
// list.size()      -- 当前页记录数
// list.sizeAll()   -- 总记录数（REQUEST_TYPE=2 时有值）
// list.pageCount() -- 总页数
// list.results()   -- 记录列表

// 使用原生 SQL 列表查询
ResponseData<PageList<User>> resp2 = dao.list(
    User.class,
    "select * from sys_user where state = ?",
    new Object[]{1},
    0, 20, true   // startIndex, resultNum, autoCount
);
```

### 5.3 更新（update）

```java
// 先 load 再 update，自动差量更新
ResponseData<User> loadResp = dao.load(User.class, userId);
User user = loadResp.getData();
user.setUsername("bob");      // 仅修改 username 字段
user.setEmail("bob@a.com");   // 仅修改 email 字段
// 生成 SQL：UPDATE sys_user SET username=?, email=? WHERE id=?
ResponseData<Integer> resp = dao.update(user);

// 按条件批量更新（QueryParam 生成 WHERE 子句）
User updateEntity = new User();
updateEntity.setState(0);
UserQueryParam param = new UserQueryParam();
param.setState(1);   // @QueryMeta(expr="state=?")
ResponseData<Integer> resp2 = dao.update(updateEntity, param);
```

### 5.4 删除（delete）

```java
// 按主键删除（实体需已设置 ID）
ResponseData<Integer> resp = dao.delete(user);

// 按条件删除
UserQueryParam param = new UserQueryParam();
param.setState(-1);
ResponseData<Integer> resp2 = dao.delete(User.class, param);

// 删除指定分表中的数据
ResponseData<Integer> resp3 = dao.delete(user, "sys_user_20240101");
```

---

## 6. 查询参数（QueryParam）

### 6.1 PageQueryParam 分页查询

`PageQueryParam` 继承 `QueryParam`，添加分页控制：

| 属性             | HTTP 参数别名 | 说明                              | 默认值  |
|----------------|-----------|---------------------------------|------|
| `PAGE`         | `$pg`     | 当前页码（从 1 开始）                    | `1`  |
| `RESULT_NUM`   | `$rn`     | 每页记录数（最大 10000）                 | `10` |
| `START_INDEX`  | `$si`     | 起始偏移（优先级高于 PAGE）                | `0`  |
| `REQUEST_TYPE` | `$rt`     | `0`=仅计数, `1`=仅数据（默认）, `2`=数据+计数 | `1`  |

```java
PageQueryParam param = new PageQueryParam();
param.PAGE(2).RESULT_NUM(20).REQUEST_TYPE(PageQueryParam.REQUEST_ALL);

// 等价 HTTP 参数绑定（Spring MVC / Jackson）：
// ?$pg=2&$rn=20&$rt=2
```

### 6.2 QueryParam 条件查询

自定义查询参数类继承 `PageQueryParam`（或 `QueryParam`），字段加 `@QueryMeta` 注解：

```java
public class UserQueryParam extends PageQueryParam {

    @Schema(description = "用户名（模糊匹配）")
    @QueryMeta(expr = "username like ?")
    private String username;

    @Schema(description = "用户状态")
    @QueryMeta(expr = "state=?")
    private Integer state;

    @Schema(description = "注册开始时间")
    @QueryMeta(expr = "create_date>=?")
    private Date createDateBegin;

    @Schema(description = "注册结束时间")
    @QueryMeta(expr = "create_date<=?")
    private Date createDateEnd;

    // getter/setter ...
}
```

使用：

```java
UserQueryParam param = new UserQueryParam();
param.setUsername("ali");    // 生成 and username like ?，参数 = "ali"
param.setState(1);           // 生成 and state=?，参数 = 1
// 未设置的字段（null）自动跳过

// 附加原始条件（不带参数）
param.ADD_EXT_COND_SQL("create_date is not null");

// 附加参数化条件
param.ADD_EXT_COND("create_date>=?", startDate);
param.ADD_EXT_COND_PARAM("state", 1);  // 等价 state=?

ResponseData<PageList<User>> resp = dao.list(User.class, param);
```

### 6.3 @QueryMeta 注解表达式

| 表达式示例                        | 说明                    | 字段类型                |
|------------------------------|-----------------------|---------------------|
| `"col=?"`                    | 等值匹配                  | 任意                  |
| `"col like ?"`               | 模糊匹配                  | String              |
| `"col>=?"`                   | 范围比较                  | 数值/日期               |
| `"col in (?)"`               | IN 查询                 | 数组 / List           |
| `"col between ? and ?"`      | 区间查询                  | 长度为 2 的数组           |
| `"(c1 like ? or c2 like ?)"` | 多列 OR 匹配              | String（值同时绑定到两个占位符） |
| `"state>=0"`                 | 无占位符（仅判断字段非 null 时激活） | 任意                  |

> `like` 表达式有最小长度保护：`LIKE_QUERY_PARAM_MIN_LEN`（默认 3 字符）。值长度不超过它时，`like` 自动降级为 `=`
> 并去掉值里的 `%`（如 `%a%` 变成 `= 'a'`），让短关键词走索引；通配符由调用方给，框架不加。可通过
> `param.LIKE_QUERY_PARAM_MIN_LEN(1)` 调整，`LIKE_QUERY_ENABLE(false)` 则让该参数对象里的 `like` 一律降级为 `=`。

### 6.4 排序支持

子类通过覆盖 `ALLOWED_SORT_PROPERTY()` 定义允许排序的列（防 SQL 注入）：

```java
public class UserQueryParam extends PageQueryParam {

    @Override
    public Map<String, String> ALLOWED_SORT_PROPERTY() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("createDate", "create_date");   // Java属性名 -> 列名
        map.put("id", "id");
        return map;
    }
}

// 使用
param.ADD_SORT("createDate", QueryParam.SORT_DESC)
     .ADD_SORT("id", QueryParam.SORT_ASC);
// 生成：order by create_date desc, id asc

// HTTP 参数绑定：?$sn=createDate,id&$st=2,1
```

---

## 7. 原生 SQL 操作

### 7.1 PageRowSet 结果集

`PageRowSet` 是游标式结果集，所有行以 `List<Object[]>` 形式存储在内存中：

```java
DaoManager dao = DaoManager.getInstance();

ResponseData<PageRowSet> resp = dao.queryForRowSet(
    "select id, username, state from sys_user where state=?",
    new Object[]{1},
    0, 100, true   // startIndex, resultNum, autoCount
);
PageRowSet ds = resp.getData();

// 遍历
while (ds.next()) {
    long id       = ds.getLong("id");
    String name   = ds.getString("username");
    int state     = ds.getInt("state");
}

// 转换为强类型列表
PageList<UserVO> list = ds.map(row -> {
    UserVO vo = new UserVO();
    vo.setId(row.getLong("id"));
    vo.setUsername(row.getString("username"));
    return vo;
});

// 元数据
String[] cols = ds.getColumnNames();
```

**PageRowSet 支持的类型转换方法**：`getBoolean`, `getInt`, `getLong`, `getDouble`, `getFloat`, `getString`, `getBigInteger`,
`getDecimal`, `getBytes`, `getDate`，均支持按列名或按列索引（0-based）访问。

### 7.2 executeCommand 执行更新

```java
int rows = dao.execute(
    "update sys_user set state=? where id=?",
    new Object[]{0, userId}
);
```

### 7.3 queryForValue / queryForValueList

```java
// 查询单个值
Long count = dao.queryForValue(Long.class,
    "select count(*) from sys_user where state=?",
    new Object[]{1}
);

// 查询单列列表
List<Long> ids = dao.queryForValueList(Long.class,
    "select id from sys_user where state=?",
    new Object[]{1}
);
```

---

## 8. 事务管理

`uw-dao` 提供轻量级 `TransactionManager`，与 Spring 事务体系**独立**：

```java
DaoManager dao = DaoManager.getInstance();
TransactionManager tx = dao.beginTransaction();
try {
    dao.save(order);
    dao.save(orderItem);
    tx.commit();
} catch (Exception e) {
    tx.rollback();
    throw e;
}
```

设置隔离级别（仅显式调用后才应用到连接，未设置则保持驱动默认）：

```java
TransactionManager tx = dao.beginTransaction();
tx.setTransactionIsolation(TransactionManager.TRANSACTION_READ_COMMITTED);
```

**支持的隔离级别常量**：

| 常量                             | 说明    |
|--------------------------------|-------|
| `TRANSACTION_NONE`             | 不支持事务 |
| `TRANSACTION_READ_UNCOMMITTED` | 读未提交  |
| `TRANSACTION_READ_COMMITTED`   | 读已提交  |
| `TRANSACTION_REPEATABLE_READ`  | 可重复读  |
| `TRANSACTION_SERIALIZABLE`     | 串行化   |

> 事务与批量更新 API（`beginTransaction` / `beginBatchUpdate`）已由 `DaoManager` 直接委派，
> 可用 `dao.beginTransaction()` / `dao.beginBatchUpdate()` 调用，无需经 `getDaoFactory()` 中转。

---

## 9. 批量更新（BatchUpdateManager）

`BatchUpdateManager` 在内部复用 `PreparedStatement`，达到 `batchSize` 时自动触发 `executeBatch()`：

> **重要**：批量更新**必须在事务中运行**。`beginBatchUpdate()` 后需先 `beginTransaction()`，否则
> `PreparedStatement` 处于 autoCommit 状态，`addBatch()` 的数据会被立即自动提交，`executeBatch()` 与
> `submit()` 无法统一控制事务边界，框架会抛出 `TransactionException`。

```java
DaoManager dao = DaoManager.getInstance();
TransactionManager tx = dao.beginTransaction();    // 必须先开启事务
BatchUpdateManager batch = dao.beginBatchUpdate();
batch.setBatchSize(500);   // 每 500 条提交一次，默认 100

try {
    for (LogRecord record : records) {
        // 与普通 DAO 操作混用，框架自动判断是否在批量模式
        dao.save(record);
    }
    // 提交剩余未满批次的数据
    Map<String, List<Integer>> result = batch.submit();
    // result: SQL -> 各批次受影响行数列表
    tx.commit();
} catch (Exception e) {
    tx.rollback();
    throw e;
}
```

---

## 10. 分布式序列（SequenceFactory）

`SequenceFactory` 统一入口，根据是否配置 Redis 自动选择实现：

```java
// 获取下一个序列 ID（为实体类生成，seqName = 类简单名 User）
long id = SequenceFactory.getSequenceId(User.class);

// 使用自定义序列名
long orderId = SequenceFactory.getSequenceId("order_seq");

// 查看当前 ID（不消耗序列）
long current = SequenceFactory.getCurrentId("order_seq");

// 重置序列
SequenceFactory.resetSequenceId("order_seq", 1000000L);
```

### 两种实现对比

| 特性   | `DaoSequenceFactory`（DB）   | `FusionSequenceFactory`（Redis+DB） |
|------|----------------------------|-----------------------------------|
| 依赖   | 仅数据库                       | 数据库 + Redis                       |
| 吞吐量  | 约 `incrementNum × 100` TPS | 约 `DB吞吐 × 10000` TPS              |
| 持久化  | 全量持久化到 `sys_seq` 表         | DB 段申请 + Redis 段缓存（Lua 原子取号/续段） |
| 适用场景 | 中低并发                       | 高并发 ID 生成                         |

> **实现自动选择与降级**：框架在配置了 `uw.dao.redis` **且** Redis 句柄就绪时使用 `FusionSequenceFactory`，
> 否则使用 `DaoSequenceFactory`。即使配置了 Redis，若 Redis 初始化失败/不可用，会自动降级到 DB 实现，
> 保证全局发号不因 Redis 故障而中断。运行期 Redis 瞬时抖动由 Fusion 内部指数退避重试（最多50次）兜底。

> **`getCurrentId` 语义说明**：该方法返回"最近一次已发出的号"，**并非数据库真值**，且两种实现语义有别：
> - `DaoSequenceFactory`：返回本地号段缓存的游标值（非 DB `sys_seq.seq_id` 真值，集群各实例不同）。
> - `FusionSequenceFactory`：返回 Redis 段缓存的游标值（最近一次 `getSequenceId` 发出的号）。
>
> 未初始化时返回 `0`。该方法仅用于观测，**不要用于业务判断或作为下一个待发号**。如需 DB 真值请直接查询
> `sys_seq` 表。

### 依赖的数据库表

```sql
-- 序列表（需手动创建，参见 database/init.sql）
CREATE TABLE sys_seq (
    seq_name      VARCHAR(200) NOT NULL PRIMARY KEY COMMENT '序列名称',
    seq_id        BIGINT       DEFAULT 0            COMMENT '当前序列值',
    seq_desc      VARCHAR(200)                       COMMENT '序列描述',
    increment_num INT          DEFAULT 1            COMMENT '每次预取步长',
    create_date   DATETIME(3)                        COMMENT '创建时间',
    last_update   DATETIME(3)                        COMMENT '修改时间'
);
```

### FusionSequenceFactory 随机池（可选）

适用于用户 ID 等需要随机分布的场景：

```java
// 从 Redis SET 池中随机取一个 ID
long userId = FusionSequenceFactory.getRandomSequenceIdFromPool("user_id_pool");

// 归还未使用的 ID
FusionSequenceFactory.restoreSequenceIdToPool("user_id_pool", userId);
```

---

## 11. 多数据源与路由

框架根据 SQL 中的**表名前缀**自动路由到对应连接池：

```
SQL: SELECT * FROM order_2024 WHERE ...
→ 表名: order_2024  →  前缀匹配: order_  →  连接池: order-read（轮询）
```

**读写分离规则**：

- `SELECT` → 读池（`read-pools`）
- `INSERT` / `UPDATE` / `DELETE` / `REPLACE` / `MERGE` / `CREATE` → 写池（`write-pools`）

**手动指定连接名**（绕过自动路由）：

```java
// 所有 DaoFactory/DaoManager 方法均有 connName 前缀重载
dao.load("order-write", Order.class, orderId);
dao.execute("order-write", "update order_2024 set ...", params);
```

---

## 12. 分表（Table Sharding）

### 按日期分表

```yaml
uw:
  dao:
    table-shard:
      log_access:
        shard-type: date
        shard-rule: day    # 生成 log_access_20240101, log_access_20240102 ...
```

```java
// 获取当天分表名
String table = ShardingTableUtils.getTableNameByDate("log_access", new Date());
// 结果: "log_access_20240101"

// 按日期查询
dao.list(AccessLog.class, table, param);
```

### 按 ID 分表

```yaml
uw:
  dao:
    table-shard:
      user_profile:
        shard-type: id
        shard-rule: 1000000   # 每 100 万一张表
```

```java
long id = SequenceFactory.getSequenceId(UserProfile.class);
String table = ShardingTableUtils.getTableNameById("user_profile", id);
// id=1500000 → "user_profile_1"

dao.save(profile, table);
```

### 自动建表

框架后台 `TableShardingTask` 每小时运行一次，自动：

1. 检查当前分片表和下一分片表是否存在
2. 若不存在，执行 `SHOW CREATE TABLE 基表` 并创建同结构的分片表

**前提**：基表必须存在（框架不会创建基表本身）。

> **注意**：`TableShardingTask` 只负责"预创建当前/下一分片表"，**不维护全量分表清单**。
> 业务侧若需要遍历所有历史分表（典型如过期数据清理、跨表统计），无法从框架直接拿到列表，
> 需自行查询 `information_schema.tables`（按 `LIKE '基表_%'` 过滤）或自行维护一份分表注册表。

### 定时清理 / 批量任务与分表

**这是分表使用中最容易踩的坑**：分表后，数据按日期/ID 散落在多张物理表里，
**任何"全量清理""过期删除""跨周期统计"类后台任务都必须显式遍历分表**，
否则只操作基表（`delete from 基表 ...`）会静默漏掉所有分片数据。

判定逻辑与遍历方式：

| 分片类型 | 如何遍历所有分表 |
|--------|------------|
| `date`（day/month/year） | 按分片粒度从最早分片日期推算到当前，逐表用 `ShardingTableUtils.getTableNameByDate(baseTable, date)` 生成表名 |
| `id` | 表名为 `基表_{id/batchSize}`，序号上界未知，需查 `information_schema.tables WHERE table_name LIKE '基表_%'` 拿到全部分表名后再逐表处理 |

通用写法（查 `information_schema` 枚举分表）：

```java
// 枚举某基表的所有分片表名（含基表本身）
ResponseData<PageRowSet> rs = dao.queryForRowSet(
    "select table_name from information_schema.tables " +
    "where table_schema = database() and table_name like ?",
    new Object[]{"tiny_url%"});
List<String> allTables = new ArrayList<>();
PageRowSet ds = rs.getData();
while (ds.next()) {
    allTables.add(ds.getString(1));
}
// 对每张表执行清理
for (String table : allTables) {
    dao.execute("delete from " + table + " where expire_date<? limit 1000",
        new Object[]{expireDate});
}
```

> **设计建议**：业务侧的清理任务在运行时应先判断该表是否配置了分表
> （`DaoPropertiesManager.getTableShardingConfig(tableName) != null`），未分表走基表高效批量删除，
> 已分表则遍历分表。避免写成只认基表的死代码——一旦后续运维启用分表，清理任务会静默失效。

---


## 13. SQL 执行监控

启用后，框架记录每条 SQL 的连接名、执行时间、影响行数、异常信息等，每 30 秒批量写入按天分片的统计表：

```yaml
uw:
  dao:
    sql-stats:
      enable: true
      sql-cost-min: 100      # 只记录 >= 100ms 的 SQL
      data-keep-days: 30     # 保留 30 天
```

统计数据写入表 `dao_sql_stats_YYYYMMDD`（自动按天分表），自动清理超出 `data-keep-days` 的旧表。

**在代码中启用 SQL 追踪**（调试用）：

```java
DaoManager dao = DaoManager.getInstance();
dao.enableSqlExecuteStats();

// ... 执行 DAO 操作 ...

List<SqlExecuteStats> statsList = dao.getSqlExecuteStatsList();
for (SqlExecuteStats stats : statsList) {
    System.out.println(stats.genFullSqlInfo());   // 完整 SQL（参数已替换）
    System.out.println("耗时: " + stats.getAllMillis() + "ms");
}
dao.disableSqlExecuteStats();
```

`SqlExecuteStats` 关键字段：

| 字段           | 说明              |
|--------------|-----------------|
| `connName`   | 使用的连接池名         |
| `sql`        | 带 `?` 占位符的 SQL  |
| `paramList`  | 参数值数组           |
| `connMillis` | 获取连接耗时（ms）      |
| `dbMillis`   | SQL 执行耗时（ms）    |
| `allMillis`  | 总耗时（ms）         |
| `rowNum`     | 影响/返回行数         |
| `exception`  | 异常信息（无异常为 null） |
| `actionDate` | 执行时间            |

---

## 14. 数据库表结构

### 序列表 sys_seq

```sql
CREATE TABLE `sys_seq` (
  `seq_name`      VARCHAR(200) NOT NULL COMMENT '序列名称',
  `seq_id`        BIGINT       DEFAULT NULL COMMENT '当前序列值',
  `seq_desc`      VARCHAR(200) DEFAULT NULL COMMENT '序列描述',
  `increment_num` INT          DEFAULT NULL COMMENT '每次预取步长',
  `create_date`   DATETIME(3)  DEFAULT NULL COMMENT '创建时间',
  `last_update`   DATETIME(3)  DEFAULT NULL COMMENT '修改时间',
  PRIMARY KEY (`seq_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式序列表';
```

### SQL 统计表 dao_sql_stats_YYYYMMDD

框架自动创建，表结构（按天分片）：

```sql
CREATE TABLE `dao_sql_stats_20240101` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT,
  `conn_name`    VARCHAR(100) NOT NULL COMMENT '连接池名',
  `sql_info`     TEXT         NOT NULL COMMENT 'SQL语句',
  `param_info`   TEXT                  COMMENT '参数信息',
  `exception`    TEXT                  COMMENT '异常信息',
  `row_num`      INT          NOT NULL DEFAULT 0 COMMENT '影响行数',
  `conn_millis`  BIGINT       NOT NULL DEFAULT 0 COMMENT '获取连接耗时(ms)',
  `db_millis`    BIGINT       NOT NULL DEFAULT 0 COMMENT '执行耗时(ms)',
  `all_millis`   BIGINT       NOT NULL DEFAULT 0 COMMENT '总耗时(ms)',
  `action_date`  DATETIME     NOT NULL COMMENT '执行时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

完整初始化脚本见 `database/init.sql`。

---

## 15. 最佳实践

### 实体类规范

1. 主键使用 `long` 类型，配合 `SequenceFactory.getSequenceId()` 生成全局唯一 ID
2. `_IS_LOADED` 和 `_UPDATED_INFO` 声明为 `transient`，避免被序列化
3. setter 方法中始终调用 `DataUpdateInfo.addUpdateInfo(..., _IS_LOADED)` 以启用差量更新
4. 实体类仅包含与数据库字段对应的属性，不放业务逻辑

### 查询规范

1. 列表查询始终传入 `startIndex` 和 `resultNum`，避免全表扫描导致 OOM
2. `REQUEST_TYPE` 默认为 `REQUEST_DATA（1）`，仅在需要总数时设为 `REQUEST_ALL（2）`
3. `like` 查询建议设置合理的 `LIKE_QUERY_PARAM_MIN_LEN`，防止短词导致全表扫描
4. 定义 `ALLOWED_SORT_PROPERTY()` 白名单，防止排序字段注入

### 分表规范

1. 基表须手动创建好（含索引），框架只负责克隆结构创建分片表
2. 跨分片查询需要在业务层按时间/ID 范围逐表查询后合并
3. 分片表名通过 `ShardingTableUtils` 工具方法生成，保持一致性

### 序列规范

1. 生产环境配置 Redis 以启用 `FusionSequenceFactory`，提升 ID 生成吞吐量
2. `sys_seq` 表的 `increment_num` 调大（如 1000）可减少 DB 访问频次
3. 不要将序列 ID 用作分页的 `page offset`，ID 不一定连续

### 事务规范

1. 事务范围尽量小，避免长事务持有连接
2. 事务内操作同一数据源，跨源操作请使用分布式事务框架（如 Seata）
3. `DaoFactory`/`DaoManager` 实例不要跨线程共享

---

## 16. 常见问题

### Q1：DaoManager.load() 无数据时返回什么？如何判空？

`load` / `queryForObject` / `queryForValue` 等查询方法在**查不到数据（或结果为 null）时返回 `DATA_NOT_FOUND_WARN`**，
此时 `getData()` 为 null（`isSuccess()` 为 false）。更新/删除 0 行同样返回 `DATA_NOT_FOUND_WARN`。建议：

```java
ResponseData<User> resp = dao.load(User.class, id);
if (resp.isSuccess() && resp.getData() != null) {
    User user = resp.getData();
    // 正常处理
} else {
    // 无数据（DATA_NOT_FOUND_WARN）或出错
}
```

### Q2：多次调用 update() 后发现 SQL 只更新了部分字段？

这是差量更新的正常行为。若实体不是通过 `load()` 获取的（`_IS_LOADED=false`），则 `update()` 会更新所有 `@ColumnMeta`
字段（非主键）。若是通过 `load()` 获取的，只有 setter 被调用过的字段才会出现在 UPDATE 语句中。

另有一种情况也会少更新字段：带 `@MaskData`（uw-common）或字段名命中 `MaskJacksonModule` 按名规则的字符串列，值是掩码时
`update()` 会跳过这一列并记一条 WARN（`masked value not updated: 表.列`），口令类型的值是空白时同样跳过。
这是写库前的兜底，防止接口响应里的掩码被前端原样回传后当成真值存进库；见到这条告警说明上游有一处没按
“非空且不是掩码才覆盖”写。待更新的列全是掩码或空白口令时一个字段都不用写：不发 SQL、返回 0，与没有字段变更一样对外是
`DATA_NOT_FOUND_WARN`。`save()`（单条与批量）带掩码值时直接报错（`masked value can not be inserted`），空白口令不拦。
详见 `uw-common/README.md` 的 @MaskData 一节。

### Q3：如何配置读写分离？

```yaml
uw:
  dao:
    conn-pool:
      root:
        url: jdbc:mysql://master:3306/db
      list:
        db-read:
          url: jdbc:mysql://replica:3306/db
    conn-route:
      root:
        write-pools: [root]
        read-pools: [db-read]
```

### Q4：如何查询/清理跨多个分片表的数据？

框架不支持自动跨表联合查询，需在业务层手动处理：

```java
// 按日期范围逐表查询
LocalDate start = LocalDate.of(2024, 1, 1);
LocalDate end   = LocalDate.of(2024, 3, 31);
List<LogRecord> all = new ArrayList<>();

for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
    String table = ShardingTableUtils.getTableNameByDate("log_access", d);
    ResponseData<PageList<LogRecord>> resp = dao.list(LogRecord.class, table, param);
    if (resp.isSuccess()) {
        all.addAll(resp.getData().results());
    }
}
```

**删除/清理任务同理**——分表场景下绝不能只 `delete from 基表`，必须遍历分表，
否则分片数据会被静默漏删。id 分片因表名序号上界未知，需查 `information_schema.tables`
枚举全部分表（详见[第 12 节 · 定时清理 / 批量任务与分表](#定时清理--批量任务与分表)）。

### Q5：enableSqlExecuteStats() 对性能有影响吗？

有轻微影响：每次 SQL 执行都会创建 `SqlExecuteStats` 对象并追加到列表。建议仅在开发/调试阶段使用，生产环境通过
`sql-stats.enable=true` + `sql-cost-min` 阈值来只记录慢 SQL。

### Q6：FusionSequenceFactory 在 Redis 故障时怎么办？

Redis 故障时 `FusionSequenceFactory` 的 `INCR` 操作会抛出异常，序列生成失败。建议：

1. 配置 Redis Sentinel 或 Cluster 保障高可用
2. 业务层对序列生成做重试和降级处理

### Q7：Oracle / SQL Server / PostgreSQL 如何接入？

无需修改代码，框架根据 `driver` 类名自动识别方言并切换分页实现：

```yaml
uw:
  dao:
    conn-pool:
      root:
        driver: oracle.jdbc.driver.OracleDriver      # 或 com.microsoft.sqlserver.jdbc.SQLServerDriver / org.postgresql.Driver
        url: jdbc:oracle:thin:@localhost:1521:ORCL   # 或 jdbc:sqlserver://... / jdbc:postgresql://localhost:5432/mydb
```

支持驱动：`mysql` / `oracle` / `sqlserver` / `postgresql`（按 `driver` 类名包含的关键字匹配，未匹配时回退 MySQL 方言）。

---

### Q8：非 dev 环境怎么拿到 SQL 失败的原因？

提示语的环境口径不变：非 dev/debug/test 环境的 `ResponseData.msg` 恒为固定文案“数据库操作执行失败！”。
后台程序需要原因时（如写进业务记录），在 dao 调用返回失败后取 `DaoManager.getLatestErrors()`：当前线程上自上次取走以来各次失败的原始异常，dao 调用的写法不变。

```java
ResponseData<Integer> r = dao.execute(connName, sql);
if (r.isError()) {
    List<Throwable> errors = DaoManager.getLatestErrors();   // 紧跟失败的 dao 调用、在同一线程上取
    Throwable err = errors.get(errors.size() - 1);            // 最后一条就是这次失败
    log.error("执行失败", err);                                  // 完整堆栈进日志
    String reason = err instanceof SQLException sql ? sql.getErrorCode() + ": " + sql.getMessage() : r.getMsg();
    return ResponseData.errorMsg("clone备份执行失败：" + reason);
}
```

- **取到的是什么**：驱动或连接池抛给 dao 的原始异常（带堆栈）。连接池建不起来时最外层是连接池自己的异常，驱动的报错在它的 cause 里，要沿异常链找 `SQLException`。
- **什么时候记**：只有报错（`isError()`）的 dao 调用才记，warn（如影响 0 行）不记。失败后立即取，最后一条就是这次失败；连续多条 dao 调用也可以都执行完再统一取（不超过 8 条时一条不丢）。
- **在哪取**：记在当前线程上，同一线程才取得到；另起的线程、线程池里提交的任务取不到。
- **线程复用**：线程池的线程上，此前没人取的失败会一并取到，取走后这个线程才干净。取之前不要隔着别人的代码（回调、拦截器）也在这个线程上跑 dao。
- **安全**：堆栈，以及 dao 自己异常的 message（带连接池名、SQL 与参数）只用于记日志或按类型、错误码判断，不要写进对外响应。写进业务记录的文本自己从异常里取（错误码、报错）；驱动报错原文可能带库账号名、主机、表名和它引用的一小段 SQL。
- **内存**：只在失败路径上占内存，成功路径零开销；每线程最多留 8 条（软引用持有，内存紧张时会被回收，此时取到空列表）。

## 许可证

[Apache License 2.0](../LICENSE)

## 配置热更新（nacos）

`uw.dao.*` 原地重绑：连接路由/分表映射/环境标记**即时生效**（清路由缓存）；连接池参数变更告警需重启。入口：`UwDaoProperties`（属性）+ `DaoPropertiesManager`（静态访问）。
