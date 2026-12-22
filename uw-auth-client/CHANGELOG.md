# uw-auth-client CHANGELOG

> 认证客户端（共享鉴权 RestClient 与 RPC 账户通道）。历史版本变更见 git 历史；自下一版本起在此登记。

## 6.2.38

- `baseAuthClientRestClient` / `authRestClient` 的 JSON 消息转换器改用 `JsonUtils.getRawJsonMapper()`（uw-common）。此前是 Jackson 的默认映射器，
  什么模块都没挂。变化：
  - 请求体里的 `Date` 由 UTC 输出（`2026-12-22T01:00:34.123Z`）改为与 `JsonUtils`、接口响应一致（`2026-12-22T09:00:34.123+08:00`），时间点相同。
  - 响应里的时间解析更宽松：`yyyy-MM-dd HH:mm:ss` 这类文本原来解析失败，现在能解析；只有日期的文本（`2026-12-22`）原来按 UTC 零点、现在按本地零点，
    与控制器、`JsonUtils` 一致。
  - 未知属性仍然忽略。口令等字符串照传真值：不挂掩码模块，请求体是发给另一个中心的真值。

- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
