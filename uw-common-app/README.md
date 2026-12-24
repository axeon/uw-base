# uw-common-app

[TOC]

## 简介

`uw-common-app` 是基于 uw 框架的 Web 端公共库，为后台应用提供开箱即用的通用能力：

- **自动化权限注入查询参数**：基于 `uw-auth-service` 的 `AuthServiceHelper` 与 `uw-dao` 的 `QueryParam`，自动绑定当前登录用户上下文（saasId/mchId/userId/userType）。
- **关键操作日志**：将 CRIT 级别操作日志异步落库到 `sys_crit_log`，弥补 ES 生命周期管理导致的日志丢失。
- **数据历史记录**：通过 `SysDataHistoryHelper` 记录实体变更快照到 `sys_data_history`，支持数据回滚与审计。
- **i18n 国际化**：内置 12 种语言的校验/响应码国际化资源。
- **应用启动引导**：`AppBootStrap` 解决多模块同后缀组件的 bean 命名冲突。
- **应用版本信息**：启动日志输出一行版本与提交信息，并提供 `GET /sys/info` 接口查询（数据来自构建产物 git.properties，无需配置）。

> 常量/响应码（CommonConstants/CommonState/CommonResponseCode/ValidateResponseCode）、JSON 配置（JsonConfigHelper/JsonConfigBox/JsonConfigParam）、Schema 校验（SchemaValidateHelper）、URL 参数构建（QueryParamHelper）已迁移到 uw-common，详见 [uw-common/README.md](../uw-common/README.md)。

## 依赖引入

```xml
<dependency>
    <groupId>pub.xili</groupId>
    <artifactId>uw-common-app</artifactId>
</dependency>
```

> 本模块会通过 `spring.factories` / `AutoConfiguration.imports` 自动装配 `CommonAppAutoConfiguration`，无需额外 `@Enable` 注解。

## 配置项

配置前缀：`uw.common.app`（对应 `CommonAppProperties`）。

| 属性 | 类型 | 默认值 | 说明 |
|------|------|--------|------|
| `enableCritLog` | boolean | `true` | 是否开启关键日志落库 |
| `localeDefault` | Locale | `zh_CN` | 默认语言（Accept-Language 缺失或匹配失败时使用） |
| `localeList` | List&lt;Locale&gt; | 12 种已覆盖语言 | 可选语言列表，参与 Accept-Language 匹配 |
| `disableSwagger` | boolean | `false` | 是否禁用 Swagger 接口（/v3/api-docs、/swagger-ui） |
| `enableAppInfo` | boolean | `true` | 是否启用应用版本信息（启动日志与 /sys/info 接口） |

> **注**：优雅停机已交由 uw-nacos-client 的 `NacosGracefulShutdownDelegate` 负责（`spring.cloud.nacos.discovery.graceful-shutdown-wait-time` 控制），本模块不再参与。Swagger 禁用与 LB 缓存禁用由 `UwCommonAppEnvPostProcessor` 在环境准备阶段注入默认项（可被 application.yml 覆盖）。

## 自动化权限注入查询参数

通过结合 `AuthServiceHelper` 与 `QueryParam`，提供自动化权限注入。权限通过四个关键字段组成：

| 字段 | 默认值 | 含义 |
|------|--------|------|
| `saasId` | 0 | 租户ID，0 表示单租户系统 |
| `mchId` | 0 | 商户ID，0 表示单商户系统 |
| `groupId` | 0 | 用户组ID，0 表示单用户组系统 |
| `userId` | 0 | 用户ID，0 表示单用户系统 |

### 预置 QueryParam 继承体系

```
QueryParam (uw.common.dto)
├── IdQueryParam          — id / ids（无鉴权）
├── IdStateQueryParam     — id / ids + state 系列过滤（无鉴权）
├── AuthQueryParam        — saasId / mchId / userId / userType（自动绑定）
├── AuthIdQueryParam      — Auth + id / ids
└── AuthIdStateQueryParam — Auth + id / ids + state 系列过滤

PageQueryParam (uw.common.dto)
├── AuthPageQueryParam       — saasId / mchId / userId / userType（自动绑定）
├── SysCritLogQueryParam     — 系统关键日志分页查询
└── SysDataHistoryQueryParam — 数据历史分页查询
```

### 使用示例

```java
// Controller 层：自动注入当前用户 saasId
@GetMapping("/list")
public ResponseData<PageList<User>> list(AuthQueryParam param) {
    return dao.list(User.class, param);
}

// 进一步绑定当前用户的 userId / mchId
@GetMapping("/my-orders")
public ResponseData<PageList<Order>> myOrders(AuthQueryParam param) {
    param.bindUserId().bindMchId();
    return dao.list(Order.class, param);
}

// Helper/Service 层（非 web 上下文）：显式传入 saasId
AuthIdQueryParam param = new AuthIdQueryParam(saasId, entityId);
entity = dao.load(Entity.class, param);
```

> ⚠️ `Auth*` 系列参数依赖 web 请求上下文，**仅限 Controller 层使用**；Helper/Service 层请使用带 `saasId` 参数的构造器显式传值。
> ⚠️ 子类 QueryParam（如 `SysCritLogQueryParam`）的 `mchId/userId/userType` 复用父类 `AuthPageQueryParam` 字段，请勿重复定义，否则会导致 @QueryMeta 条件被注入两次。

## 关键操作日志

后台操作历史默认由 `uw-auth-service` 的 `uw.auth.action.log` 写入 ES，但 ES 的生命周期管理可能导致日志被周期性删除。本模块提供 `SysCritLogStorageService`（实现 `AuthCriticalLogStorage`），将标注 `@MscPermDeclare(log = Log.CRIT)` 的关键操作日志**异步落库**到 `sys_crit_log`，作为持久化备份。

- 落库通过虚拟线程执行器异步进行，应用关闭时会等待（最长 10s）未完成任务落库。
- 落库失败仅记录错误日志，不影响主流程。
- 可通过 `uw.common.app.enableCritLog=false` 关闭。

## 数据历史记录

通过 `SysDataHistoryHelper` 将实体变更快照（含变更差异）落库到 `sys_data_history`，便于数据回滚与审计。

```java
// 更新前保存历史
SysDataHistoryHelper.saveHistory(user, "更新前");
ResponseData<User> result = dao.update(user);
// 更新后也可保存一份
result.onSuccess(updated -> SysDataHistoryHelper.saveHistory(updated, "更新后"));
```

- 自动记录操作人上下文（非 web 环境下用户字段填默认值）。
- 落库成功后才清除原实体的更新信息，避免失败时副作用泄漏。
- 快照经 `JsonUtils` 序列化，实体上带 `@MaskData`（或命中已登记按名规则）的口令字段在快照里是掩码 `**********`。
- 落库失败不阻断主业务，仅记录 WARN 日志。

配套查询参数：`SysDataHistoryQueryParam`；实体：`SysDataHistory`。

## 序列化掩码

Spring 容器的 JsonMapper 挂了 uw-common 的掩码模块（`MaskJacksonModule`）与日期模块（`DateJacksonModule`），与 `JsonUtils` 是同一组模块、行为一致：

- 接口响应里，带 `@MaskData` 或命中按名规则的字符串属性输出掩码。
- 请求体原样接收。修改接口按固定写法识别回传的掩码：`if (StringUtils.isNotBlank(pass) && !MaskUtils.isMask(MaskType.PASSWORD, pass))` 才覆盖；漏写也没关系，uw-dao 写库时有兜底，掩码值不会被写进库。
- 自己 `new` 的 JsonMapper / 消息转换器（如 RPC 客户端）不经过这里，不受影响也不受保护。

用法与规则见 `uw-common/README.md` 的 @MaskData 一节。

## 应用启动引导

使用 `AppBootStrap.run` 替代 `SpringApplication.run`，解决多模块同后缀（Controller/Runner/Croner/SwaggerConfig）组件的 bean 命名冲突：

```java
public static void main(String[] args) {
    AppBootStrap.run(MyApplication.class, args);
}
```

## 应用版本信息

构建时 `git-commit-id-maven-plugin` 生成 `git.properties` 并随应用打包（提交 id、分支、提交时间、构建版本、构建时间）。构建时间取 Maven 的构建时间戳（uw-base 根 pom 里配置），一次构建里所有模块相同。插件在 uw-base 根 pom 的 `build/plugins` 里统一声明，应用的 pom 不用再写。在没有 `.git` 的目录里构建（源码包）时版本字段为空。

启用后（`uw.common.app.enableAppInfo=true`，默认）有两种输出：

- **启动日志**：输出一行 `SysAppInfo: name=… version=… commit=… branch=… buildTime=… commitTime=… startTime=…`，用于核对运行中的进程对应哪次提交。
- **接口**：`GET /sys/info`，返回同一份数据，直接是 `SysAppInfo` 的 JSON（不包 `ResponseData`，控制器加了 `@ResponseAdviceIgnore`），匿名接口，不需要登录。

```json
{
  "appName": "uw-auth-center",
  "appVersion": "6.2.5",
  "gitCommit": "1fd5b4103ed7ab8328999fece9b5a30bed8f7887",
  "gitBranch": "main",
  "activeProfiles": ["test"],
  "commitTime": "2026-12-06T23:30:29.000+08:00",
  "buildTime": "2026-12-09T15:19:17.000+08:00",
  "startTime": "2026-12-09T15:19:33.000+08:00"
}
```

> **安全口径**：接口匿名可访问，只输出应用名、生效的 profile、版本、提交号、分支和时间。主机、端口、JDK 版本会扩大攻击面，不要加到 `SysAppInfo`；需要时看日志或内网监控。
>
> `appName` 取 `spring.application.name`，`activeProfiles` 取 Spring 生效的 profile 列表。未经 Maven 打包直接运行（IDE）时 `git.properties` 不存在，除 `appName` 与 `startTime` 外字段为 `null`。
> 数据由 `SysAppInfoHelper`（Bean）持有：其他模块注入后调用 `getAppInfo()` 取用；创建时输出一行 `SysAppInfo: …` 日志。

## 模块结构

```
uw.common.app
├── AppBootStrap                       应用启动引导
├── controller/SysAppInfoController       应用版本信息接口（GET /sys/info）
├── vo/SysAppInfo                         应用版本信息
├── conf/                              自动配置
│   ├── CommonAppAutoConfiguration     启动配置（i18n/日志/ObjectMapper 定制）
│   ├── CommonAppEnvPostProcessor     免配置默认项（Swagger/LB缓存禁用）
│   └── CommonAppProperties            配置属性
├── dto/                               预置查询参数
│   ├── IdQueryParam / IdStateQueryParam
│   ├── AuthQueryParam / AuthIdQueryParam / AuthIdStateQueryParam
│   ├── AuthPageQueryParam
│   ├── SysCritLogQueryParam / SysDataHistoryQueryParam
├── entity/                            实体类
│   ├── SysCritLog                     系统关键日志
│   └── SysDataHistory                 系统数据历史
├── helper/                            工具类
│   └── SysAppInfoHelper              应用版本信息装载（git.properties）
│   └── SysDataHistoryHelper           数据历史记录
├── service/                           服务
│   └── SysCritLogStorageService       关键日志异步落库
```

> **已迁移到 uw-common**：以下类已从本模块迁至 `uw-common`（`uw.common.constant` / `uw.common.vo` / `uw.common.helper`），本模块不再包含：
> - 常量与响应码：`CommonConstants`、`CommonState`、`CommonResponseCode`、`ValidateResponseCode`
> - 值对象：`JsonConfigBox`、`JsonConfigParam`、`ValidateResult`
> - 工具类：`JsonConfigHelper`、`SchemaValidateHelper`、`QueryParamHelper`
