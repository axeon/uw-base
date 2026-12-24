# 2026.1200.0012 版本升级说明

uw-common 1.1.129（口令、车牌、邮箱三种掩码的形状调整，`MaskUtils.FULL_MASK` 改名）。

## uw-common（1.1.129）
1. 口令掩码由 `****` 改为 `**********`（`MaskUtils.PASSWORD_MASK`）：`maskPassword`、`@MaskData` / `@MaskData(PASSWORD)` 与按名规则命中的口令字段，出口都是十个星号。
2. 车牌掩码改为保留前 3 位与末 2 位：`京A12345 -> 京A1**45`，新能源 8 位 `京AD12345 -> 京AD***45`；长度 ≤ 5 时整体输出 `****`。
3. 邮箱掩码改为本地部分与域名都保留首尾各 1 位：`alice@example.com -> a***e@e*****e.com`；多级域名只掩顶级域名之前的那一段（`tom@mail.example.com -> t*m@mail.e*****e.com`）。
4. `MaskUtils.isMask` 的车牌、邮箱形状跟着变：`京A*****`、`a****@example.com` 这类旧形状不再判为掩码，修改接口回传它们会被当成新值，各中心有回传旧掩码的页面要跟着放新值。
5. `MaskUtils.FULL_MASK` 改名为 `TOO_SHORT_MASK`（过短时的整体输出），固定掩码串另立常量 `FIXED_MASK`，取值不变。该常量只在 uw-common 内部使用，改名不影响其他仓。

# 2026.1200.0011 版本升级说明

uw-common 1.1.128（序列化掩码、`MaskUtils.isMask`、`MaskUtils` 六个方法改名）、uw-httpclient 2.3.19（日期模块复用 `DateJacksonModule`）、uw-auth-client 6.2.38（跨中心 RPC 的 JSON 转换器与 Spring 的日期配置一致）、uw-common-app 1.1.127（Spring 的 JsonMapper 挂掩码模块）、uw-dao 5.3.84（写库前拦截掩码值）、5.3.85（实体装载按列号取值，时间字段读出来是 `java.util.Date`）。

## uw-common（1.1.128）
1. 新增 `@MaskData` / `MaskType` / `MaskJacksonModule` 与 `MaskUtils.maskPassword`：口令等敏感字符串经 Jackson 序列化自动掩码，类型对应 `MaskUtils` 的方法；只管出口，反序列化原样接收。`JsonUtils` 已挂上模块。详见 `uw-common/README.md` 的 @MaskData 一节。
2. 新增 `MaskUtils.isMask(type, value[, keepPrefix, keepSuffix])`：按类型判断一个值是不是掩码，修改接口用它识别前端回传的掩码，写法是“非空且不是掩码才覆盖”。两个 Jackson 模块都在新包 `uw.common.jackson`。按名规则（字段名含词干即掩码）默认没有，由各中心启动时调 `MaskJacksonModule.registerNameRules` 登记。
3. 新增 `DateJacksonModule`：`JsonUtils` 与 uw-common-app 原先各写一遍的日期序列化器、反序列化器收拢成一个模块，两边共用，行为不变。

## uw-common-app（1.1.127）
1. Spring 容器的 JsonMapper 挂上同一个掩码模块与同一个 `DateJacksonModule`（替换原先内联的日期序列化器、反序列化器），接口响应与 `JsonUtils` 一致。没打注解、没登记规则的应用行为不变。

## uw-dao（5.3.85）
1. 写库前拦截掩码值：带 `@MaskData`（或字段名命中 `MaskJacksonModule` 按名规则）的字符串列，值是掩码时 `update` 不写这一列并记告警，`save`（单条与批量）直接报错 `masked value can not be inserted`（只拒掩码值，空白口令不拦）；待更新的列全是掩码或空白口令时 `update` 不发 SQL、返回 0，对外是 `DATA_NOT_FOUND_WARN`；口令列的值是空白时 `update` 同样不写。按查询条件的 `update(entity, queryParam)` 同样生效。值为 null 不拦，清空口令的功能不受影响。手写 SQL 不在拦截范围内。没打注解、没登记按名规则的应用行为不变。
2. （5.3.85）`load` / `list` / `queryForObject` 把结果集行装进实体的方式改为按列号取值：每个结果集建一次映射（`DaoReflectUtils.RowMapper`），建映射时按字段类型选好每列的取值与写入方式。时间字段（DATE、DATETIME、TIMESTAMP 列）改取 `LocalDateTime` 再换算成 `Date`，所用的时区就是驱动 `getTimestamp` 用的那一个；TIME 列、存时间文本的字符串列、非 MySQL 驱动、`connectionTimeZone=SERVER` 的连接仍用 `getTimestamp`。多行列表每行 2.6 微秒降到 1.4 微秒，分配减半；只取 1 行 3.2 微秒降到 2.3 微秒。写路径的参数绑定 `DAOLiteSaveReflect` 由按类型的简单类名做字符串匹配改为按类型本身判断，绑定的参数不变。

## uw-auth-client（6.2.38）

1. 跨中心 RPC（`baseAuthClientRestClient` / `authRestClient`）的 JSON 转换器改用 `JsonUtils.getRawJsonMapper()`：日期格式、时区、未知属性的处理与 Spring 的 JsonMapper 一致，不挂掩码模块。请求体里的 `Date` 从 UTC（`...Z`）改为本地时区偏移（`...+08:00`），时间点相同；响应里 `yyyy-MM-dd HH:mm:ss` 这类时间文本从解析失败变为能解析，只有日期的文本从 UTC 零点变为本地零点。

## uw-httpclient（2.3.19）
1. 调外部 HTTP 接口的 JSON、XML 两个映射器改用 uw-common 的 `DateJacksonModule`，与 `JsonUtils`、Spring 的 JsonMapper 共用同一个日期模块，行为不变。有意不挂掩码模块：请求体是发往外部接口的真值。

## 升级注意
1. 带口令属性的对象不能经 `JsonUtils` 做 JSON 往返当真值用（解析回来口令是掩码串）；要存真值 JSON 再读回的地方用 `JsonUtils.getRawJsonMapper()`。按名规则登记后对 `JsonUtils` 与 Spring JsonMapper 的所有序列化出口生效（含接口响应、`valueToTree` / `convertValue`），只登记完整的口令词干，不要登记 `key` / `token` / `auth`。
2. uw-dao 升级后，带 `@MaskData`（或命中按名规则）的列在 `update` 时写入掩码值或空白口令会被跳过并记告警，`save` 时写入掩码值会报错。没打注解、没登记按名规则的应用不受影响。
3. uw-dao 5.3.85 起，`load` / `list` / `queryForObject` 读出的时间字段是 `java.util.Date` 而不是 `java.sql.Timestamp`（字段声明类型本来就是 `Date`，毫秒与 JSON 输出不变）；依赖 `Timestamp.toString()` 格式或 `Timestamp` 独有方法的代码要改。本地时区里不存在的时间（夏令时开始时跳过的那一小时）原来读取会抛异常，现在顺延读取。

# 2026.1200.0010 版本升级说明

uw-common-app 1.1.126（`IdStateQueryParam` 新增 `stateGt`/`stateLt`）、uw-task 5.3.5（测试期依赖版本交给 BOM）+ 根 pom 升级 Spring Boot 4.2.1 / Spring Cloud 2026.0.1。

## 根 pom
1. Spring Boot 4.2.0 升到 4.2.1，Spring Cloud 2026.0.0 升到 2026.0.1（后者声明的配套 Boot 版本即 4.2.1）。两者都是补丁版本，导入的 BOM 清单不变，随之变动的有三方版本：Spring Framework 7.1.1、Spring Security 7.2.1、Spring Data 2026.1.1、Spring AMQP 4.2.1、Jackson 3.1.9 / 2.21.9、Netty 4.2.22、Tomcat 11.0.30、Logback 1.6.8、Micrometer 1.18.1、Elasticsearch 客户端 9.5.7。
2. 下游项目把 parent 指到 `2026.1200.0010` 即继承上述版本，自身的 `spring-cloud.version` 等属性不用改。

## uw-common-app（1.1.126）
1. `IdStateQueryParam` 新增 `stateGt`（`state>?`）与 `stateLt`（`state<?`）两个开区间状态过滤字段，含 getter/setter 与同名链式方法；原有 `stateGte`/`stateLte` 的注释去掉写死的状态值含义。

## uw-task（5.3.5）
1. 测试期依赖 `spring-amqp-client`（`AmqpClientLibraryBench` 专用）不再写死版本，随 `spring-amqp-bom`（Spring Boot BOM 导入）走，与 `spring-amqp` 核心保持同版本。运行时依赖与代码无变化。

# 2026.1200.0009 版本升级说明

uw-dao 5.3.83（随机池补池脚本改分批 SADD）。

## uw-dao（5.3.83）
1. `FusionSequenceFactory.getRandomSequenceIdFromPool` 的补池脚本由逐个 `SADD`（10000 次调用）改为每批 5000 个成员的批量 `SADD`。脚本在 Redis 主线程内执行，旧写法每次补池阻塞 Redis 20ms 以上并进慢日志（dev 实测 22~26ms），改后约 5ms。发号语义不变（先判容量、再追加、再 pop，原子性不变）。
2. 修复 `FusionSequenceFactoryTest` 的 Redis 清理不生效：清理用的 `StringRedisTemplate` 改为连 `uw.dao.redis` 同一个库。此前它走自动配置、连 `localhost:6379`，异常被吞掉，每跑一次在 dev 库残留 4 个 `TEST_FUS_*` 键。

# 2026.1200.0008 版本升级说明

uw-common-app 1.1.125（随根 pom 升版，代码与 1.1.124 相同）、uw-dao 5.3.82（`getLatestErrors`）、uw-webot 1.0.25（整体重写：取消浏览器进程池，改为会话模型）+ 根 pom 收拢 `git-commit-id-maven-plugin` 配置。

## uw-dao（5.3.82）
1. 新增 `DaoManager.getLatestErrors()`：取走当前线程上自上次取走以来报错的 dao 调用的原始异常（带堆栈）。非 dev/debug/test 环境的 `ResponseData` 仍只返回固定文案，后台程序需要失败原因时紧跟失败的 dao 调用、在同一线程上取。详见 `uw-dao/README.md` 的 Q8。

## uw-common-app（1.1.125）
1. 新增应用版本信息：启动时读取构建产物 `git.properties`，输出一行启动日志（`SysAppInfo: name=… version=… commit=… branch=… buildTime=… commitTime=… startTime=…`），并提供 `GET /sys/info` 接口（直接返回 `SysAppInfo`，不包 `ResponseData`），匿名接口，不需要登录。业务里直接调静态方法 `SysAppInfoHelper.getAppInfo()` 取用，不用注入。
2. `SysAppInfo.activeProfiles` 为生效的 profile 列表。
3. 新增配置项 `uw.common.app.enableAppInfo`（默认 `true`）。

## uw-webot（1.0.25）
1. 整体重写，API 不兼容：取消浏览器进程池。Playwright 驱动同一时刻只能被一个线程使用，原实现的每个浏览器实例其实是串行单位，池只剩记账和连坐（一个页签超时，同一浏览器上的其他页签一起失效）。改为会话模型：一个 `WebotSession` 独占一个线程、一个驱动进程、一个浏览器进程，`WebotManager` 只管并发名额、空闲回收和代理池。
2. 新增：`run` / `exec` 提交代码块、登录态导入导出、会话内换代理、按账号确定生成的设备档案、验证码求解链（本地 ddddocr、Capsolver、2Captcha）、拟人操作与条件等待、短信码来源、人工介入、`step` / `commit` 与证据存储。
3. Playwright 1.61.0 升到 1.65.2，根 pom 的 `playwright` 版本随之更新。
4. 没有发布过的 1.0.24（浏览器池并发借页超限修复）随池一起删除。详见 `uw-webot/CHANGELOG.md`。

## 根 pom
1. `git-commit-id-maven-plugin` 在根 pom 的 `build/plugins` 里声明：随继承对所有项目生效，下游应用的 pom 不用再声明（已有的声明可以删掉）。配置：`verbose=false`、`failOnNoGitDirectory=false`、`offline=true`、`abbrevLength=16`；execution 由 `spring-boot-starter-parent` 绑定。
2. 插件的构建时间（`git.build.time`）取 Maven 的构建时间戳（`${maven.build.timestamp}`）。此前它取 `project.build.outputTimestamp`，CI 的 runner 上是 Maven 3.10，这个属性有默认值 `1980-02-01`，CI 构建出来的镜像里 `buildTime` 恒为 1980 年；本地 Maven 3.9 没有这个默认值，所以本地看不出来。
3. uw-base 的 19 个库 jar 里也各带一份本仓库的 `git.properties`（1KB 左右）。应用的 fat jar 里自己的那份在 `BOOT-INF/classes` 下、排在库 jar 前面，应用版本信息读到的是应用自己的。

## 测试
1. 依赖 dev 中间件的测试类（uw-kv 的 Redis 测试、uw-dao 的发号器测试、uw-task 的 `UwTaskIntegrationTest`、uw-log-es 连 dev ES 的 `LogClientReadModeTest` 与 `LogClientDSLTest`）按 `UW_TEST_*_PASSWORD` 环境变量决定是否执行，变量缺失时跳过。
2. `LogClientReadModeTest` 删除写死的 500 秒 `Thread.sleep`，uw-log-es 单测由 8 分钟降到数秒。
3. 根 pom 的 surefire 配置增加测试 JVM 时长上限 `uw.surefire.timeout`（默认 600 秒），超时判失败；随继承对下游生效，可用 `-Duw.surefire.timeout=0` 关闭。
4. 新增 `script/test-env.py`（从 IDE 运行配置的 nacos 凭据导出测试环境变量），用法见 README「运行测试」。

## 升级注意
1. 每个依赖 uw-common-app 的应用启动后都会多出匿名的 `GET /sys/info`（不加 `@MscPermDeclare`，不校验 Token，也不登记到 auth-center 的权限列表）。接口只输出应用名、生效的 profile、版本、提交号、分支和时间；主机、端口、JDK 版本等内容有意不放进这个接口。
2. 提交号缩写（`git.commit.id.abbrev`）由 7 位变为 16 位；接口输出的 `gitCommit` 始终是完整提交号，不受影响。

# 2026.1200.0002 版本升级说明

uw-dao 5.3.81、uw-auth-service 6.2.92（异常响应带堆栈的环境口径纳入 `test`）。

## uw-auth-service（6.2.92）
1. `GlobalExceptionAdvice` 返回 500 堆栈的 profile 由 `dev`/`debug` 扩为 `dev`/`debug`/`test`；`test` 环境下 `data` 为完整堆栈。

## uw-dao（5.3.81）
1. 数据库异常提示语带堆栈的 profile 由 `dev`/`debug` 扩为 `dev`/`debug`/`test`；`test` 环境下恢复返回异常详情（完整堆栈）。

## 升级注意
1. 1200.0001 的"非 dev/debug 环境只返回固定文案"对 `test` 不再适用：dev 环境的容器以 `test` profile 运行，升级后 dev 上两处堆栈开关生效。
2. 用 `test` profile 的环境都会把堆栈返回给客户端，请勿用 `test` profile 承载对外服务。

# 2026.1200.0001 版本升级说明

uw-dao 5.3.80、uw-auth-service 6.2.91（异常响应在 dev/debug 环境带完整堆栈）。

## uw-auth-service（6.2.91）
1. `GlobalExceptionAdvice` 对 500 的响应：profile 含 `dev` 或 `debug` 时 `data` 为完整堆栈（`ExceptionUtils.exceptionToString`），其他环境 `data` 为空；提示语（客户端 IP、请求路径、方法、异常摘要）不变，堆栈仍写服务端日志。

## uw-dao（5.3.80）
1. 环境判定简化：由"按 `uw.dao.prod-profiles` 前缀名单判定生产环境"改为"是否 `dev`/`debug`"，`UwDaoProperties.prodProfiles` 与 `isProdProfile` 删除，`DaoPropertiesManager.isProdProfile()` 改为 `isDevDebugProfile()`。
2. `DaoManager` 封装数据库异常（`TRANSACTION_ERROR`）：`dev`/`debug` 环境提示语带完整堆栈；其他环境只返回固定文案"数据库操作执行失败！"，不再拼接 `e.getMessage()`。`data` 仍为各方法的类型默认值。

## 升级注意
1. 环境判定口径与 Swagger 开关一致（精确匹配 `dev`/`debug`）。此前 `test`、`uat` 等非生产前缀的 profile 也能拿到数据库异常信息，升级后与生产一致只返回固定文案；如需排障信息，请给该环境加 `dev` 或 `debug` profile。
2. nacos 等配置中若存在 `uw.dao.prod-profiles`，已是无效键，直接删除。

# 2026.1200.0000 版本升级说明

uw-auth-service 6.2.90（鉴权四项修订）+ 依赖管理升级（nacos-client、commons-lang3）。

## uw-auth-service（6.2.90）
1. 权限码改用命中的路由模板 + 请求方法（如 `/user/{id}/list:GET`），与注册权限时的口径一致：带路径变量的接口可以使用 `AuthType.PERM/SUDO`（原按实际请求 URI 匹配，带路径变量时无法命中）。模板取自 Spring 查找 Handler 时写入的请求属性，不额外做匹配；操作日志仍记录实际请求 URI。权限表里已是模板形式，存量数据无需迁移。
2. 匿名 Token（`AuthServiceHelper.genAnonymousToken`）解析后的 Token 类型由 `TEMP(0)` 改为 `NONE(-1)`：只能访问 `AuthType.NONE` 的公开接口，不再通过所有 `TEMP` 接口。`TEMP` 接口仅认证中心签发的临时 Token 可访问。
3. 鉴权响应码无法识别（含空码）时转为 `TokenServiceException`（503）拒绝，提示语带回原始码与信息（`[code=xxx]原信息`）并打一条 WARN；此前不写响应，表现为空的 200。
4. `GlobalExceptionAdvice` 对 500 不再向客户端返回堆栈（`data` 为空），完整堆栈只写服务端日志；提示语仍含客户端 IP、请求路径、方法与异常摘要。
5. 新增单测 4 个类（异常处理、响应码转换、过滤器权限码、匿名 Token 访问范围）。

## 依赖管理
1. `nacos-client` 3.3.0 → 3.3.1。
2. `commons-lang3` 3.20.0 → 3.22.0。

## 升级注意
1. 第 1 项把鉴权口径由实际请求 URI 换成路由模板。不带路径变量的接口两者等价（服务不带 servlet 上下文路径时）。建议先升级 uw-auth-center 并在 dev 回归登录与带权限接口，再升级其余服务。
2. 第 2 项之后，依赖匿名 Token 调用的接口必须是 `AuthType.NONE`；白名单接口若声明为 `TEMP` 需改为 `NONE`。

# 2026.1000.0023 版本升级说明

uw-auth-service 6.2.89（查无数据返回 404 + 应用注册成功事件）。

## uw-auth-service（6.2.89）
1. 查无数据返回 404：响应体为 `ResponseData` 且为 `warn` + `uw.dao.data.not.found.warn` 时 HTTP 状态码改为 404，响应体不变；服务间 RPC 接口（路径含 `/rpc/`）保持 200 + warn。前端无需修改（对非 2xx 走错误拦截器）。
2. 新增 `AuthAppRegisteredEvent`：应用注册成功（权限表与应用 ID 就绪）后发布，供启动期依赖权限表的后续动作监听，取代"应用就绪时直接读权限表"的竞态写法。

# 2026.1000.0022 版本升级说明

uw-task 5.3.3（首次拉取配置失败先重试再降级，消除 uw-task-center 自身启动时的降级/恢复抖动）。

# 2026.1000.0021 版本升级说明

uw-task 5.3.2（配置取值规整 + 队列形态迁移 + 逐行评审修复）。

## uw-task（5.3.2）
1. 任务配置取值规整：新增 `uw.task.util.TaskConfigValidator`，`normalize(config)` 把非法取值回退默认值并打一条 WARN（配置进入框架时调用，默认配置上传 task-center 前也规整）；`validate(config)` 只报告不修改，供 task-center 保存配置时拒绝非法输入。
2. 队列形态变更的有条件迁移：同名队列的 `x-queue-type` 与配置不一致时，队列确认无消息且无消费者才删除重建（两个方向都迁，不依赖 Leader）；判空用的是待投递消息数，quorum 改回 classic 时未到期的原生延迟消息会随旧队列删除。
3. 逐行评审修复：任务 bean 被 CGLIB 代理时按真实类名建索引；默认配置上传 task-center 失败不再静默（先以本地默认配置启动，每周期重试上传）；去掉多余的 `@EnableScheduling`；`runQueue` 本地执行入口失败时降级入队；外来消息日志只打消息体前 256 字节；项目前缀匹配带点号边界；全局限速被拒的请求不占用配额等。详见 uw-task/CHANGELOG.md。

# 2026.1000.0020 版本升级说明

uw-task 5.3.1（全面评审修订）+ 根 pom flatten 自动清理。

## uw-task（5.3.1）
1. 协议默认值改为 091（仅对端不提供 0-9-1 而提供 1.0 时走 1.0，仍零配置）；091 + quorum 接入 RabbitMQ 4.4 原生延迟消息；`prefetchNum` 默认值 1 → 10。
2. 运行档位三档（完整 / 仅定时任务 / 不装配）与启动参数校验；task-project 前缀全链路一致。
3. 评审修复：1.0 远程 RPC 回结果、1.0 异步发布失败可重发、`getListenerManager()` 补回、`onPreExecute` 回调恢复等；javadoc 全面补齐、日志与异常文案语言对齐。详见 uw-task/CHANGELOG.md。

## 根 pom
1. flatten 插件：`flatten:clean` 追加绑定到 deploy 阶段，发布之后自动清掉各模块的 `.flattened-pom.xml`（install / compile / package 构建后仍保留，`mvn clean` 清理）。

# 2026.1000.0019 版本升级说明

uw-task 5.3.0：延时 zset 收敛为 project 单分片（`uw-task-delay:{task-project}`）、延时积压 `delayBacklog` 随主机上报、RPC 远程调用异常一律重试（上限 20 次，用户裁决）。

# 2026.1000.0018 版本升级说明

重发字面化根 pom：0017 的根 pom 误用 deploy-file 上传，`${revision}` 占位符原样进入私服，导致下游 CI 解析失败。本版只重发根 pom。

# 2026.1000.0017 版本升级说明

装配门控 + WARN 全面铺开：连接型自动配置（uw-kv 1.5.3 / uw-mfa 1.1.83 / uw-task 5.2.1）未配置必需 host 时一次性 WARN 并跳过装配。

# 2026.1000.0016 版本升级说明

uw-kv 1.5.2 装配门控（单模块改动，只发根 pom 与 uw-kv）。

# 2026.1000.0015 版本升级说明

uw-task 5.2.0 终态重构 + 全仓 bean 收敛 + nacos 热更新 + 命名一致化（19 模块全部 +1，uw-task 5.2.0 首发）。

## uw-task（5.2.0，形态重写）
1. croner 自续期调度：纯虚拟线程（每 croner 一个 sleeping VT + active 门闩 + synchronized 防孤儿续期），弃用 Spring TaskScheduler Trigger 通道；修正原版缺陷（onPostExecute 回调时 resultData/finishDate 未就位、runTask 体内 scheduleDate 不可见）。
2. 延时路由单源化：TaskAmqpOps.supportsNativeDelay() 自述能力（091 恒 false → 延时任务自动转 Redis zset 搬运），协议实现与路由不可能错位。
3. TaskAutoConfiguration 单 bean 化：对外仅 taskFactory 一个 bean（TaskListenerManager 经 TaskFactory.getListenerManager() 暴露），TaskLifecycleBootstrap 并入配置类 SmartLifecycle，Transfer↔SendCenter 互指经装配期回填破环。
4. 全量 VT 化：rpc/local 池改 LimitedVirtualThreadExecutor（VT+并发上限背压），删除 croner-thread-num / task-rpc-min-thread-num / task-local-min-thread-num 配置，两个 max 值语义改为纯并发上限。
5. TaskSendListener 投递侧监听（onDelaySubmit/onSendFail）+ 投递重试日志降噪；initContact() 默认空联系人。

## 全仓治理
1. bean 收敛：uw-kv 12 bean→1（Global* 静态门面内化 + kvRedisConnectionFactory defaultCandidate=false 防宿主冲突）；uw-auth-service AuthServiceHelper 锚点内联。
2. nacos 热更新：9 个模块内联 PropertiesRefresher（EnvironmentChangeEvent 原地重绑保实例，静态 Helper 自动生效）；uw-dao 含清路由缓存 + 连接池差异告警（查表配置即时生效、连接池参数需重启）。
3. 命名一致化：DaoConfig→UwDaoProperties、DaoConfigManager→DaoPropertiesManager（移 util 包）、conf 下 Properties/AutoConfiguration 全部 Uw 前缀（14 类 69 文件）、LimitedVirtualThreadExecutor.CallPolicy→RejectedPolicy（方法 rejectedExecution 对齐 JDK）。
4. Deprecated 清零：AllEncompassingFormHttpMessageConverter→FormHttpMessageConverter、nacos 两常量字面量化、AutoServiceRegistration 局部 suppress（上游无替代）。
5. 批量：14 模块 spring-boot-configuration-processor、16 模块 CHANGELOG、oauth2-client QrCodeTest 既有 2E 修复。

## 测试
全仓 673 run / 0 fail / 0 err / 17 skip（dev 凭据）+ FullFlowE2ETest 真实 broker 2/0/0。

# 2026.0900.0006版本升级说明
uw-common 的 MoneyUtils 与 CurrencyUtils 打通，金额计量口径由硬编码「分」升级为币种感知的「最小货币单位」，支持 ISO 4217 全部精度（0/2/3/4 位），修复跨精度币种汇率换算的量级错误、大额金额精度截断与币种代码大小写陷阱；修复 uw_common / uw_validate 国际化资源错置导致的 i18n 全面失效。

## uw-common
1. CurrencyUtils 新增最小货币单位能力：getMinorUnit(Currency/String) 返回币种小数位数（ISO 4217 exponent），getScale(Currency/String) 返回换算比例 10^minorUnit。数据源为 JDK 内置 Currency 表，随 JDK 更新维护，无需自建币种字典。黄金(XAU)等非流通代码 JDK 返回 -1，统一归一化为 0，保证比例恒为正。币种代码解析大小写不敏感并自动去除首尾空白。
2. MoneyUtils 新增币种感知的主单位/最小单位转换：toMajor(long, Currency/String) 与 fromMajor(String, Currency/String)，小数位数按币种决定——CNY 1999→"19.99"、JPY 1000→"1000"、KWD 1999→"1.999"。fromMajor 对超出币种精度的入参抛出 IllegalArgumentException（fail-closed，不静默截断，避免资金差错）。
3. MoneyUtils 新增 exchange(long, String rate, Currency/String from, Currency/String to) 跨币种换算，自动修正两币种的最小单位精度差，公式为 minorTo = minorFrom × rate × 10^(minorUnitTo − minorUnitFrom)。⚠️ 此前用 multiplyRate 直接换算在精度不同的币种间会产生量级错误：100.00 USD 按汇率 150 换日元，未修正得 1500000（150 万日元），正确为 15000 日元，相差 100 倍；两币种精度相同时修正因子为 1，与 multiplyRate 等价。
4. MoneyUtils.Chain 携带币种：新增 of(long, Currency/String)、ofMajor(String, Currency/String) 入口，新增 major() 按币种精度结算、minor() 作为 cent() 的多币种语义别名、currency() 读取币种、exchangeTo(rate, 目标币种) 链式换算（币种变化故返回新实例）。Chain 之间的 add/subtract/gt/gte/lt/lte 校验币种一致性，不一致抛出 IllegalArgumentException 防止串币；equals 对币种不一致返回 false 而非抛异常，以符合 Object.equals 通用约定。

## 兼容性说明
1. toYuan/fromYuan/ofYuan/yuan()/cent() 全部保留且语义不变（内部委托 CNY 实现），存量按「分」计量的调用无需任何改动。币种缺省一律按 CNY 处理。
2. 唯一行为变更：Chain.toString() 由 "1.99" 改为 "1.99 CNY"（追加币种代码，便于日志排查串币）。该方法仅用于调试展示，结算请使用 cent()/minor()/major()/yuan()。
3. 多币种业务请改用 toMajor/fromMajor/exchange —— toYuan/fromYuan 的「元」概念仅对 2 位币种成立，对 JPY(0 位)、KWD(3 位)等会得到错误结果。

## 缺陷修复
1. 修复 i18n 资源错置导致的国际化全面失效：uw_common（CommonResponseCode）与 uw_validate（ValidateResponseCode）两族共 26 个 properties 原置于 uw-common-app，而其归属类在 uw-common。因 ResponseCode 按 codePrefix 推导 basename 从 classpath 加载，仅依赖 uw-common 而不依赖 uw-common-app 的 16 个模块（uw-dao / uw-cache / uw-auth-client / uw-httpclient 等）在运行期找不到资源包，getLocalizedMessage() 静默回退中文兜底文案，所有语种失效且无任何报错。现将资源移至归属模块 uw-common，与 uw-dao / uw-mfa / uw-oauth2-client 各自携带自身资源的既有约定一致。修复后 en/ja/ko 等语种在仅有 uw-common 的环境下正常解析。
2. 修复大额金额精度截断（存量缺陷）：multiplyRate(long,String) 与 multiplyRate(long,double) 原用 MathContext.DECIMAL64（16 位有效数字）做乘法，而 long 最大 19 位有效数字，超过 16 位的金额被静默截断——实测 1234567890123456789 × 1.0 得 1234567890123457000，误差 211。现移除 MathContext 改为精确乘法；exchange 同源问题一并修正，其降精度分支改用 divide(divisor, 0, HALF_UP) 一次定标，既保精度又避免无终止小数抛 ArithmeticException。已补回归测试并经变异测试验证（还原旧实现即失败）。
3. 修复币种代码大小写陷阱：Currency.getInstance 仅接受大写 ISO 代码，此前传入小写（如库表取出的 "jpy"）会抛异常并被静默兜底为默认 CNY，导致 JPY 按 2 位精度换算产生 100 倍错误。现 getCurrency 统一 trim + toUpperCase(Locale.ROOT) 归一化（用 ROOT 而非默认 Locale，避免土耳其语环境下 i→İ 的误转），大小写与首尾空白均不再影响解析。

# 2026.0900.0001版本升级说明
uw-httpclient 对称补齐写方法（POST/PUT/PATCH/DELETE）的请求体能力，新增 BodyQuery（请求体 + queryParam）系列；uw-ai 新增积点计费体系与结构化输出自校正；uw-common 新增全局审批状态 AuditState；同步升级 Spring Boot 4.1.1 / Spring Cloud 2025.1.3 / nacos-client 3.3.0-BETA。

## uw-httpclient
1. 新增 BodyQuery 系列（请求体 + URL queryParam）：postBodyQueryForData/Entity、putBodyQueryForData/Entity、patchBodyQueryForData/Entity、deleteBodyQueryForData/Entity，适用于 JSON body 同时需通过 query 传递分页/筛选参数的场景（如 POST /search?page=1 + 筛选 body）。每族提供 Class/TypeReference/JavaType 三套响应类型 × 带不带 headers 重载，共 32 个公开方法 + 4 个私有底层。
2. DELETE 补齐 Body 与 Form：新增 deleteBodyForData/Entity（带 RequestBody，用于批量删除等场景）、deleteFormForData/Entity。DELETE 现与 PUT/PATCH 对称（无 body queryParam / Form / Body / BodyQuery）。
3. PUT/PATCH 补齐文件上传：新增 putFormFileForData/Entity、patchFormFileForData/Entity，与 postFormFile 同构（MultipartBody + OkHttp .put/.patch）。

## uw-ai
1. 新增 AI 积点计费体系：AiCreditRpc 支持 saas 积点充值/回收（credits 可为负=回收）、余额查询、员工限额查询（周期已过按重置后口径返回）与员工当前周期已用清零；AiClientHelper 新增 rechargeSaasCredits / getSaasCreditsBalance / getUserCreditsLimit / resetUserCreditsLimit 门面方法，配套 AiCreditBalanceVo / AiCreditLimitVo / AiCreditRechargeParam / AiCreditUserLimitParam。
2. AiModelConfigVo 新增模型计费字段：creditRateInput/Output/Cached（积点倍率，千分比，1000=1.0 倍）与 priceInput/Output/Cached（厂商定价，分/百万 token）。
3. AiConfigRpc 接口增加 saasId 首参（listModelConfigByApi / getModelConfig / getApiConfig），configCode/apiCode 按 (saas_id, code) 唯一域解析；AiClientHelper 新增带 saasId 重载（listModelInfoById / listModelInfoByCode / getModelApiByCode），原单参方法委托平台域（saasId=0），兼容存量调用。
4. 新增 StructuredOutputAdvisor 结构化输出顾问：请求侧追加目标类型 JSON Schema 格式说明，输出 JSON 解析失败时携带错误信息与上次输出自校正重试（默认最多 3 次），替代原 BeanOutputConverter 直转。

## uw-common
1. 新增 AuditState 全局审批状态枚举，统一审批状态机值域：INIT(0) 草稿 / APPLY(1) 已申请待审批 / CANCEL(-1) 已撤回 / APPROVE(2) 审批通过 / REJECT(-2) 审批拒绝 / REVOKE(-3) 已撤销 / EXPIRE(-4) 已过期；死单（终态）查询约定 audit_state < 0；与数据状态维 CommonState 正交（audit_state 表达审批生命周期，state 表达数据行生命周期）；未知值解析保守回落 REJECT。

## uw-common-app
1. AuthIdStateQueryParam 构造器自动绑定 saasId，AuthQueryParam 用户类型判断逻辑简化（saas 隔离强化）。
2. 系统日志表结构优化：sys_crit_log 删除 op_state / op_log / exception 冗余字段；sys_crit_log 新增 (saas_id,user_id)、(biz_type,biz_id)、(saas_id,request_date) 索引，sys_data_history 新增 (entity_class,entity_id)、(saas_id,user_id)、(saas_id,create_date) 索引。

## 依赖升级
1. Spring Boot 4.1.0→4.1.1，Spring Cloud 2025.1.2→2025.1.3，nacos-client 3.2.3→3.3.0-BETA。
2. 模块版本联动：uw-ai 1.1.37、uw-common 1.1.113、uw-common-app 1.1.112、uw-log-es 3.1.107。

## ⚠️ 不兼容变更
1. AiConfigRpc 三个方法签名加 saasId 首参，需与 uw-ai-center 服务端同步升级；AiChatRpc.chatGenerate 及 AiClientHelper.chatGenerate 更名为 generateStream。
2. sys_crit_log 删除 3 个冗余列并新增组合索引，存量库需同步执行 DDL 变更（删列 + 建索引）。

# 2026.0800.0002版本升级说明
全面适配 Spring Boot 4.1 + Spring Framework 7 + Jackson 3。

## 核心升级
1. Spring Boot 3.5→4.1，Spring Framework 6→7，Spring Cloud→2025.1。
2. Jackson 2→3：core/databind 包名 com.fasterxml.jackson→tools.jackson；注解包 com.fasterxml.jackson.annotation 保留不变（Jackson 3 仍依赖 annotations 2.x）。
3. nacos-client→3.2.2，fork SCA 2025.1.x 成 uw-nacos-client（脱离 Spring Cloud Alibaba）。

## uw-common-app 重构
1. 新增 CommonAppEnvPostProcessor：Swagger 禁用 + LB 缓存禁用改为免配置默认项（可被 application.yml 覆盖）。
2. 优雅停机交由 uw-nacos-client NacosGracefulShutdownDelegate，删除原 onContextClosedEvent（曾双触发）。
3. 日期输出开关 DATE_AS_ISO：true=ISO 字符串（默认，与 JsonUtils 一致），false=毫秒时间戳。
4. WebMvcConfigurer.extendMessageConverters（Spring 7 废弃）迁移到 configureMessageConverters(ServerBuilder)。

## 各 center 配置统一
1. application.yml 单处 spring.config.import + ${NACOS_*} 环境变量驱动，零 profile 文件（debug/test/uat/prod 均靠环境变量）。
2. nacos dataId 去掉 .yaml 后缀（匹配 nacos 约定）。
3. nacos 配置清除 Jackson 2 残留（write-dates-as-timestamps / 空 serialization 段）。

## 其他
1. uw-ops-agent 跟随升级 uw-common 1.1.112 + uw-httpclient 2.3.5。
2. uw-ai-center ES bean 循环依赖修复（Rest5ClientBuilderCustomizer 分离到独立 Configuration）。
3. pom 整理：module 内版本上提父 dependencyManagement，springdoc 去变量化，删除冗余 maven.compiler.*。

## ⚠️ 不兼容变更
1. Jackson 3：ObjectMapper→JsonMapper（无参构造移除），@ResponseBody 日期默认 ISO 字符串（原毫秒时间戳）。
2. EnvironmentPostProcessor 包路径 org.springframework.boot.env→org.springframework.boot（Spring Boot 4.0 迁移，旧路径 forRemoval）。
3. center 启动需设环境变量：NACOS_SERVER/NACOS_USERNAME/NACOS_PASSWORD/NACOS_NAMESPACE（IDE run config 或部署环境）。

# 2026.0701.0000版本升级说明
uw-task 新增第三种任务类型 TaskDelayer（延迟任务），与 TaskRunner / TaskCroner 对等。

## uw-task
1. 新增 TaskDelayer 延迟任务类型：基于 Redis zset 多实例竞争 poll（Lua 原子 ZRANGEBYSCORE+ZREM 取出到期任务），替代 classic TTL+DLX 延迟队列（规避 per-message TTL 队头阻塞），执行能力随实例数水平扩展、无 Leader 单点。业务方通过 TaskFactory.delayTask() 投递，配置/限速/重试/告警/统计与 Runner/Croner 完全对称。
2. TaskData 改为手工 KryoSerializable 序列化（refObject 不跨 MQ 传输），消息体更小更快。

## ⚠️ 升级注意
1. TaskData 序列化格式变更，升级前需确保 MQ 队列消费空（旧格式消息新版本无法反序列化，会被静默丢弃）。
2. TaskDelayer 依赖 Redis（zset 承载延迟任务），需确保 uw-task 接入的 Redis 可用。

# 2026.0601.0010版本升级说明
重构 ResponseCode / JsonConfigParam 的 i18n 机制，将样板代码内化到接口，涉及公共接口签名变更。

## uw-common
1. ResponseCode 改为自带 i18n 的双方法模式：`getMessage()` 抽象兜底文案（`@JsonIgnore`），`getLocalizedMessage()` default i18n 出口（`@JsonProperty("message")`，按当前 Locale 解析，缺失回退 `getMessage()`）。
2. `code`/`getCode()` 由接口从枚举名自动派生；`messageSource()` 按 `codePrefix()` 自动推导 basename（`i18n/messages/<点转下划线>`）并缓存，实现类无需手写 `ResourceBundleMessageSource`。
3. 删除 `getFullCode()` 系列与旧 `getLocalizedMessage()` 重载。ResponseData / ResponseCodeUtils 调用方同步迁移。

## uw-common-app
1. JsonConfigParam 精简实现样板：`getParamData()` 为唯一抽象方法，`getType/getValue/getTitle/getRegex` 改为 default 委托 `getParamData()`，`getKey()` 由枚举名自动派生；`ParamData` 载体去掉 `key` 字段（实现类构造器少传一个参数，不再手写 `enumNameToDotCase(name())`）。
2. `desc` 更名为 `title`，采用与 ResponseCode 同构的 i18n 双方法模式：`getTitle()`（`@JsonIgnore`）+ `getLocalizedTitle()`（`@JsonProperty("title")`）；i18n 资源走 `configPrefix()` 推导的 `i18n/config/` 目录。
3. JsonConfigHelper 删除两个 String 重载（`JsonConfigParam` 是接口，Jackson 无法反序列化，原为死代码）。
4. ValidateResponseCode / CommonResponseCode 精简为 `getMessage()` + `codePrefix()`。

## uw-dao / uw-mfa / uw-oauth2-client
DaoResponseCode / MfaResponseCode / OAuth2ClientResponseCode 同步精简为 `getMessage()` + `codePrefix()`。

## uw-auth-center / uw-gateway-center
1. AuthCenterResponseCode 的 codePrefix 由 `auth.center` 调整为 `uw.auth.center`（跟随包名命名），i18n 资源文件 `auth_center*.properties` 同步改名为 `uw_auth_center*.properties`。
2. GatewayCenterResponseCode 的 codePrefix 由 `auth.center` 调整为 `uw.gateway.center`（不再与 AuthCenter 共用响应码空间），新建独立的 `uw_gateway_center*.properties` 资源文件（13 语种）。

## ⚠️ 不兼容变更
1. ResponseCode 实现类：`@Override message()` → `getMessage()`；删除 `getCode()`/`messageSource()` 覆写（已由接口自动派生/加载）。
2. ResponseCode 调用方：`getFullCode()` → `getCode()`；取对外消息改用 `getLocalizedMessage()`（`getMessage()` 现为原始兜底文案，不经 i18n）。
3. JsonConfigParam 实现类：`ParamData` 构造器从 5 参 `(key,type,value,desc,regex)` 改为 4 参 `(type,value,title,regex)`（`key` 由接口派生，`desc`→`title`）；只需提供 `getParamData()`，4 个 getter 由接口 default 委托。
4. 前端：JsonConfigParam 序列化字段 `desc` → `title`。
5. 前端：AuthCenter 响应码 fullCode 前缀 `auth.center.*` → `uw.auth.center.*`（涉及 ops-web / root-web 的 login、password、userInfo 等页面共 58 处 `res.code === 'auth.center.xxx'` 判断，需同步改为 `uw.auth.center.xxx`，否则登录双登/多用户/MFA/密码分支判断会失效）。

# 2026.0601.0009版本升级说明
1. uw-common: 新增StringTools解决大量字符串操作相关问题。
2. uw-common: DateUtils更名DateTools，解决ai经常import报错反复修复的问题。

# 2026.0601.0006版本升级说明
这是一个巨大的版本升级，和2026之前的版本不兼容，需要执行升级脚本script/migrate-202605.py。

## 重大升级

1. DataList / ESDataList → PageList（移至 uw.common.data 包）
2. DataSet → PageRowSet（移至 uw.common.data 包）
3. QueryParam / PageQueryParam 移至 uw.common.dto 包
4. ResponseData / ResponseCode 移至 uw.common.response 包

## DaoFactory / DaoManager 方法重命名

1. queryForSingleValue → queryForValue
2. queryForSingleList → queryForValueList
3. queryForSingleObject → queryForObject
4. queryForDataSet → queryForTable
5. executeCommand → execute

## DaoFactory / DaoManager 新增方法

1. queryForList() 系列（16 个重载），委托调用 list() 方法。queryForList 与 queryForValue / queryForObject / queryForTable 构成完整的 query 系列命名。
2. list() 方法保留不变，与 save / update / delete / load 搭配组成 CRUD 动词系列。

## 其他升级

1. uw-auth-client: authRestTemplate 替换为 authRestClient/authWebClient，适配最新的 Spring 版本
2. uw-common: 新增MoneyUtils货币计算工具类，所有金额以分（long）为单位，避免浮点误差。支持加减乘除、汇率换算、分摊等场景，提供静态方法和链式调用（Chain）两套API。
3. uw-common: 新增ValidateUtils数据校验工具类，覆盖字符串、整数、小数、日期时间、网络地址等通用校验，以及中国身份证、手机号、姓名、统一社会信用代码、车牌号等业务校验。

# 2025.0901.0003版本升级说明

1. 升级springboot: 3.5.6
2. uw-common-app: 新增SchemaValidateHelper，基于@Schema标签进行数据校验。
3. uw-common-app: 优化JsonConfigHelper，使用和SchemaValidateHelper一致的校验逻辑。

# 2025.0901.0003版本升级说明

1. uw-ai: 优化代码。
2. uw-common: 优化JsonUtils代码，增强兼容性。
3. uw-httpclient: 优化json解析代码。

# 2025.0901.0002版本升级说明

1. uw-ai: 优化代码。
2. uw-auth-service: 优化依赖。

# 2025.0901.0001版本升级说明

1. 基础库依赖的统一调整，优化依赖引用。
2. uw-common-app: 新增AppBootstrap，简化引用启动代码。

# 2025.0801.0002版本升级说明

1. uw-ai: 完善RPC功能，支持内部SSE调用。
2. uw-auth-client: 支持WebClient。

# 2025.0801.0001版本升级说明

1. uw-ai: 优化代码。

# 2025.0801.0000版本升级说明

1. spring boot升级到3.5.5。
2. uw-ai: 优化代码。

# 2025.0701.0000版本升级说明

1. uw-common-app: 移除JsonConfigParam中的name字段。
2. uw-common-app: JsonConfigParam.ParamType新增textRich类型，用于存储富文本。

# 2025.0601.0033版本升级说明

1. uw-mfa: MfaDeviceCodeHelper增加对DeviceId的校验错误限制，抑制横向爆破。
2. uw-mfa: MfaTotpHelper增加对于UserId的校验错误限制，抑制横向爆破。
3. uw-mfa: 优化i18n文案输出。

# 2025.0601.0028版本升级说明

1. uw-mfa: Captcha可以通过设置ipLimitWarnTimes:0来直接输出Captcha。
2. uw-mfa: MfaFusionHelper的verifyTotpCode, verifyDeviceCode新增了强制校验Captcha的方法。
3. uw-mfa: 移除了MfaCaptchaHelper, MfaDeviceCodeHelper中未使用的userIp参数。

# 2025.0601.0026版本升级说明

1. uw-auth-service: 优化对swagger的过滤。
2. uw-common-app: 在!debug&!dev环境下，自动屏蔽swagger的访问。
3. 升级springdoc到2.8.9。

# 2025.0601.0025版本升级说明

1. uw-mfa: 白名单IP也进行登录校验检查，增强内网安全性。

# 2025.0601.0023版本升级说明

1. 升级spring boot 3.5.3，解决spring自身问题。

# 2025.0601.0020版本升级说明

1. 升级spring boot 3.5.2，解决spring自身的CVE安全漏洞。
2. uw-logback-es: 优化堆栈过滤效率，优化默认堆栈过滤数据。
3. logback-spring.xml: 建议修改项目中的logback-spring.xml的excludeThrowableKeys参数为"
   java.base,org.spring,jakarta,org.apache,com.mysql,okhttp,com.fasterxml,uw.auth.service.filter"

# 2025.0601.0018版本升级说明

1. uw-common-app: 修复nacos优雅关闭问题，让滚动升级丝滑无比。
2. uw-common-app: 修复loadbalancer双重缓存问题，让滚动升级丝滑无比。
3. uw-task: TaskServiceRegistrar优化。

# 2025.0601.0011版本升级说明

1. uw-log-es: 支持自签名ssl的es服务器，主要适配腾讯云香港ES节点。
2. uw-logback-es: 支持自签名ssl的es服务器，主要适配腾讯云香港ES节点。
3. uw-auth-service: 优化IOException的处理，仅输出warn msg。

# 2025.0601.0009版本升级说明

1. uw-common-app: JsonConfigHelper.ParamType新增TEXT长文本类型，支持多行文本，便于前端正确渲染UI。
2. uw-auth-service: 优化日志不打印的警告信息。
3. 多个项目中针对redis连接参数适配腾讯云配置。

# 2025.0601.0008版本升级说明

1. uw-dao: 修复autoCount优化过程中产生的bug。

# 2025.0601.0006版本升级说明

1. uw-dao: 优化autoCount相关方法，尽量减少数据库count的查询。优化sql执行统计相关代码。
2. uw-common: SystemClock增加了nowDate()方法，优化CPU占用，支持低速模式。
3. uw-ai,uw-auth-service,uw-gateway-client,uw-mydb-client: UriComponentsBuilder.fromUriString 替代 fromHttpUrl
4. uw-auth-service: 优化IpWebUtils.getIp()方法，返回正确的IP地址。
5. 所有模块针对SystemClock的优化。

# 2025.0601.0002版本升级说明

1. knife4j由于兼容性问题不再使用，项目已经装死两年，直接替换为springdoc，目测速度明显提升。
2. uw-common: DateUtils新增minutesDiff,hoursDiff,daysDiff,weeksDiff,monthsDiff,yearsDiff方法。

# 2025.0601.0001版本升级说明

1. 升级到spring boot 3.5.0 & spring cloud 2025.0.0
2. uw-cache: GlobalCache,GlobalCounter,GlobalHashSet,GlobalLocker,GlobalSortedSet 新增通过key前缀获取key列表功能。
3. uw-cache: 优化FusionCounter相关功能，修复了数据库回写逻辑。
4. uw-cache: 优化FusionCache相关功能，增加了keys相关方法。
5. uw-httpclient: 适配spring boot 3.5.0

# 2025.0501.1028版本升级说明

1. uw-common: DateTools 新增stringToDate()新增自动高效解析时间戳格式。
2. uw-log-es: 移除重复的@PreDestory指令。
3. uw-log-back: 增强JMXBean功能。

# 2025.0501.1026版本升级说明

1. uw-common: DateUtils新增stringToDate()新增自动高效解析日期格式的方法，可以自动识别日期格式。
2. uw-common: JsonUtils针对日期格式进行处理，使用默认时区，可以自动解析日期格式。
3. uw-common-app: 优化spring mvc的RequestParam和Json对于多种日期格式的适配处理。
4. uw-dao: DataUpdateInfo变更对象由Pair更换为UpdateInfo，解决初始值为null导致的异常。
5. uw-httpclient: 更新了ObjectMapper的初始化参数，和JsonUtils同步。
6. uw-log-es: 优化批量插入后的逻辑，增加在状态码200但逻辑报错情况下的错误日志。
7. uw-logback-es: 优化日期格式的处理，默认使用ISO8601格式。

# 2025.0501.1025版本升级说明

1. uw-auth-service: 将默认受保护路径修改为全局匹配，全面接管权限控制。
2. uw-auth-service: 重构权限验证流程，支持无权限模式。
3. uw-auth-service: 优化权限异常处理，支持抛出自定义错误信息。

# 2025.0501.1022版本升级说明

1. spring boot升级到3.3.12。
2. uw-dao: 优化DataEntity结构化变更信息。优化DataEntity代码量，增强执行性能。本次升级需要重新生成Entity代码！
3. uw-dao: 优化底层反射调用，提升性能。
4. uw-common: 优化JsonUtils对日期的处理，默认显示为ISO8601格式。
5. uw-common-app: 优化SysDataHistoryHelper，优化异常处理。

# 2025.0501.1016版本升级说明

1. uw-cache: FusionCache.Config新增autoNotifyInvalidate参数，用于优化控制数据更新通知。

# 2025.0501.1015版本升级说明

1. uw-cache: FusionCache优化加载数据成功之后，会自动发送一条invalidate通知，同步数据到整个集群中。

# 2025.0501.1012版本升级说明

1. uw-log-es: 新增了对分组聚合的若干工具方法。
2. uw-common: JsonUtils新增了convert方法，用于将map转换为vo对象。

# 2025.0501.1011版本升级说明

1. uw-log-es: 完善新版es对于多种复杂聚合类型的查询支持。

# 2025.0501.1010版本升级说明

1. uw-auth-service: 修正特定情况下，当一级菜单下没有权限的时候，需要过滤一级菜单的情况。

# 2025.0501.1009版本升级说明

1. uw-auth-service: 修正一级菜单扫描的bug，对权限列表进行与排序。

# 2025.0501.1008版本升级说明

1. uw-dao: 优化QueryParam的排序功能，添加了 CLEAR_SORT 方法，用于清除排序条件。

# 2025.0501.1005版本升级说明

1. uw-auth-service: AuthServiceFilter中过滤器异常增加堆栈输出，并完善报错信息。

# 2025.0501.1003版本升级说明

1. uw-auth-service: 新增 getSaasIdByHost 方法，用于根据 saasHost 获取 saasId。游客前端可以不强行指定saasId了。

# 2025.0501.1002版本升级说明

1. uw-auth-service: 优化权限上报机制，当菜单下无权限的时候，自动屏蔽该菜单。

# 2025.0501.1001版本升级说明

1. uw-task: 优化队列参数Enum，优化TaskData.builder()参数，简化配置项。
2. uw-httpclient: http异常抛出HttpRequestException, HttpRequestException继承TaskPartnerException。
3. uw-log-es: 日志基类完善swagger注释。

# 2025.0501.1000版本升级说明

1. uw-gateway-client: 新增uw-gateway-client模块，将原uw-auth-service中的限速控制接口迁移到uw-gateway-client中。
2. 升级spring boot 3.3.11。

# 2025.0330.1053版本升级说明

1. uw-dao: QueryParam的排序优化，支持多字段排序。新增ADD_SORT方法一次性设定排序字段和排序方法，并支持多次调用。
2. uw-common: ResponseData的warn/error/fatal方法，新增单独返回数据信息的方法。

# 2025.0330.1051版本升级说明

1. uw-dao: 优化update操作，增加实体加载标志。此功能升级需要重新生成Entity代码。
2. uw-dao: save和update之后的对象，将会清除更新标记。
3. uw-auth-service: 将UserType.ANYONE修改为UserType.ANY，并作为默认值。
4. uw-auth-service: ServiceRpc方法中的getUser改为loadUser，getUserList改为listUser，getUserGroupList改为listUserGroup。
5. uw-mfa: 增加了对IP限制类型的列表获取功能。
6. uw-common-app: 删除部分AuthIdStateQueryParam和IdStateQueryParam的构造器，避免混淆。

# 2025.0330.1038版本升级说明

1. uw-dao: QueryParam的SET_COND_SQL可以支持多次调用。
2. uw-dao: DataSet字段索引从0开始(之前从1开始)，需要特别注意，并检查所有相关代码。
3. uw-auth-service: 优化GlobalExceptionAdvice的异常处理，新增对UserIp和RequestMethod的输出，方便定位错误。

# 2025.0330.1037版本升级说明

1. uw-common-app:
   ResponseData完善了链式函数调用语法，包括onSuccess,onNotSuccess,onError,onNotError,onWarn,onFatal，新增传入类型Runnable，减少命名负担。
2. uw-common-app: ResponseData增加了map函数，支持将ResponseData转换为特定类型返回。
3. uw-common-app: QueryParam(IdQueryParam,IdStateQueryParam...)的Id参数类型由long修改为Serializable，方便传递更多数据类型。
4. uw-dao: DaoManager对于DATA_NOT_FOUND_WARN类型的错误，返回ResponseData的state为warn。
5. uw-dao: DaoManager对于PageList,DataSet,effectedNum的返回类型，在isNotSuccess的情况下data返回默认空数值或0/-1，减少不必要的判空。
6. uw-dao: DaoManager对于异常报错的输出，将针对生产环境(prod/stab)优化，自动屏蔽sql输出信息。
7. uw-dao: PageList新增stream()方法，允许使用stream()方法进行数据流处理。
8. uw-dao: DataSet新增了map方法，支持转换为vo类型。
9. uw-auth-service: 异常情况下，完善错误码和错误信息输出，同时输出RequestPath，便于定位错误。

# 2025.0330.1031版本升级说明

1. 谨慎升级！！！升级本版本需要重新生成代码！！！
2. 优化DataEntity对象，增加了ENTITY_TABLE(),ENTITY_NAME(),ENTITY_ID()直接获取表名，实体名，id。
3. 优化了SysDataHistoryHelper，简化代码。

# 2025.0330.1030版本升级说明

优化GlobalResponseAdvice，GlobalExceptionAdvice的异常情况处理。

# 2025.0330.1026版本升级说明

1. 优化操作日志中记录http请求字符集问题。
2. 在AuthServiceHelper中增加logSysInfo，用于记录系统操作，比如回调中操作库表结构。
3. 强化uw-common-app中对于通用queryParam优化，强化支持IdQueryParam和IdStateQueryParam，并可以用过SET_COND_PARAM链式调用增强额外条件。

# 2025.0330.1025版本升级说明

1. 修正特定情况下ipv6地址判定问题导致ip匹配失效。

# 2025.0330.1023版本升级说明

1. 修正密码复杂度过于严格的问题。
2. uw-mfa发送验证码默认为6位。
3. 修正http状态498输出问题。

# 2025.0330.1022版本升级说明

1. 移除了uw-auth-service的authBasePackage配置项，改用spring扫描。

# 2025.0330.1019版本升级说明

1. 降低totp加密算法级别，以自动适应免费客户端。
2. 通过自动适配权限，解决部分菜单不显示问题。

# 2025.0330.1018版本升级说明

本版本是一个较大升级，需要同步升级包括uw-auth-center和uw-gateway。

## 安全升级：

1. 全面支持IPV6校验，数据库中对IP记录的字段推荐为varchar(50)。
2. 全面支持MFA，包括手机、邮件验证码，TOTP认证。
3. 密码策略管理，可针对用户类型设定不同的密码策略。可设置密码重置策略，过期策略，复杂性策略，token生命周期等。
4. MscPermDeclare默认值策略优化，用户类型默认为ANYONE,校验类型默认为USER，日志默认不记录。
5. token类型增加TEMP_TOKEN，PAID_TOKEN,SUDO_TOKEN，提升更多场景应用的可能。

## 功能改进

1. uw-dao新增DaoManager，通过ResponseData统一返回结果集和错误信息，结合onSuccess/onError的lambda简化异常管理。后期建议全部迁移到DaoManager。
2. 底层支持i18n，通过ResponseCode结合ResponseData和AI生成技术，支持从enum到i18n多语言资源文件自动生成。
3. JsonConfigHelper类库组合，统一了数据库中json配置文件格式，支持前后端协同的动态强类型配置管理。后期建议AIS也升级过来。

## 升级注意点

1. 原有的uw-app-common组件更名为uw-common-app，对应的包名从uw.app.common变更为uw.common.app。
2. uw-common-app的StateCommon枚举更名为CommonState。
3. UserType.ANONYMOUS变更为UserType.ANYONE，并作为默认值，表示任意用户类型。
4. SysCritLog的refType,refId变更为bizType,bizId。
5. uw-dao的batchSave()方法变更为save()。
6. ResponseData的prototype()方法变更为raw()。
7. auth-client中的注入的bean:tokenRestTemplate变更为authRestTemplate。
8. QueryParam的EXT_WHERE_SQL=>EXT_COND_SQL，ADD_EXT_PARAM=>ADD_EXT_COND，新增ADD_EXT_COND_PARAM用于直接参数赋值。