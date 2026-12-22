# uw-common CHANGELOG

> 公共工具库（KryoUtils/SystemClock 等基础组件）。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.1.128

- 新增 `uw.common.jackson.DateJacksonModule`：原先 `JsonUtils` 与 uw-common-app 各写一遍的日期序列化器、反序列化器收拢成一个模块，两边共用；行为不变。
- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
- 新增 `uw.common.annotation.MaskData` 与 `MaskType`：标在 String 字段上，经 Jackson 序列化自动输出掩码，类型逐个对应 `MaskUtils` 的方法；`enabled = false` 表示不处理。
- 新增 `MaskUtils.maskPassword`：口令固定输出 `****`，不看原值长度。
- 新增 `MaskUtils.isMask(type, value[, keepPrefix, keepSuffix])`：按类型判断一个值是不是该类型掩码后的输出（只看形状：总长度、星号位置与个数），给修改接口识别前端回传的掩码。
- 新增 `uw.common.jackson` 包与 `MaskJacksonModule`，`JsonUtils` 已挂上：只管出口，序列化时输出掩码；反序列化原样接收，不改任何值。
- `MaskJacksonModule.registerNameRules` 登记按名规则（字段名含词干即掩码），默认没有，各中心自己决定是否登记。
- `MaskUtils` 的中国特有方法改名，`China` 前缀改为 `Cn`：`maskChinaMobile` → `maskCnMobile`，`maskChinaIdCard` → `maskCnIdCard`，`maskChinaName` → `maskCnName`，
  `maskChinaPlateNo` → `maskCnPlateNo`，`maskChinaUscc` → `maskCnUscc`，`maskChinaTaxNo` → `maskCnTaxNo`。各中心已按新名调用；uw-spec 的 uw-common.md 与 dev-standards.md 已同步。
- 按名规则按字段名匹配：私有字段加 getter 的普通 bean 原先按 getter 方法名匹配，现在与 uw-dao 写库兜底一样按字段名；新增 `MaskJacksonModule.maskTypeOf(Field)`，出口与写库两侧共用这一个判定。
- 新增 `JsonUtils.getRawJsonMapper()`：与 `getJsonMapper()` 配置相同，只是不挂掩码模块，给“真值转成 JSON 再读回”的调用方用。
