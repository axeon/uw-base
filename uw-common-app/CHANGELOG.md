# uw-common-app CHANGELOG

> 通用应用自动配置（Swagger/LB 缓存禁用/优雅停机等）。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.1.123

- 新增应用版本信息：启动时读取构建产物 `git.properties`，输出一行启动日志（`SysSysAppInfo: name=… version=… commit=… branch=… buildTime=… commitTime=… startTime=…`），并提供 `GET /sys/info` 接口（`ResponseData<SysAppInfo>`），任意已登录用户可访问。
- `SysAppInfoLoader` 注册为 Bean，其他模块注入后调用 `getSysAppInfo()` 取用同一份数据。
- 新增配置项 `uw.common.app.enableSysAppInfo`（默认 `true`），置为 `false` 可关闭启动日志与接口。
- 应用 pom 需声明 `git-commit-id-maven-plugin`（配置见根 pom `pluginManagement`）；未声明时接口与日志仍可用，仅版本字段为空。

## Unreleased

- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
