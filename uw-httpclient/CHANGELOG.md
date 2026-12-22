# uw-httpclient CHANGELOG

> HTTP 客户端封装。历史版本变更见 git 历史；自下一版本起在此登记。

## 2.3.19

- JSON 与 XML 两个映射器的日期序列化器、反序列化器改用 uw-common 的 `DateJacksonModule`，与 `JsonUtils`、Spring 的 JsonMapper 共用同一个模块，行为不变。
  有意不挂掩码模块：请求体是发往外部接口的真值。
- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
