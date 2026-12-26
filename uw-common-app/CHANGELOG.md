# uw-common-app CHANGELOG

> 通用应用自动配置（Swagger/LB 缓存禁用/优雅停机等）。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.1.128

- `AuthIdStateQueryParam` 新增 `stateGt`（`state>?`）与 `stateLt`（`state<?`）两个开区间状态过滤字段，与 `IdStateQueryParam` 对齐。
- `IdStateQueryParam` / `AuthIdStateQueryParam` 的可变参数构造器（`Integer... states`）不带状态值时，`states` 按未设置处理。此前留下空数组，拼出没有绑定值的 `state in (?)`，执行时报参数个数不符。

## 1.1.127

- `commonAppJsonMapperCustomizer` 挂上 uw-common 的口令掩码模块：带 `@MaskData`（或命中已登记按名规则）的字符串属性在接口响应里输出掩码；请求体原样接收。与 `JsonUtils` 行为一致。没打注解、没登记规则的应用行为不变。
- 日期序列化器、反序列化器改为挂 uw-common 的 `DateJacksonModule`，不再内联；行为不变。

## 1.1.126

- `IdStateQueryParam` 新增 `stateGt`（`state>?`）与 `stateLt`（`state<?`）两个开区间状态过滤字段。

## 1.1.125

- 代码与 1.1.124 相同，随根 pom 升版。根 pom 把 `git-commit-id-maven-plugin` 的构建时间绑到 Maven 构建时间戳，CI 构建出来的应用里 `buildTime` 不再是 1980-02-01。

## 1.1.124

- `GET /sys/info` 直接返回 `SysAppInfo`，不再包成 `ResponseData`：控制器加 `@ResponseAdviceIgnore`，跳过全局响应包裹。给运维和前端直接读的版本信息，不需要外层的成功标记。

## 1.1.123

- 新增应用版本信息：启动时读取构建产物 `git.properties`，输出一行启动日志（`SysAppInfo: name=… version=… commit=… branch=… buildTime=… commitTime=… startTime=…`），并提供 `GET /sys/info` 接口（`ResponseData<SysAppInfo>`），匿名接口，不需要登录。
- `SysAppInfo.activeProfiles` 为生效的 profile 列表。
- `SysAppInfoHelper` 注册为 Bean（只为创建时读一次并打启动日志），业务里直接调静态方法 `SysAppInfoHelper.getAppInfo()`，不用注入。
- 新增配置项 `uw.common.app.enableAppInfo`（默认 `true`），置为 `false` 可关闭启动日志与接口。
- `git-commit-id-maven-plugin` 由根 pom 的 `build/plugins` 统一声明，应用 pom 不用声明。在没有 `.git` 的目录里构建（源码包）时版本字段为空。

## Unreleased

- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
