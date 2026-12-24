# uw-common CHANGELOG

> 公共工具库（KryoUtils/SystemClock 等基础组件）。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.1.129

- `MaskUtils.FULL_MASK` 改名为 `TOO_SHORT_MASK`（过短时的整体输出），固定掩码串另立常量 `FIXED_MASK`；两者取值不变，都是 `****`。
- `MaskUtils.maskCnPlateNo`（`MaskType.CN_PLATE_NO`）改为保留前 3 位与末 2 位：`京A12345 -> 京A1**45`，新能源 8 位 `京AD12345 -> 京AD***45`；原先是只留前 2 位（`京A*****`），等于整个掩掉。长度 ≤ 5 时整体输出 `****`。
- `MaskUtils.maskEmail`（`MaskType.EMAIL`）改为本地部分与域名都保留首尾各 1 位：`alice@example.com -> a***e@e*****e.com`（原先是 `a****@example.com`，域名不掩）；多级域名只掩顶级域名之前的那一段（`tom@mail.example.com -> t*m@mail.e*****e.com`），长度 2 的段是“首字符 + 1 个星号”。
- `MaskUtils.maskPassword`（即 `@MaskData` / `MaskType.PASSWORD`、按名规则命中的口令字段）的固定输出由 `****` 改为 `**********`（新增常量 `MaskUtils.PASSWORD_MASK`）：页面上四个星号太短不好看。`isMask` 对口令仍只看“整个是星号”，回传的 `****` 依旧判为掩码。其余类型过短时仍整体输出 `****`。
- `isMask` 的车牌、邮箱形状跟着上面两条变：`京A*****`、`a****@example.com` 这类旧形状不再判为掩码，修改接口回传它们会被当成新值（uw-dao 的写库兜底也拦不住）。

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
