# uw-dao CHANGELOG

> 数据访问层（DAO 语义/统计写盘/分表任务）。历史版本变更见 git 历史；自下一版本起在此登记。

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
