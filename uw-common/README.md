# uw-common

uw-common 通用组件库。提供响应封装、分页容器、日期/货币/校验/加密/序列化、常量/枚举/响应码、JSON 配置管理、Schema 校验等基础工具，是所有 uw 服务的底层依赖。

## Maven 引入

```xml
<dependency>
    <groupId>pub.xili</groupId>
    <artifactId>uw-common</artifactId>
    <version>${uw-common.version}</version>
</dependency>
```

## 目录

- [包结构](#包结构)
- [response 包 — 响应封装](#response-包--响应封装)
- [data 包 — 数据容器](#data-包--数据容器)
- [dto 包 — 查询参数](#dto-包--查询参数)
- [util 包 — 工具类](#util-包--工具类)
- [StringTools — 字符串处理](#stringtools--字符串处理)

## 包结构

```
uw.common
├── response/   # ResponseData / ResponseCode 响应封装与状态码
├── data/       # PageList / PageRowSet / KryoData 数据容器
├── dto/        # QueryParam / PageQueryParam 查询参数基类
├── annotation/ # MaskData / MaskType 序列化掩码标记
├── jackson/    # DateJacksonModule / MaskJacksonModule 挂在 JsonUtils 与 Spring JsonMapper 上的 Jackson 模块
├── constant/   # CommonConstants / CommonState / CommonResponseCode / ValidateResponseCode（从 uw-common-app 迁入）
├── vo/         # JsonConfigBox / JsonConfigParam / ValidateResult（从 uw-common-app 迁入）
├── helper/     # JsonConfigHelper / SchemaValidateHelper / QueryParamHelper（从 uw-common-app 迁入）
└── util/       # 20+ 工具类（详见下文）
```

---

## response 包 — 响应封装

### ResponseData

基于泛型的统一响应对象。全项目所有接口（前端返回、服务间调用）都用它封装，避免分散的异常处理。

**封装结构**：

| 字段 | 类型 | 说明 |
|------|------|------|
| time | long | 时间戳（优化后的静态构造方法已去除 time 返回） |
| state | String | 响应状态（SUCCESS / WARN / ERROR / FATAL） |
| code | String | 响应状态码 |
| msg | String | 响应消息 |
| data | T | 响应数据（泛型） |
| type | String | 响应数据类型（注意：不能正确处理嵌套泛型，仅返回集合类型） |

**四类状态**：

| 状态 | 含义 | 是否有数据 |
|------|------|-----------|
| SUCCESS | 成功 | 有 |
| WARN | 警告 | 有（有警告但仍有数据返回） |
| ERROR | 错误 | 一般无 |
| FATAL | 严重失败 | 无 |

**构造方法**（静态）：

- 基于状态：`success(data)` / `warnCode(code)` / `errorCode(code)` / `fatalCode(code)`
- 系列方法：`xxx()` / `xxxCode()` / `xxxMsg()`
- ⚠️ **泛型陷阱**：`warn("CODE","msg")` 会被推断成 `warn(T t, String code)` 导致 "CODE" 变成 data。**正确写法是 `warnCode("CODE","msg")`**。

**状态判断**：`isSuccess()` / `isNotSuccess()` / `isWarn()` / `isError()` / `isFatal()` / `isNotError()`

**链式回调**（`onSuccess` / `onWarn` / `onError` / `onFatal` / `onNotSuccess` / `onNotError`，每个有 Function/Consumer/Runnable 三种重载）：

```java
// Consumer 版：成功后做副作用（缓存失效等），返回自身
return dao.save(user).onSuccess(saved -> FusionCache.invalidate(User.class, saved.getId()));

// Function 版：成功后转换，返回新的 ResponseData<R>
return dao.queryForObject(Product.class, param)
    .onSuccess(product -> {           // 加载 → 修改 → 更新
        product.setState(1);
        return dao.update(product);    // 返回 update 的 ResponseData<Integer>
    });
```

**性能优化**：高并发场景下，系统提供了静态实例 `SUCCESS` / `WARN` / `ERROR` / `FATAL` 可直接复用，减少对象创建开销。优化后的构造方法已**去除 time 字段返回**。

**特别用法**：
- `row()` — 返回未泛型化的原始实例，适合返回错误/警告响应。
- `toString()` — 直接返回 JSON 序列化字符串。
- `map(Function)` — 将整个 ResponseData 转为任意类型。

### ResponseCode

响应状态码统一接口。业务枚举实现此接口，实现类型安全的响应码管理（替代硬编码字符串）。

```java
public enum BizResponseCode implements ResponseCode {
    USER_NOT_FOUND("用户不存在");
    private final String code;
    private final String message;
    BizResponseCode(String message) {
        this.code = EnumUtils.enumNameToDotCase(this.name());  // user.not.found
        this.message = message;
    }
    @Override public String getCode() { return code; }
    @Override public String getMessage() { return message; }
}
```

> 配套工具 `ResponseCodeUtils.toProperties(Class)` 可将枚举导出为 i18n 资源文件。

---

## data 包 — 数据容器

### PageList\<T\>

分页列表容器，组合分页信息与泛型列表数据，实现 `Iterable<T>`。

```java
PageList<User> users = dao.list(User.class, param).getData();
// 字段：startIndex / resultNum / size / sizeAll / page / pageCount / list
// 方法：get(i) / getFirst() / getLast() / size() / sizeAll() / isEmpty() / stream() / for-each
```

> JSON 序列化仅输出分页字段 + list，`@JsonIgnore` 的 getter 不输出。

### PageRowSet

行列结构的二维分页数据容器，支持游标遍历和按列名/索引取值（不依赖 `java.sql`，由 DAO 层从 ResultSet 转换）。

```java
PageRowSet rs = dao.listRowSet(...).getData();
while (rs.next()) {
    long id = rs.getLong("id");
    String name = rs.getString("user_name");
}
// 转 PageList：rs.map(row -> new UserVO(...))
```

### KryoData

Kryo 手工序列化数据接口。数据类自身负责通过 `Output/Input` 原语方法逐字段读写，配合 `KryoUtils.serializeData/deserializeData` 使用。适合作为「数据契约」的高性能序列化场景。

---

## dto 包 — 查询参数

### QueryParam\<P\>

查询参数基类。定义排序方向（不排序/正序/倒序）、like 最小长度（少于则转为 `=` 查询）等通用查询语义。

### PageQueryParam

分页查询参数，继承 QueryParam。定义分页模式（仅统计分页 / 仅返回数据 / 同时返回）、当前页码、每页大小等。

---

## util 包 — 工具类

### MoneyUtils — 货币计算

所有金额以 **分（long）** 为单位，避免浮点误差。溢出或除零抛 `ArithmeticException`。提供静态方法和链式调用（Chain）。

```java
// 静态方法
long fee = MoneyUtils.add(100, 200);                    // 300
long total = MoneyUtils.multiplyBps(10000, 850);        // 8500（85折）
long[] parts = MoneyUtils.allocate(100, new long[]{3,3,4}); // 按比例分摊，尾差兜底
String yuan = MoneyUtils.toYuan(19900);                 // "199.00"
String cn = MoneyUtils.toChinese(25550);                // "贰佰伍拾伍元伍角整"

// 链式
long r = MoneyUtils.of(10000).multiply(3).multiplyRate("0.85").add(500).cent();  // 25550
```

### ValidateUtils — 数据校验

所有方法返回 `boolean`，不抛异常，null 统一返回 false。中国特有方法以 `China` 前缀命名。

| 类别 | 方法 |
|------|------|
| 字符串 | `isNotEmpty` / `isNotBlank` / `isLengthInRange` / `isDigits` / `isLetters` / `isAlphanumeric` / `isStrongPassword` |
| 数值 | `isInteger` / `isPositiveInteger` / `isNonNegativeInteger` / `isDecimal` / `isDecimalWithScale` / `isInRange` |
| 日期时间 | `isDate` / `isTime` / `isDateTime`（含闰年校验、严格解析） |
| 网络 | `isEmail` / `isUrl` / `isIpv4` / `isIpv6` / `isIp`（IPv4 或 IPv6） |
| 中国业务 | `isChinaMobile` / `isChinaIdCard` / `isChinaName` / `isChinaUscc` / `isChinaPlateNo` |

### MaskUtils — 数据脱敏

对敏感信息做掩码处理。null 输入返回 null，不抛异常。所有方法统一 `mask` 前缀。

| 类别 | 方法 | 示例 |
|------|------|------|
| 通用（固定掩码） | `mask(input, pre, suf, maskStr)` / `maskSecret(secret)` | 凭证/密钥（不泄漏长度） |
| 口令 | `maskPassword(password)` | 固定输出 `**********`（十个星号），不看长度；空值返回 null |
| 通用（按原长填星） | `maskByLength(input, pre, suf)` | `13812345678 → 138****5678` |
| 个人信息 | `maskCnMobile` / `maskTelephone` / `maskCnIdCard` / `maskPassport` / `maskCnName` / `maskBankCard` / `maskEmail` | 手机/座机/身份证/护照/姓名/银行卡/邮箱 |
| 机构资产 | `maskCnUscc` / `maskCnTaxNo` / `maskCnPlateNo` / `maskAddress` | 信用代码/税号/车牌/地址 |
| 设备社交 | `maskImei` / `maskWechatId` / `maskIpv4` | IMEI/微信号/IP |

判断一个值是不是某类型掩码后的输出（修改接口用）：`isMask(type, value)`，通用类型用 `isMask(type, value, keepPrefix, keepSuffix)`。

```java
MaskUtils.isMask(MaskType.PASSWORD, "**********");       // true，整个是星号
MaskUtils.isMask(MaskType.PASSWORD, "a*");              // false
MaskUtils.isMask(MaskType.CN_MOBILE, "138****5678");    // true，3 位 + 恰好 4 个星号 + 4 位
MaskUtils.isMask(MaskType.CN_MOBILE, "138****567");     // false，只有 10 位
MaskUtils.isMask(MaskType.CN_MOBILE, "138*****678");    // false，5 个星号
MaskUtils.isMask(MaskType.SECRET, "138****5678");       // false，不是凭证的掩码形状
```

只看形状，不校验原值。一个值要同时满足三条才算该类型的掩码：总长度是该类型的；星号只出现在被掩区间且个数正好；头尾保留位里没有星号。各类型的形状：

| 类型 | 头部 | 星号 | 尾部 |
|------|------|------|------|
| `PASSWORD` | — | 整个是星号 | — |
| `CN_MOBILE` | 3 | 恰好 4 | 4 |
| `CN_ID_CARD` | 6 | 恰好 8 | 4 |
| `CN_USCC` | 4 | 恰好 10 | 4 |
| `TAX_NO` | 4 | 7 / 9 / 10 / 12（总长 15 / 17 / 18 / 20） | 4 |
| `IMEI` | 6 | 恰好 7 | 2 |
| `CN_PLATE_NO` | 3 | 至少 2 | 2 |
| `BANK_CARD` | 4 | 8 到 11 | 4 |
| `TELEPHONE` | 4 | 至少 1 | 2 |
| `PASSPORT` | 2 | 至少 1 | 2 |
| `WECHAT_ID` | 1 | 至少 1 | 1 |
| `CN_NAME` | 1 | 至少 1 | — |
| `ADDRESS` | 6 | 至少 1 | — |
| `SECRET` | 4 | 恰好 4 | 4 |
| `EMAIL` | `@` 前后各一段的首位 | 至少 1，`@` 前一段、顶级域名前一段各一串 | 两段的末位；更前面的子域与顶级域名原样 |
| `IPV4` | 前两段 | 后两段各 1 个 | — |
| `CUSTOM_FIXED(p, q)` | p | 恰好 4 | q |
| `CUSTOM_STARS(p, q)` | p | 至少 1 | q |

`****` 是各类型在原值太短时的整体输出，对哪个类型都算掩码。`null`、空串、空白返回 false，首尾空白先去掉再判。

星号个数与总长度是按标准数据显式写在这里的（掩码方法本身不校验输入），`MaskUtilsTest` 把每个类型的规则与掩码方法的输出逐个对照。

### @MaskData — 序列化掩码

口令等敏感字符串属性打 `@MaskData`，经 Jackson 序列化自动输出掩码；`JsonUtils` 与 Spring 容器的 JsonMapper（uw-common-app）都已挂上，没打注解、没登记按名规则时行为不变。

```java
import static uw.common.annotation.MaskType.*;

@MaskData                                              // 口令：固定 **********，缺省类型，等于 @MaskData(PASSWORD)
private String password;

@MaskData(CN_MOBILE)                                 // 每个类型对应 MaskUtils 的一个方法
private String mobile;

@MaskData(value = CUSTOM_FIXED, keepPrefix = 2, keepSuffix = 3)
private String token;

@MaskData(enabled = false)                             // 名字像口令但不是
private String secretTips;
```

- **出**：只对 String 生效；值为 null 输出 null；属性自己带 `@JsonSerialize` 时以它为准，模块不处理并记警告。字段在 JSON 里改了名，按名规则仍按原字段名匹配。
- **进**：模块不管入口，提交什么值就是什么值（掩码、空值都不改）。修改接口按固定写法识别回传的掩码：
  ```java
  if (StringUtils.isNotBlank(pass) && !MaskUtils.isMask(MaskType.PASSWORD, pass)) {
      db.setPass(pass);
  }
  ```
- **uw-dao 兜底**：带 `@MaskData`（或字段名命中按名规则）的列，值是掩码时 `update` 不写这一列并记告警，`save` 直接报错；口令列的值是空白时 `update` 同样不写。值为 null 不拦（null 是代码明确设置的，如停用账号时清空口令）。漏写了上面的判断也不会把掩码存进库。手写 SQL 不在兜底之内。
  - `save`（单条与批量）只拒掩码值，报错 `masked value can not be inserted`；空白口令不拦，新建时口令是否必填由业务校验。
  - `update` 时待更新的列全是掩码或空白口令，一个字段都不用写：不发 SQL、返回 0，与“没有字段变更”一样对外是 `DATA_NOT_FOUND_WARN`。原因看 uw-dao 的告警 `masked value not updated`。
- **按名规则**默认没有。各中心在启动最早处登记：`MaskJacksonModule.registerNameRules(Map.of("pass", MaskType.PASSWORD, "pwd", MaskType.PASSWORD, "secret", MaskType.PASSWORD, "cookie", MaskType.PASSWORD))`，之后字段名（不分大小写）含词干的字符串属性自动掩码，`@MaskData(enabled = false)` 可豁免。登记必须早于该序列化器第一次序列化这些类型（按类型缓存，之后不再判定）：放在启动类的静态块里，放进 `@Bean` / `@PostConstruct` 不算数。
- **按名规则管得很宽**，登记前想清楚：它对 `JsonUtils` 与 Spring JsonMapper 的<b>所有</b>序列化出口生效，不限带注解的类——`JsonUtils.toString` / `toBytes` / `valueToTree` / `convertValue`，接口响应，全都在内。只登记完整的口令词干（`pass` / `pwd` / `secret` / `cookie`），不要登记 `key` / `token` / `auth` 这类常见后缀：登记 `key` 之后，发给 agent 的 `key`、各种 `configKey` / `nodeKey` / `objectKey` 都会变成 `****`。
- 规则按<b>字段名</b>匹配，私有字段加 getter 的普通 bean 也一样，uw-dao 写库兜底用的是同一个字段名。
- 不开按名规则的中心，用单测守住：扫描本中心实体，名字含口令词干的字符串字段必须带 `@MaskData`。
- 管不到的地方：过滤器缓存的原始请求字节（操作日志请求体）、自己 `new` 出来没挂模块的 JsonMapper（如 RPC 客户端的转换器）。
- **不能往返**：带注解或命中规则的对象经 JSON 序列化再解析回来，口令是掩码串，不是真值。要把真值转成 JSON 存起来再读回的地方，用没挂掩码模块的 `JsonUtils.getRawJsonMapper()`。

### SystemClock — 高性能系统时钟

动态自适应时钟。调用频率低时直接读系统时钟，频率高时（>10/ms）自动切换为定时器刷新的缓存值。**`createDate` / `modifyDate` 赋值一律用 `SystemClock.nowDate()`**，不要用 `new Date()` 或 `System.currentTimeMillis()`。

| 方法 | 说明 |
|------|------|
| `now()` | 当前时间戳（毫秒），高频场景比 `System.currentTimeMillis` 快约 40 倍 |
| `nowDate()` | 当前 Date |
| `elapsedMillis(start)` / `elapsedMillis(start, end)` | 耗时计算 |

### SnowflakeIdGenerator — 分布式雪花 ID

基于 Snowflake 的全局唯一 ID 生成器（时间戳 + 机器ID + 序列号）。machineId 按优先级解析：环境变量 `MACHINE_ID` → HOSTNAME 稳定 hash → UUID 随机降级。

```java
long id = SnowflakeIdGenerator.getInstance().generateId();
```

### LimitedVirtualThreadExecutor — 限流虚拟线程执行器

背压限制虚拟线程执行器，基于虚拟线程（`Thread.ofVirtual`）+ `Semaphore` 限制最大并发数。两种模式：

| 模式 | queueCapacity | 行为 |
|------|---------------|------|
| 快速模式 | = 0 | 无队列缓冲，并发满直接走 `RejectedPolicy` |
| 队列模式 | > 0 | 有界无锁队列（`MpmcArrayQueue`）缓冲；并发满先入队，队列满才走 `RejectedPolicy` |

队列模式下 worker 跑**接力循环**：完成当前 task 后非阻塞 `poll` 队列取下一个（有则继续、不释放许可，消除空窗；无则释放退出）。worker 退出与 submit 入队时均有扫尾补偿，保证"入队成功 ⇒ 必有 worker 最终消费"，避免关闭时孤儿任务静默丢失。

虚拟线程以 `threadNamePrefix + 序号` 命名（如 "my-task-0"），便于 JMC/JFR/线程堆栈区分；前缀建议以分隔符结尾。

**构造**：

| 构造 | 模式 | 默认策略 |
|------|------|---------|
| `(threadNamePrefix, maxConcurrency)` | 快速 | `BlockPolicy` |
| `(threadNamePrefix, maxConcurrency, RejectedPolicy)` | 快速 | 指定 |
| `(threadNamePrefix, maxConcurrency, queueCapacity)` | >0 队列 / =0 快速 | 队列 `FailFastPolicy` / 快速 `BlockPolicy` |
| `(threadNamePrefix, maxConcurrency, queueCapacity, RejectedPolicy)` | 全参 | 指定（null→`BlockPolicy`） |

**方法**：

| 方法 | 说明 |
|------|------|
| `submit(Runnable)` | 提交任务（已关闭抛 `IllegalStateException`） |
| `shutdown()` | 优雅关闭：不再接受新任务，已提交（含队列）执行完毕 |
| `shutdownNow()` | 立即关闭：中断运行中任务，返回未执行任务 `List<Runnable>` |
| `awaitTermination(long, TimeUnit)` | 等待所有任务完成或超时 |
| `getActiveCount()` | 正在执行的任务数（近似，任务执行口径） |
| `getIdleCount()` | 空闲并发槽位数（`availablePermits`，可立即 `startWorker` 不进队列/不被拒的新任务数） |
| `getMaximumPoolSize()` | 最大并发数（= Semaphore 许可数） |
| `getQueueCapacity()` / `getQueueSize()` | 队列容量 / 队列待执行任务数（快速模式均 0） |
| `getRejectedCount()` | 累计被拒绝任务数 |

> `getActiveCount()`（任务执行口径）只数已进入 `run()` 的 worker，不含「已持许可但虚拟线程未 mount 进 `run()`」及接力 poll 间隙的 worker。**勿用 `getMaximumPoolSize() - getActiveCount()` 估算空闲**（会高估），查可立即占用的并发槽位用 `getIdleCount()`，观察实际执行负载用 `getActiveCount()`。

**调用策略**（`RejectedPolicy`，对齐 JDK `RejectedExecutionHandler`）：`BlockPolicy`（阻塞等待，队列模式默认——提交线程阻塞做自然反压，不拒绝不丢任务）/ `CallerRunsPolicy`（调用者执行，快速模式默认）/ `FailFastPolicy`（抛 `RejectedExecutionException`）/ `DiscardPolicy`（静默丢弃）。

```java
// 队列模式：并发 100、队列 1000，队列满则阻塞提交线程（BlockPolicy，自然反压）
LimitedVirtualThreadExecutor executor = new LimitedVirtualThreadExecutor("my-task-", 100, 1000);
executor.submit(() -> doSomething());
executor.shutdown();
executor.awaitTermination(5, TimeUnit.SECONDS);

// 快速模式 + 丢弃策略（异步更新，丢了无所谓）
LimitedVirtualThreadExecutor updateExecutor =
    new LimitedVirtualThreadExecutor("update-", 20, new LimitedVirtualThreadExecutor.DiscardPolicy());
```

> `shutdownNow()` 返回的 `List<Runnable>` 含队列未执行任务，可遍历回收（如写回 Redis zset）。

### DateTools — 日期工具

提供丰富日期格式常量（`DATE_TIME` / `DATE` / `TIME` / `DATE_SIMPLE` 等）与日期运算。

| 类别 | 方法 |
|------|------|
| 格式化/解析 | `dateToString(date, format)` / `stringToDate(str, format)` |
| 偏移 | `offsetDay` / `offsetMonth` / `offsetYear` / `offsetHour` / `offsetMinute` / `offsetSecond` |
| 差值 | `daysDiff` / `hoursDiff` / `minutesDiff` / `monthsDiff` / `yearsDiff` |
| 区间 | `beginOfToday` / `endOfToday` / `beginOfMonth` / `beginOfYear` / `beginOfYesterday` 等 |
| 转换 | `dateToLocalDate` / `localDateToDate` / `dayOfMonth` / `dayOfWeek` |

> ⚠️ 方法名是 `dateToString` / `stringToDate` / `offsetDay` / `beginOfToday`，不是 `format` / `parse` / `addDays` / `getDayStart`。

### JsonUtils — JSON 工具

基于 Jackson，封装常见操作，解析失败抛 `RuntimeException`（无需 try-catch）。

| 方法 | 说明 |
|------|------|
| `toString(Object)` / `toBytes(Object)` | 序列化为 JSON 字符串 / 字节数组 |
| `parse(String, Class<T>)` | 反序列化 |
| `parse(String, TypeReference<T>)` / `parse(String, JavaType)` | 泛型反序列化（如 `List<User>`） |
| `convert(Object, Class<T>)` | 对象类型转换（如 Map → POJO） |
| `write(Object, OutputStream)` | 序列化到流 |
| `getJsonMapper()` | 获取底层 JsonMapper（Jackson 3），挂了掩码模块，序列化会掩码 |
| `getRawJsonMapper()` | 同样配置但不挂掩码模块的 JsonMapper，给“真值转 JSON 再读回”的调用方用 |
### KryoUtils — Kryo 序列化

高性能二进制序列化，三种方式：整对象反射（`serialize(Object)`）、lambda 手工（`serialize(Consumer)`）、KryoData 接口式（`serializeData/deserializeData`）。

> ⚠️ Kryo 反序列化要求**具体实现类**，不能用接口类型（List/Map/Set 要用 ArrayList/LinkedHashMap/HashSet）。

> ⚠️ **异常处理约定**
>
> `KryoUtils` 的所有方法**不吞异常**：反序列化失败（字段错位、类型不符、数据损坏，如旧协议残留）时直接抛 `KryoException` / `KryoBufferUnderflowException`，由调用方决定如何处理。
>
> 调用建议：
> - 面向外部边界的接口（Controller / RPC）应 catch 此类异常并用固定文案响应，不要把异常 message 原样回传，避免暴露底层序列化实现细节。
> - 缓存 / MQ 等批量读取场景建议逐条 catch 跳过脏数据，避免单条损坏拖垮整个批量结果。
>
> 参考实现：`MscTokenService.verifyAuthToken` / `loadAuthTokenData` 的兜底处理。

### 加密签名类

| 类 | 核心方法 | 说明 |
|----|---------|------|
| `AESUtils` | `generateKey(keySize)` / `encryptString(key, data)` / `decryptString(key, enc)` | AES 对称加密，推荐自动 IV 版本（密文自带 IV） |
| `BizAESBox` | `getInstance(configPath)` / `encrypt(data)` / `decrypt(enc)` / `genAesConfig()` | 业务 AES 盒子，配置文件管理密钥向量，加密结果一致 |
| `RSAUtils` | `genKeyPair(keySize)` / `encrypt` / `decrypt` / `sign` / `checkSign` | RSA 非对称加密签名 |
| `DigestUtils` | `sign(msg, Algorithm)` / `signHex(msg, Algorithm)` / `bytesToHex(bytes)` | 摘要签名，`Algorithm` 枚举：MD5/SHA(SHA-1)/SHA_256/SHA_384/SHA_512/SHA3_256/SHA3_512 |
| `HmacUtils` | `sign(message, secret)` / `verify(message, secret, signature)` | HMAC-SHA256 签名验证 |

### 其他工具类

| 类 | 核心方法 | 用途 |
|----|---------|------|
| `StringTools` | 见 [下文 StringTools 章节](#stringtools--字符串处理) | 数组/集合与字符串互转、命名风格转换、相似度、转义、随机串等综合字符串工具 |
| `BitConfigUtils` | `isOn(config, bit)` / `on(config, bits)` / `off(config, bit)` / `countOn(config)` | 位运算开关（int 32 位 / long 64 位） |
| `ByteArrayUtils` | `intToByteArray` / `byteArrayToInt` / `hexToByteArray` / `byteArrayToString` 等大小端转换 | 数值 ↔ 字节数组转换，底层协议开发 |
| `IpMatchUtils` | `sortList(ipList)` / `matches(sortedList, ip)` / `parseInetAddress(ip)` | IP 段匹配（先排序再二分查找） |
| `NumCodeUtils` | `confuseNum(num)` / `clarifyNum(enc)` | 数字编码混淆 |
| `EnumUtils` | `getEnumMap(basePackage)` / `enumNameToDotCase` / `enumNameToHyphenCase` / `enumNameToCamelCase` | 枚举转换（名称转点号/连字符/驼峰） |
| `ChineseUtils` | `convertToPinyin` / `getShortPinyin` / `similarDegree` / `lcsSimilarDegree` / `toSBC` / `toDBC` | 拼音、相似度（0~10000）、全半角转换（toSBC/toDBC 委托 StringTools） |
| `CurrencyUtils` | `getCurrency(code)` / `getAvailableCurrencies()` / `CURRENCY_DEFAULT`(CNY) | 币种工具 |
| `ExceptionUtils` | `exceptionToString(Throwable)` | 过滤框架堆栈的异常格式化 |
| `ResponseCodeUtils` | `toProperties(Class)` / `toPropertyString(Class)` | ResponseCode 枚举导出为 i18n Properties |

### StringTools — 字符串处理

通用字符串工具，聚焦「数组/集合 ⇄ 字符串互转」「命名风格转换」「相似度」「转义」「随机串」五类高频场景。所有方法空安全（null 不抛 NPE）。校验用 `ValidateUtils`、脱敏用 `MaskUtils`，本类不重复实现。

| 类别 | 方法 | 说明 |
|------|------|------|
| **Join** | `join(long[]/int[]/String[]/Collection, [sep])` | 数组/集合拼接为字符串，null/空返回 `""`，元素 null 跳过 |
| | `joinMap(Map, entrySep, kvSep)` | Map 拼接为 `k1=v1&k2=v2`（独立方法名，避免 join 重载歧义） |
| | `surround(joined, sep)` | 首尾各补一个分隔符，如 `surround("1,2,3", ",")` → `,1,2,3,` |
| | `buildPlaceholders(count[, ph, sep])` | 生成 SQL 占位符 `?,?,?` |
| | `buildInClause(long[]/Collection)` | 生成 `(1,2,3)`，空集合兜底 `(0)` 避免 SQL 语法错（仅服务端白名单 ID） |
| **Split** | `splitToLongArray/splitToIntArray(s[, sep])` | → `long[]/int[]`，自动 trim、跳过空白段、脏数据逐条跳过 + WARN（indexOf+substring 实现，不走正则） |
| | `splitToStringArray/splitToLongList/splitToIntList/splitToStringList(s[, sep])` | 各类型切分，默认分隔符兼容逗号+空白 |
| | `split(s, char, omitEmpty)` / `split(s, char, limit)` | 单字符切分（避免正则意外）/ 限制段数 |
| | `splitLines(s)` | 统一处理 `\n`/`\r\n`/`\r` |
| | `splitMap(s, entrySep, kvSep)` | `joinMap` 逆操作，kvSep 以首次出现为准（value 可含 kvSep） |
| **命名转换** | `toCamelCase(str, sep)` / `toSnakeCase` / `toKebabCase` / `toPascalCase` / `toMacroCase` / `toTrainCase` / `toDotCase` / `toPathCase` / `toFlatCase` | 自动探测源格式，正确处理连续大写缩写（HTTPResponse → http_response） |
| | `convertCase(str, CaseStyle)` | 命名风格统一互转入口（`CaseStyle` 是本类内嵌枚举） |
| | `capFirst(s)` / `uncapFirst(s)` | 首字母大小写 |
| **默认值/截断/填充** | `defaultIfBlank(str, def)` / `defaultIfBlank(supplier)` / `defaultIfEmpty(supplier)` | 空白则取默认值（supplier 惰性求值） |
| | `truncate(str, max, suffix)` / `truncateByWidth(str, maxWidth)` | 截断加省略号 / 按显示宽度截断（中文算 2） |
| | `padStart(str, min, ch)` / `padEnd(str, min, ch)` | 左右填充到指定长度 |
| **格式化** | `format(template, Map)` | 命名参数模板 `${name}`，未提供 key 原样保留 |
| | `format(template, args...)` | null 安全版 `String.format` |
| **清理/规范化** | `clean(str)` | 清理零宽/BOM/全角空格/控制字符 |
| | `normalizeSpace(str)` | 合并连续空白为单空格并 trim |
| | `toHalfWidth(str)` / `toFullWidth(str)` | 全半角互转（ChineseUtils.toSBC/toDBC 委托此） |
| | `extractChinese(str)` / `hasCJK(str)` | 提取/检测中日韩文字 |
| **包含/计数/前后缀** | `containsAny/containsAll/containsIgnoreCase(str, ...)` | null 安全包含判断 |
| | `countMatches(str, sub)` | 子串出现次数（不重叠） |
| | `startsWithAny/endsWithAny(str, ...)` | 任意前/后缀 |
| | `equals(a,b)` / `equalsIgnoreCase(a,b)` / `trimToEmpty` / `trimToNull` | null 安全判等/trim |
| **转义/编码** | `escapeHtml` / `escapeJson` / `escapeXml` / `escapeRegex` | 各类转义 |
| | `unicodeEncode(str)` / `unicodeDecode(str)` | 非 ASCII ⇄ `\uXXXX` |
| **路径** | `getFileName(path)` / `getFileExtension(name)` / `removeFileExtension(name)` | 跨平台文件名处理（同时处理 `/` `\`） |
| | `normalizePath(path)` | 规范化路径（合并连续分隔符、解析 `.`/`..`，绝对路径根之上的 `..` 剔除） |
| | `safeFileName(name[, ch])` | 去除文件名非法字符 `< > : " / \ | ? *` |
| **随机串** | `randomNumeric(len)` / `randomAlphanumeric(len)` / `randomChinese(len)` | 数字/字母数字/中文（基于 SecureRandom） |
| | `randomUuidSimple()` | 无横线 32 位 UUID |
| | `randomToken(len)` | URL-safe 随机串（Base64 无填充） |
| **文本/相似度** | `diff(oldStr, newStr)` | 行级差异标记（LCS，`- `/`+ `/`  ` 前缀） |
| | `levenshteinDistance(s1,s2)` / `levenshteinSimilarity(s1,s2)` | 编辑距离/[0,1] 相似度（拼写纠错场景） |
| | `lcsSimilarity(s1,s2)` | 最长公共子序列相似度（简称匹配全称） |
| | `ngramSimilarity(s1,s2)` | bigram 余弦相似度（区分高度相似但不同的名称） |
| | `similarity(s1,s2)` | `levenshteinSimilarity` 别名 |

> 三种相似度算法维度不同不可互替：编辑距离看「操作量」，LCS/N-gram 看「重合度」。中文景区/酒店名匹配用 `ChineseUtils` 的万分制版本（委托本类算法）。

---

## 命名约定

- 工具类统一 `XxxUtils` 后缀，`final class` + 私有构造（部分早期类未加 final）。
- `null` 输入约定：`ValidateUtils` 返回 false，`MaskUtils` 返回 null，`JsonUtils`/`DateTools` 行为见各方法注释。
- 中国特有方法的命名：`MaskUtils` 用 `Cn`（`maskCnMobile`，与 `MaskType.CN_MOBILE` 一致）；`ValidateUtils` 存量是 `China`（`isChinaMobile`），未改。
