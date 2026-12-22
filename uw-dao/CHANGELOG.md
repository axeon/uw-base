# uw-dao CHANGELOG

> 数据访问层（DAO 语义/统计写盘/分表任务）。历史版本变更见 git 历史；自下一版本起在此登记。

## 5.3.85（2026-12-22）

- `load` / `list` / `queryForObject` 把结果集行装进实体的方式改为按列号取值：每个结果集建一次映射（`DaoReflectUtils.RowMapper`），建映射时按字段类型
  选好每列的取值与写入方式，逐行不再按列名找列、不再逐值判断类型。1000 行 × 30 列的实体每行 2.6 微秒降到 1.4 微秒，每行分配 5.1 KB 降到
  2.5 KB；只取 1 行 3.2 微秒降到 2.3 微秒。
- 时间字段（DATE、DATETIME、TIMESTAMP 列）改为取 `LocalDateTime` 再换算成 `Date`，所用的时区就是驱动 `getTimestamp` 用的那一个（DATE 列取驱动
  会话缓存的 JVM 默认时区，DATETIME、TIMESTAMP 列按连接的 `connectionTimeZone` / `preserveInstants` 取，夏令时结束那一小时取后一次），
  读出的毫秒相同。两点表现变化：读出来的是 `java.util.Date` 而不是 `java.sql.Timestamp`（JSON 输出相同，`toString()` 格式不同）；
  本地时区里不存在的时间（夏令时开始时跳过的那一小时）原来读取会抛异常，现在顺延读取。
- 其余情况仍用 `getTimestamp`，行为不变：TIME 列与存时间文本的字符串列（驱动对它们固定按 JVM 默认时区解释）、非 MySQL 驱动的连接、
  `connectionTimeZone=SERVER` 的连接。
- `DAOLiteSaveReflect`（写路径的参数绑定）由按类型的简单类名做字符串匹配改为按类型本身判断，绑定的参数与 SQL 不变。

## 5.3.84（2026-12-22）

- 写库前拦截掩码值，防止前端回传的掩码被当成真值存进库：带 `@MaskData`（uw-common）或字段名命中 `MaskJacksonModule` 按名规则的字符串列，
  值是掩码（`MaskUtils.isMask` 判定）时 `update` 不写这一列并记一条 WARN，`save`（单条与批量）直接报错；口令类型的值是空白时 `update` 同样不写。
  `update(entity, queryParam)` 这条路径同样生效。`save` 只拒掩码值，空白口令不拦（新建时口令是否必填由业务校验）。值为 null 不拦，
  代码明确清空口令的功能不受影响。待更新的列全是掩码或空白口令时 `update` 不发 SQL、返回 0，与没有字段变更一样对外是 `DATA_NOT_FOUND_WARN`。手写 SQL 不经过这里。
- 没打注解、没登记按名规则的应用行为不变。

## 5.3.83（2026-12-11）

- `FusionSequenceFactory.getRandomSequenceIdFromPool` 的补池脚本由逐个 `SADD`（10000 次调用）改为每批 5000 个成员的批量 `SADD`
  （批次须小于 Lua `unpack` 的 8000 个返回值上限）。脚本在 Redis 主线程内执行，旧写法每次补池阻塞 Redis 20ms 以上并进慢日志
  （dev 实测 22~26ms），改后约 5ms。发号语义不变。
- 修复 `FusionSequenceFactoryTest` 的 Redis 清理不生效：清理句柄改为连 `uw.dao.redis` 同一个库。此前走自动配置的
  `StringRedisTemplate`（连 localhost:6379），异常被吞掉，每跑一次在 dev 库残留 4 个 `TEST_FUS_*` 键。

## 5.3.82（2026-12-10）

- 新增 `DaoManager.getLatestErrors()`：取走当前线程上自上次取走以来报错的 dao 调用的原始异常（驱动或连接池抛出的，带堆栈），
  按发生顺序。非 dev/debug/test 环境的 `ResponseData` 仍只返回固定文案，后台程序需要失败原因时在 dao 调用返回失败后、同一线程上取
  （最后一条就是这次失败；连续多条 dao 调用也可以都执行完再统一取）。warn 不记。
- 每线程最多留 8 条，满了丢最早的；软引用持有，内存紧张时会被回收。只在失败路径上占内存，成功路径零开销。

- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
