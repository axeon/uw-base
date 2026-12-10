# uw-webot CHANGELOG

> 登录态 UI 自动化框架（会话为中心，无浏览器进程池）。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.0.25

整体重写，替换 1.0.24 及以前的实现（API 不兼容）。设计依据见 [docs/DESIGN-261209-webot-redesign-v2.md](docs/DESIGN-261209-webot-redesign-v2.md)，可运行示例见 [`uw-webot-test`](../../uw-webot-test/README.md)。

- **取消浏览器进程池**：Playwright 驱动同一时刻只能被一个线程使用，原实现的每个浏览器实例其实是一个串行单位，池只剩记账和连坐。改为会话模型：一个 `WebotSession` 独占一个线程、一个驱动进程、一个浏览器进程；`WebotManager` 只管并发名额（信号量）与空闲回收。`WebotManager.getInstance()`、`BrowserBotPool`、`BrowserGroup`、`BrowserInstance`、`BrowserTab`、`BrowserConfig`、`SessionConfig`、`WebotSession`（原会话）全部删除。
- **提交代码**：`WebotTab` 的 `run` / `exec`（操作主页签写 `session.mainTab().exec(...)`），代码块里就是 Playwright 调用；任意线程可提交，同一页签不交错、不同页签交错；代码块超时且已开始执行时关闭整个会话。
- **登录态与代理**：`exportState` / `importState`；`switchProxy` 换代理时登录态带过去；`switchUser(instanceKey, state)` 在同一个驱动和浏览器里换账号（只重建 Context）；代理池按失败计数冷却；池按名字静态登记，`WebotProxyPool.get(name)` 取，取到的端点交给会话。
- **设备档案**：按实例标识（`instanceKey`）确定生成；UA-CH 经 CDP 下发；初始化脚本补 `webdriver`、`window.chrome`、插件、语言、平台、硬件信息、WebGL、canvas 噪声。原 `stealth.*` 配置不再需要。
- **验证码**：`CaptchaSolver` 扩展点与 `CaptchaChain`；本地 ddddocr（ONNX）图形码识别、滑块缺口定位；Capsolver 与 2Captcha 云端求解器（熔断、轮询）。`WebotCaptcha` 提供图形码、滑块、旋转、令牌类全流程工具，全是静态方法，和会话、管理器无关。
- **其他**：`WebotHuman`（拟人点击、输入、拖动）、`WebotAwait`（条件等待，不占用会话线程）、`session.otp(provider, timeout)` 取码（`WebotOtpProvider` 由程序实现）、`WebotInterventionChannel` 人工介入、`step` / `commit`（留截图）。
- **异常只有 5 个**：`WebotException`、`WebotTimeoutException`、`WebotClosedException`、`WebotUncertainException`、`WebotCaptchaUnsolvableException`，按"调用方 catch 之后做什么"划分。没有名额、启动、元素超时、介入超时这些单独的类。
- **依赖**：Playwright 1.61.0 升到 1.65.2，改由根 pom 统一管理。
- **配置前缀**仍是 `uw.webot`，键完全不同，见 README。
- **对外类带 `Webot` 前缀**：`WebotHuman`、`WebotAwait`、`WebotCaptcha`、`WebotIntervene`、`WebotInterventionChannel`、`WebotInterventionRequest`、`WebotOtpProvider`、`WebotDeviceProfile`、`WebotProxyEndpoint`、`WebotProxyPool`、`WebotProxyErrors`、`WebotSessionCode`、`WebotSessionConsumer`、`WebotTokenTask`、`WebotTokenSolution`、`WebotSliderSolution`、`WebotUncertainException`、`WebotCaptchaUnsolvableException`、`WebotFingerprintScript`。
- **调用细节**：人工介入只有 `intervene().ask(tab, reason)` 一个方法（答复都是文本，由程序解释）；验证码的通过标志可以直接给选择器（CSS 或 `text=...`）；令牌任务用 `WebotTokenTask.turnstile / recaptchaV2 / recaptchaV3 / geeTest / geeTest4` 创建，要换代理用 `withProxy`；空闲回收只回收"提交过代码块、之后闲置"的会话，取验证码与等人工答复期间不回收，调用方自己的长等待用 `session.waitingOn` 保护；换代理、导入登录态后页签自动导航回原来的地址，`tab.getUrl()` 读当前地址。
- 1.0.24（未发布）的修复"浏览器池并发借页超限"随池一起删除。
- 核心类在根包 `uw.webot`；配置对象 `WebotSessionConfig` 是记录，没有 Builder。
- **调用写法**：`WebotManager.open(...)`、`WebotHuman.click/fill/type/press/drag/select/upload(tab, ...)`、`WebotAwait`、`WebotCaptcha`、`WebotProxyPool.get` 全是静态调用，业务里不注入任何对象（`WebotManager` 的 Bean 只是为了随应用关闭）；目标直接给 CSS 选择器（按角色、文字定位时给 `p -> p.getByRole(...)`）；验证码要素也是选择器；取码是 `session.otp(provider, timeout)`；人工介入方法带上卡住的页签（请求带它的截图）；验证码直接调 `WebotCaptcha` 的静态方法（求解链由 Spring 写进它的静态字段），不注入、不经会话。`tab.download(selector, target, timeout)` 点击导出并保存下载的文件。附带 `script/codegen2webot.py`：把 Playwright 录制器（codegen，Java 目标）的输出转成 webot 写法。
- 测试：58 个单元测试、3 个本地 OCR 测试、44 个真实浏览器测试（后两类按环境变量 `WEBOT_MODEL_DIR`、`WEBOT_BROWSER_TEST` 启用）。

## 1.0.24 及以前

> 浏览器机器人池。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.0.24

- 修复浏览器池并发借页超限：标签页名额改为在 `BrowserGroup.selectBrowserInstance()` 挑选实例时原子占用（`BrowserInstance.tryReserveTab()`），标签页关闭或创建失败时归还（`releaseTab()`）。此前按 `browserTabMap.size()` 判断容量，而标签页初始化完成后才登记，并发借页时同一个浏览器会被超额选中，多出的请求直接抛 `IllegalStateException: Maximum number of tabs reached`，且不会落到第二个浏览器。
- 容量统计口径：`BrowserInstance.getActiveTabCount()` 与组统计里的 `activeTabs` 现在含正在初始化的标签页。
- 新增单测 `BrowserBotPoolTest.testConcurrentAcquireSpillsToNewBrowser`（12 路并发、2 个浏览器 × 5 个标签页：10 个成功、2 个以 `TimeoutException` 拒绝、无 `IllegalStateException`，逐页执行脚本确认页面可用，按所属浏览器断言 5 + 5 分布，关闭后名额归零）；`testConcurrentAcquire` 随修复转为通过。

## Unreleased

- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
