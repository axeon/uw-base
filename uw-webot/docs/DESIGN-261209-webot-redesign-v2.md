# uw-webot 重设计 v2：以 WebotSession 为中心的登录态 UI 自动化框架

> 状态：已实现，落在模块 `uw-webot`（版本 1.0.25，包 `uw.webot`，配置前缀 `uw.webot`），替换了原实现（浏览器进程池那一版已删除）。日期 2026-12-09，2026-12-10 按实现精简后更新（核心类放根包、`instanceKey`、异常收为 5 个、去掉步骤记录与证据接口）。
> 依据：Playwright Java **1.65.2** 的官方文档与 SDK、2Captcha 与 Capsolver 官方文档、ddddocr 源码、本机实测（macOS arm64，JDK 25）。
> 本文只写终态。实测结果集中在 §17。

## 1. 结论

1. **浏览器进程池取消。** SDK 的线程约束决定了"一个会话独占一个线程、一个驱动进程、一个浏览器进程"，进程之间没有可共享的东西。池能省下的只是每次开会话约 0.3 秒的启动时间（§3）。
2. **框架的中心是 `WebotSession`**：程序在自己的代码里直接写登录、刷新、下单，登录逻辑不进框架。
3. **代理是会话级设置，随时可换**，换代理时登录态带过去。
4. **验证码是会话上随时可调的工具**：图形码与滑块优先本地识别（免费），解不了再走云端；云端主选 Capsolver，2Captcha 作回退。
5. 保留三个可选包装：`step`（记录 + 失败截图）、`commit`（提交类步骤不重试、结果未知时给出专门信号）、人工介入。

## 2. 依据

### 2.1 SDK 的线程约束（决定架构）

官方文档（Multithreading）原文要点：

- Playwright Java 不是线程安全的。它创建的所有对象（BrowserContext、Browser、Page 等）的方法，都要在创建 Playwright 对象的那个线程上调用，或者由调用方做同步，保证任一时刻只有一个线程在调用。
- 允许多个 Playwright 实例，各自在自己的线程上。
- 同步 API 下，事件只在消息循环运行时派发，即只有正在调用 API 时才派发；调用栈上没有进行中的调用时不会派发。

SDK 源码（1.65.2 与 1.58 一致）：没有专门的事件派发线程。调用方线程在 `runUntil` 里循环从管道取消息并派发**整条连接上的所有事件**；连接上的对象表与回调表是普通 `HashMap`，没有任何同步。

实测（同一个 Playwright 连接、同一个浏览器，6 个线程各用自己的 Context 并发导航）：

| 版本 | 成功 | 失败 | 失败信息 |
|---|---|---|---|
| 1.58.0 | 0 | 6 | `Cannot find object to call __adopt__: browser-context@…`、空指针 |
| 1.65.2 | 12 | 5 | `Cannot find object to call pausedStateChanged: debugger@…` 等 |

结论：一个驱动进程同一时刻只能被一个线程使用。**并发的最小单位是"线程 + 驱动进程 + 浏览器进程"**，三者不能拆开共享。

第一次评审里把"页签串行"列为问题是错的：串行是 SDK 强制的，不是实现缺陷。

### 2.2 启动成本与内存（实测）

| 项目 | 1.58.0 | 1.65.2 |
|---|---|---|
| 创建驱动进程 | 首次 1.8–2.4 s，之后 0.19–0.24 s | 之后 0.16–0.17 s |
| 启动浏览器（无头壳） | 首次 0.35 s，之后 0.12 s | 首次 1.5 s，之后 0.09–0.10 s |
| 启动浏览器（`channel=chromium`） | 未测 | 首次 2.2 s，之后 0.20 s |
| 新建 Context + 页 | 36–63 ms | 无头壳 37 ms；`chromium` 128–142 ms |
| 关闭 Context | 首次 3.5 s，之后 8–9 ms | 首次 3.5 s，之后 9–20 ms |
| 关闭浏览器 / 驱动 | 13–21 ms / 3–5 ms | 13–55 ms / 3–5 ms |

内存（进程树 RSS）：

| 项目 | 数值 | 版本 |
|---|---|---|
| 一个驱动进程 | 约 113 MB | 1.58 |
| 一个浏览器进程（不含任何 Context） | 约 126 MB | 1.58 |
| 一个 Context + 一个空白页 | 约 80–97 MB | 1.58 |
| 10 / 20 个 Context + 页 | 1086 / 1892 MB | 1.58 |
| 一个会话合计（驱动 + 浏览器 + 1 Context，含 JVM） | 无头壳 394 MB；`chromium` 765 MB | 1.65.2 |

所以：**每打开一个会话约 340 MB（无头壳）或约 710 MB（`chromium`）**，不含 JVM。内存上限由"同时打开的会话数"决定，用一个并发上限控制即可。

### 2.3 代理（实测，1.65.2）

- Context 级代理支持 `http://host:port` 加用户名密码，代理端收到了 `Proxy-Authorization`，页面正常返回。
- 带认证的 SOCKS 在 `newContext` 时直接报错：`Browser does not support socks5 proxy authentication`。
- 代理不通时导航报 `net::ERR_PROXY_CONNECTION_FAILED`。
- 登录态迁移：直连拿到 cookie → `storageState()` → 在带认证代理的新 Context 里恢复 → 再切到另一个 Context，三次 cookie 都在。单次 `storageState()` 约 4 ms。

### 2.4 默认指纹（实测，1.58 与 1.65.2 一致）

| 项 | 无头壳（默认） | `channel=chromium` |
|---|---|---|
| `navigator.userAgent` | 含 `HeadlessChrome` | 含 `HeadlessChrome` |
| `navigator.userAgentData.brands` | 含 `HeadlessChrome` | 未测 |
| `navigator.webdriver` | `true`（加 `--disable-blink-features=AutomationControlled` 后为 `false`） | 同左 |
| `window.chrome` | 无 | 有 |
| `navigator.plugins.length` | 0 | 5 |
| `navigator.language` | `en-US` | `zh-CN` |
| WebGL 渲染器 | `ANGLE (Google, Vulkan … SwiftShader …)` | 未测 |

只设 UA 不够：`navigator.userAgentData` 的品牌列表仍然暴露 `HeadlessChrome`，只能用 CDP 的 `Emulation.setUserAgentOverride` 改。SwiftShader 渲染器是无头环境的固有特征，只能用脚本改 `getParameter` 的返回值。

### 2.5 其他实测

- 页面持续输出控制台日志（约 2500 行/秒）时会话空闲 25 秒，之后的调用 3 毫秒返回，新开页也正常。空闲会话不会因为积压事件卡死驱动。
- 启动参数（`--disable-gpu`、关站点隔离、渲染进程上限）对内存没有影响（1.58 实测，10 个 Context 均约 1087 MB）。
- 1.65.2 相对 1.58 的公共 API 基本只增不减，但有位置变化：`Locator.BoundingBox` 移到 `com.microsoft.playwright.options.BoundingBox`，`setState` 的取值类型是 `WaitForSelectorState`。
- **以字符串形式调用 `addInitScript` 时，脚本只被求值、不会被调用**：传一个箭头函数没有任何效果，必须写成自执行函数 `(() => { … })()`。
- 排除 `slf4j-simple` 后 1.65.2 正常，日志走应用自身的 slf4j，测试全程没有多绑定告警。

## 3. 浏览器进程池现在的作用

原设计里池承担三件事：共享浏览器进程省内存、省启动时间、限制并发。逐条看：

| 原作用 | 现在是否成立 | 原因 |
|---|---|---|
| 多个页签共享浏览器进程省内存 | 不成立 | 一个驱动进程只能被一个线程用。要共享浏览器就得共享线程，同一浏览器上的会话因此完全串行；一个会话导航等 10 秒，其余会话都等 10 秒 |
| 共享驱动进程 | 不成立 | 同上。每个并发会话必须有自己的驱动（约 113 MB） |
| 省启动时间 | 只剩约 0.3 秒 | 驱动 0.16 s + 浏览器 0.09 s。池只能省掉这两项，新建 Context 的 37 ms 仍要付 |
| 限制并发 | 成立，但不需要池 | 一个并发上限（信号量）就够了 |
| 空闲回收 | 不需要 | 会话关闭即释放全部资源，没有"池里闲置的进程" |

**取消池。** 会话打开时启动自己的驱动和浏览器，关闭时全部释放。实现少一个层级（池 → 进程 → 会话变成只有会话），没有排队、没有空闲计时、没有进程崩溃连坐。JVM 内首次启动的 2–4 秒只发生一次。

**删除前的代码复核（2026-12-10）。** 对照原实现的代码逐项确认，结论不变：

- `BrowserInstance` 内是一个单线程执行器，所有 Playwright 调用都经 `submitAndWait` 提交到这一个线程；同一实例上的页签完全串行，实例数就是并发上限。池的分组、负载均衡、名额预留（1.0.24 修的那一处）都是给这个串行单位做记账。
- `submitAndWait` 一旦超时就中断任务并把整个实例标记为失效，同一浏览器上其他页签的登录态一起丢失。
- 池能省的只有共享出来的驱动与浏览器进程的内存（每个实例约 240 MB），代价是队头阻塞和连坐；启动只要约 0.3 秒，没有可省的时间。
- 代码量：`BrowserBotPool`、`BrowserGroup`、`BrowserInstance`、`BrowserTab` 合计约 1,775 行，替换后是 `WebotSession` 的"一线程、一驱动、一浏览器"。
- 使用方：全工作区只有 `uw-webot-test` 引用原实现，已改为本模块。

将来如果出现"会话只有一两秒、开关非常频繁"的用法，再考虑加预热。

## 4. 结构

```
WebotManager
  ├── 并发名额（max-sessions）
  ├── 空闲回收（idle-timeout）
  └── WebotSession（N 个，彼此独立）
        ├── 会话线程：唯一能调用 Playwright 的线程
        ├── Playwright 驱动进程
        ├── Chromium 进程
        ├── BrowserContext（代理、设备档案、登录态都挂在这里）
        └── WebotTab × N（首页签 + newTab() 开出来的）

会话上的工具：WebotHuman（拟人操作）· WebotAwait（等待条件）· WebotCaptcha（验证码）· WebotIntervene（人工介入）
页面上的可选包装：step / commit（留证）      取码：session.otp（挂在会话上）
```

### 4.1 调用模型：会话是单线程执行器，页签是句柄

- `open()` 时创建会话线程，由它创建 Playwright、浏览器、Context。之后程序提交的每个代码块都在这个线程上执行。
- **页签**：`session.newTab()` 返回 `WebotTab`，`session.mainTab()` 是打开会话自带的那个。页签句柄可以在任何地方、任何线程再次使用。
- **两个提交方法**：`run()` 有返回值，代码块 `return` 什么就返回什么；`exec()` 无返回值。不叫同一个名字是因为 `tab.run(p -> p.navigate(url))` 这种单表达式写法同时满足两种函数接口，重载会编译不过。
- **并发**：任意线程都可以提交，同一会话的代码块排成一条队逐个执行，同一时刻只有一个线程在碰 Playwright。同一页签的代码块之间不交错（页签锁），不同页签之间交错执行。
- **会话级操作不占页签**：开关页签、换代理、导入导出登录态走独立的控制锁，不会被某个页签上的长代码块卡住。
- 代码块内部再提交直接原地执行（不受超时约束）。代码块不能抛受检异常。
- 从代码块里带出去的 `Page`、`Locator` 对象不能在代码块外使用。

```java
public final class WebotSession implements AutoCloseable {
    <T> T run(WebotSessionCode<T> code);                         // 以下四个方法作用于首页签
    void exec(WebotSessionConsumer code);
    <T> T run(Duration timeout, WebotSessionCode<T> code);
    void exec(Duration timeout, WebotSessionConsumer code);
    WebotTab newTab();                                      // 受 session.max-tabs 限制
    WebotTab mainTab();
    List<WebotTab> tabs();
    void switchProxy(WebotProxyEndpoint endpoint);               // 传 null 表示改为直连
    WebotProxyEndpoint proxy();
    String exportState();                                   // storageState JSON，程序自己决定存哪
    void importState(String storageStateJson);
    void switchUser(String instanceKey, String storageStateJson);   // 同一个驱动和浏览器里换账号
    WebotIntervene intervene();
    String getName();                                        // webot-session-N，日志对应
    String getInstanceKey();
    boolean isOpen();                                        // 关闭、卡死、打开失败之后都是 false
    void close();
}

public final class WebotTab implements AutoCloseable {
    <T> T run(WebotSessionCode<T> code);
    void exec(WebotSessionConsumer code);
    <T> T run(Duration timeout, WebotSessionCode<T> code);
    void exec(Duration timeout, WebotSessionConsumer code);
    <T> T step(String stepName, WebotSessionCode<T> code);       // §10
    void execStep(String stepName, WebotSessionConsumer code);
    void commit(String stepName, WebotSessionConsumer code);       // §10
    List<String> captureEvidence(String name);               // 整页截图，返回文件路径
    String getTabId();
    boolean isClosed();
    void close();
}
```

### 4.2 等待不占用会话线程

排队执行的代价是：一个代码块在会话线程上执行多久，同会话的其他页签就等多久。框架把"等"拆到会话线程外面：

- `WebotAwait.until(tab, desc, cond, timeout)`：每 200 毫秒提交一次很短的检查，检查之间不占用会话线程。
- `WebotHuman` 的点击、输入、拖动：每段鼠标移动、每个按键是一次短调用，间隔在会话线程外等待。
- `run()` 里的代码块要短，不要在里面写长循环等待。`navigate` 是原子的，等待页面加载期间会占住会话线程。

需要真正并行时开多个会话，用 `exportState()` / `importState()` 共享登录态。多个账号轮流用而不需要并行时，不必每个账号开一个会话：`switchUser(instanceKey, state)` 在同一个驱动和浏览器里换账号，只重建 Context。

### 4.3 取值与异常

- 返回值必须是普通 Java 数据，泛型由返回值推断。`page.evaluate` 返回的数值可能是 `Integer` 也可能是 `Long`，取值时先转 `Number`。
- 代码块里抛的异常原样抛给调用方，框架不改写；只有 `commit` 在结果未知时换成 `WebotUncertainException`。
- 等待超时抛 `WebotTimeoutException`，用 `session.isOpen()` 看会话还在不在：
  - 等页签锁超时（同一页签上有别的代码块在占着）：会话不受影响，可以重试。
  - 代码块还没开始执行：只丢弃这个代码块，会话不受影响。
  - 代码块已经开始：说明会话线程卡住，**整个会话关闭**（`isOpen()` 变 false），避免卡死扩散。
- 框架异常只有 5 个，都是 `WebotException` 的子类，按"调用方要做什么"划分：

| 异常 | 调用方做什么 |
|---|---|
| `WebotClosedException` | 重新 `open` |
| `WebotTimeoutException` | 看 `isOpen()`：会话还在就重试，不在就重新 `open` |
| `WebotUncertainException` | `commit` 专用：先对账，再决定是否重发 |
| `WebotCaptchaUnsolvableException` | 换办法：转人工介入 |
| `WebotException` | 其余：名额已满、打开失败、被中断 |

### 4.4 进程关闭保证

| 场景 | 处理 |
|---|---|
| 会话关闭 | 会话线程上依次关页签、Context、浏览器、驱动。`close()` 可重复调用，可从任意线程调用 |
| 页签关闭 | `tab.close()` 关页面并从会话移除；会话关闭时关闭全部页签 |
| 程序忘记关闭 | `WebotManager` 登记全部会话。会话超过 `idle-timeout` 没有提交代码块时自动关闭（默认 15 分钟，0 表示不自动关闭）；Spring 销毁管理器时关闭全部会话 |
| 会话线程卡住 | `close()` 先发中断，5 秒内没有收尾就关闭驱动进程，会话线程上的调用因连接断开而退出，随后照常清理 |
| JVM 被强杀 | 驱动的标准输入管道随进程关闭，驱动退出并带走浏览器（§17 实测） |
| 页签无限增长 | 每会话页签数上限默认 20，超出时 `newTab()` 抛 `WebotException` |

## 5. 代理

- `WebotProxyEndpoint`：`scheme`（http / https / socks4 / socks5）+ 主机 + 端口 + 用户名密码，原样传给 Context 的 `proxy` 选项。
- 带认证的 SOCKS 浏览器不支持，`validate()` 直接报错，不要等到运行时。配置绑定用无参构造加 setter，代码里用五参构造。
- `switchProxy(endpoint)`：导出登录态 → 关旧 Context → 用新代理建新 Context → 恢复登录态 → 给每个页签开一个新页面并导航回原来的地址（新代理不通时停在空白页）。新 Context 建不起来时登录态已经没了，会话随之关闭并抛 `WebotException`。实测登录态不丢。**页签句柄不变，页面变成空白页，程序需要重新导航。**
- 什么时候换代理由程序决定：导航抛出 `ERR_PROXY_CONNECTION_FAILED`、`ERR_TUNNEL_CONNECTION_FAILED` 等（`WebotProxyErrors.isProxyFailure` 判定）时调 `switchProxy` 换下一个。
- `WebotProxyPool` 只做三件事：轮询取端点、按调用方报告的结果记成败、失败达上限的端点进入冷却并在冷却期满后恢复。`cooledEndpoints()` 列出冷却中的端点，程序定时复检，通了调 `reportSuccess` 立即恢复。不做账号与代理的绑定，不替程序探测——要探测就在会话里 `run(p -> p.navigate(probeUrl))`。

## 6. 设备档案

每个会话一份 `WebotDeviceProfile`，可由程序传入，也可按实例标识生成（确定性，同一标识每次相同）。

- UA 必填。默认按实际内核版本生成 `Chrome/159.0.0.0` 形式，去掉 `Headless`。
- 启动参数加 `--disable-blink-features=AutomationControlled`，并移除默认的 `--enable-automation`。
- Context 级设置：UA、视口、屏幕、语言、时区、设备像素比。
- **UA-CH 用 CDP 下发**：每个页面建一个 CDP 会话，`Emulation.setUserAgentOverride` 带上品牌列表、平台、完整版本，请求头 `Sec-CH-UA-*` 与 `navigator.userAgentData` 不再出现 `HeadlessChrome`。
- 每个 Context 一份初始化脚本（自执行函数）：webdriver 改回 `undefined`、补 `window.chrome` 与插件列表（无头壳缺这两项）、语言、平台、WebGL 厂商、CPU 核数与内存、按种子的确定性 canvas 噪声。
- Windows 档案配桌面显卡，macOS 档案只配 Apple 渲染器，两者不混搭。
- 时区与语言由程序按代理所在地传入（`WebotDeviceProfile.of(instanceKey, locale, timezone)`）；框架不做一致性校验。

是否用 `channel=chromium`（完整版无头）：每个会话多约 370 MB，换来更接近真实浏览器的环境。默认不用，留配置项给检测严格的站点。补丁脚本对真实站点检测的效果没有验证过（§17）。

## 7. 验证码

### 7.1 选型

| 方案 | 图形码 | 滑块 | 令牌类（reCaptcha / Turnstile / 极验） | 说明 |
|---|---|---|---|---|
| 本地 ddddocr 模型 | 免费 | 免费（缺口位置） | 不支持 | MIT 许可；模型 13 / 19 / 52 MB 三种；ONNX 推理 |
| Capsolver | $0.40 / 千 | $1.50 / 千（旋转码同价） | reCaptcha v2 $0.80、v3 $1.00、Turnstile $1.20、极验 $1.20 | 图形识别接口同步返回 |
| 2Captcha | $0.5–1 / 千 | 未接入 | reCaptcha v2 $1–2.99、v3 $1.45–2.99、Turnstile $1.45、极验 $2.99 | 类型覆盖最广 |
| CapMonster Cloud | 官网标称 $0.04 / 千 | 有 | reCaptcha v2 $0.60 | 价格取自官网与第三方文章，未逐项核实；本期未接入 |
| 多模态大模型 | 可 | 难 | 难 | 公开基准上智能体式解题成功率 28%–60%，单次成本高于 $0.40 / 千 |

结论：

- **图形码与滑块先走本地**。这类验证码在无接口的业务系统里最常见，本地识别零成本、几十毫秒、不外传。
- **本地解不了再走云端**：主选 Capsolver（图形码与滑块便宜、图形接口同步返回），2Captcha 作回退。
- **令牌类只能走云端**，且要把会话正在用的代理一起提交给平台，否则令牌与出口 IP 不符会被拒。
- 大模型不作为主方案：成功率没有保证，成本比专用识别高两个数量级。`uw-ai` 可以作为一个可选的 `CaptchaSolver` 实现接进来，本期不做。

本地方案：`com.microsoft.onnxruntime:onnxruntime` 直接加载 ddddocr 的 `common_old.onnx`（没有现成的 Java 移植，预处理与 CTC 解码自己写，与 ddddocr 源码逐步对齐）。滑块缺口定位是 Canny 边缘加归一化互相关匹配，不依赖模型，用 Java 重写，不需要 OpenCV。模型文件不随模块分发，使用方从 ddddocr 安装包里取出来放到 `model-dir`。

### 7.2 接口

```java
public interface CaptchaSolver {
    String name();
    boolean supports(CaptchaKind kind);
    boolean isAvailable();                                        // 没密钥、熔断中、模型没加载
    String recognizeImage(byte[] imagePng, Duration timeout);
    WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout);
    int rotateAngle(byte[] imagePng, Duration timeout);
    WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout);
}
```

- 不支持或解不出一律抛 `WebotCaptchaUnsolvableException`，不返回 null。
- `CaptchaChain` 按顺序逐个尝试：`supports` 且 `isAvailable` 的求解器才上场，前一个抛任何异常都换下一个，全部失败抛 `WebotCaptchaUnsolvableException`。
- 云端求解器带熔断：密钥无效、余额为零、IP 被封、限流、服务不可用、网络不通，都会让该服务在 `breaker-timeout` 内不出网，链直接走下一个。单次识别失败不熔断。

`WebotCaptcha` 的方法都是静态的，和会话、管理器无关（求解链由 Spring 写进它的静态字段）；方法都带页签参数，页面要素用 CSS 选择器给出：

| 方法 | 行为 |
|---|---|
| `recognizeImage(tab, image)` | 截图 → 求解链 → 返回文字，不改页面 |
| `fillImageCaptcha(tab, spec)` | 识别 → 拟人填入 → 点提交 → 等站点结果；未通过则点"换一张"重来，默认 3 次 |
| `locateSliderGap(tab, background, piece)` | 截图时先把滑块小图藏起来（它盖在背景图起点上，不藏会被当成缺口）→ 求解链 → 缺口位置 |
| `solveSlider(tab, spec)` | 定位缺口 → 按背景图显示比例换算距离 → 拟人拖动 → 等站点结果；默认 3 次 |
| `rotateAngle(tab, image)` | 截图 → 求解链 → 顺时针角度。拖多远对应多少度由程序按页面刻度换算 |
| `solveToken(task)` | 求解链 → 求解方要求带的 cookie 写入会话 → 返回 token。任务没带代理时用会话当前的代理 |
| `injectToken(tab, token)` | 把 token 写进页面上的隐藏响应框（reCaptcha、hCaptcha、Turnstile）并触发事件 |

"是否通过"由程序传入的判断代码块决定（`passed(p -> …)`）。站点校验是异步的，所以框架最多等 3 秒，成立即返回，到点仍不成立才算这一轮没通过。

### 7.3 接入自己的实现

`CaptchaSolver` 是接入点，注册为 Spring Bean 即接入，不用改本模块。链的顺序取配置 `captcha.chain`，与实现的 `name()` 对应；内置实现的名字是 `local`、`capsolver`、`twocaptcha`，没列到的排在最后。只想替换"识别"这一步就实现接口；连"怎么填、怎么拖"也要自己写，就直接在 `run()` 里调用自己的代码。

`ImageCaptcha`、`SliderCaptcha` 是记录类型，页面要素按位置传给构造器（`image, input, submit, refresh, passed` / `background, piece, handle, passed`），不需要的传 null（如由程序自己提交时 `submit` 传 null），`attempts` 不传默认 3。`passed` 也可以直接给选择器（CSS 或 `text=...`）：页面上出现匹配的可见元素即通过；选择器写错了抛 `WebotException`，不会当成"没通过"。

## 8. 短信 / 邮件码与人工介入

- `WebotOtpProvider` 由程序实现、调用 `session.otp` 时传入（从短信平台或邮箱取码，还没收到返回 null），只有一个方法 `fetch(instanceKey)`。取码是 `session.otp(provider, timeout)`：按实例标识每 2 秒取一次，超时抛 `WebotTimeoutException`。来源由参数传入，一个项目可以注册多个。
- `session.intervene().ask(tab, reason)`：带着给定页签的截图发请求，等有人答复，默认 10 分钟，超时抛 `WebotTimeoutException`。答复是一段文本，由调用方解释，所以不区分"请人处理页面"与"请人给一段文本"。
- `WebotInterventionChannel` 由程序实现并注册为 Spring Bean（通知、IM、工单页），只负责送达；答复通过 `WebotInterventionRequest.answer(content)` 回填（第一次答复有效）；截图路径由 `getEvidence()` 取。框架不带默认通道，没有注册通道时调用直接抛 `WebotException`。
- 本期只支持"看图给答案"。远程观看或接管浏览器不做。

## 9. 拟人操作与等待

- `WebotHuman`（静态方法，第一个参数是页签；鼠标位置按页签记在一张弱引用表里）：`click`（滚到可见 → 先快后慢分段移到元素内部的一个随机点 → 按下、停顿、抬起，抬起前确认目标没有移走）、`fill`（点进输入框、全选删除、逐字输入，偶尔停顿）、`type`、`press`、`drag(source, dx, dy)`（按住源元素中心，带一点纵向弧度分段移动给定位移）、`select`（原生下拉）、`upload`（文件上传）。另有 `tab.download(selector, target, timeout)`：页面上的下载监听常驻（Java 版 Playwright 不能摘监听），点击后在代码块里用 `page.waitForCondition` 等下载进页签队列——**Playwright 的事件只在会话线程上的 Playwright 调用过程中派发**，在代码块里用队列或 Future 等就是自己等自己，回到调用方线程等则没人驱动事件。每个动作由多次短代码块组成，抖动与间隔在会话线程外等待。
- 目标直接给 CSS 选择器；需要按角色、文字或 iframe 定位时给一个 `Function<Page, Locator>`（`p -> p.getByRole(...)`）。`Locator` 对象只能在代码块内部创建，不能从外面传进来。
- `WebotAwait.until(tab, desc, p -> cond, timeout)`：每 200 毫秒提交一次短检查。超时抛 `WebotTimeoutException`，报错信息里带条件描述与超时时长。条件代码块抛出的运行时异常按"未满足"处理，只有会话关闭会立即中断等待。另有 `visible` / `hidden` / `urlContains` / `textPresent` 四个常用写法。
- 超时时长由调用方每次传入。

## 10. 可选包装：`step` 与 `commit`

不调用就不出现。下单场景建议用 `commit`。

```java
tab.execStep("打开订单页", p -> p.navigate(ordersUrl));      // 成功打一行日志，失败时截图
tab.commit("提交订单", p -> WebotHuman.click(tab, "#submit"));  // 不重试，前后各截一张图
```

- `step` / `execStep` 成功时打一行日志（步骤名、耗时），失败抛原始异常并整页截图。
- `commit` 超时且会话因此被关闭、或执行期间浏览器连接断开时抛 `WebotUncertainException`（带 `getStepName()`）：操作可能已经生效，程序必须先对账再决定是否重发。提交前会话就已经关闭抛 `WebotClosedException`，不算结果未知。
- 截图写本地文件 `{evidence.dir}/{日期}/{instanceKey}/{时间戳}-{步骤名}[-结果].png`：`step` 失败带 `-failed`，`commit` 带 `-before` / `-after` / `-failed`。结果未知时会话已经没了，截不到图，只有提交前的那一张。
- 不留内存记录：需要留痕时程序自己在调用前后记日志或落库。

## 11. 使用示例

```java
try (WebotSession s = WebotManager.open(new WebotSessionConfig("erp/alice", null, proxy, null))) {
    WebotTab tab = s.mainTab();

    WebotHuman.fill(tab, "#username", user);
    WebotHuman.fill(tab, "#password", pass);
    WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captchaImg",
            "#captchaInput", "#login", "#refresh",
            p -> p.locator("#userMenu").isVisible()));
    WebotAwait.visible(tab, "#userMenu", Duration.ofSeconds(15));
    String state = s.exportState();          // 登录态由程序保存

    tab.execStep("打开订单页", p -> p.navigate(ordersUrl));
    WebotAwait.visible(tab, ".order-table", Duration.ofSeconds(15));
    List<String> orders = tab.run(p -> p.locator(".order-row").allInnerTexts());

    // 另一处代码、另一个线程，新开页签做别的事，登录态共享
    try (WebotTab tab2 = s.newTab()) {
        tab2.exec(p -> p.navigate(stockUrl));
        String stock = tab2.run(p -> p.locator("#stock").innerText());
    }

    tab.execStep("填写新订单", p -> fillNewOrder(p, order));
    tab.commit("提交订单", p -> WebotHuman.click(tab, "#submit"));
    tab.execStep("确认订单号", p -> readCreatedOrderNo(p));
}
```

## 12. 配置

```yaml
uw:
  webot:
    enabled: true
    max-sessions: 8                 # 同时打开的会话上限；每个会话约 340 MB
    acquire-timeout: 60s            # 达到上限时等待名额的时长，超时抛 WebotException
    idle-timeout: 15m               # 会话没有提交代码块多久自动关闭，0 表示不关闭
    session:
      run-timeout: 15m              # 代码块的兜底超时
      action-timeout: 30s           # Playwright 调用默认超时
      max-tabs: 20
      open-timeout: 60s             # 打开会话（起驱动与浏览器）的超时
    browser:
      channel: shell                # shell | chromium（完整版无头，每会话多约 370 MB）
      headless: true
      args: []
      no-sandbox: false             # 容器里以 root 运行时设为 true
    evidence:
      dir: /data/webot/evidence    # 默认是系统临时目录下的 uw-webot/evidence
    captcha:
      chain: [local, capsolver, twocaptcha]   # 尝试顺序
      solve-timeout: 3m             # 一次求解的总时间预算
      poll-interval: 5s             # 云端异步任务的轮询间隔
      breaker-timeout: 5m           # 云端服务熔断时长
      local:
        enabled: true
        model-dir: /data/webot/ddddocr        # 放 common_old.onnx；模型缺失时图形码落到云端，滑块定位不受影响
      providers:
        - { type: capsolver,  api-key: ${CAPSOLVER_KEY} }
        - { type: twocaptcha, api-key: ${TWOCAPTCHA_KEY} }
    proxy:
      max-failures: 3               # 连续失败多少次进入冷却
      cooldown: 5m
      pools:
        cn-telecom:
          servers:
            - { scheme: http, host: 1.2.3.4, port: 8080, username: u, password: p }
    intervention:
      timeout: 10m                # 等人答复的最长时间
```

`captcha.chain` 为空时按"本地、配置里的云端平台、调用方注册的求解器"的顺序尝试。

## 13. 包结构

模块 `uw-webot`，包 `uw.webot`。

```
uw.webot
│   （根包）     WebotManager, WebotSession, WebotTab, WebotSessionConfig, WebotSessionCode, WebotSessionConsumer
├── conf/        UwWebotProperties, UwWebotAutoConfiguration
├── exception/   WebotException, WebotTimeoutException, WebotClosedException, WebotUncertainException, WebotCaptchaUnsolvableException
├── profile/     WebotDeviceProfile, WebotFingerprintScript
├── proxy/       WebotProxyEndpoint, WebotProxyPool, WebotProxyErrors
├── human/       WebotHuman, WebotAwait
├── captcha/     WebotCaptcha（会话工具）, CaptchaSolver, CaptchaChain, CaptchaKind, WebotTokenTask, WebotTokenSolution, WebotSliderSolution
│   ├── local/   LocalCaptchaSolver, DdddocrOcr, SliderGapLocator, ImageOps（无模型时只做滑块定位）
│   └── cloud/   CloudCaptchaSolver, CapsolverSolver, TwoCaptchaSolver
├── otp/         WebotOtpProvider
└── intervene/   WebotIntervene, WebotInterventionChannel, WebotInterventionRequest
```

与原实现的对应关系：`BrowserBotPool` / `BrowserGroup` / `BrowserInstance` 已删除，没有对应物；`BrowserTab` 对应 `WebotTab`；`BrowserConfig` 并入 `WebotDeviceProfile` 与 `WebotSessionConfig`；两个验证码平台实现重写为 `CloudCaptchaSolver` 的子类。

`uw-webot` 是库模块，没有可执行入口，不带 `Dockerfile`。使用方的镜像用 `mcr.microsoft.com/playwright/java:v1.65.2` 作基础镜像。

## 14. 依赖与 Playwright 1.65.2

- Playwright 版本由根 pom dependencyManagement 统一管在 1.65.2（原实现的 1.61.0 一并替换）。
- 排除 Playwright 自带的 `slf4j-simple`，日志走应用自身的 slf4j。
- Playwright 的传递依赖：gson、jspecify、Java-WebSocket、opentest4j、junit-jupiter-params、driver、driver-bundle。
- `driver-bundle` 体积 230 MB（内含五个平台的 Node），镜像分层时注意。
- 浏览器二进制随版本变化（1.65.2 对应 Chromium 159，无头壳构建号 1255）。Playwright 启动驱动时会清理"没有客户端引用"的浏览器版本；一台机器上有多个工具共用缓存时，设 `PLAYWRIGHT_SKIP_BROWSER_GC=1`，或各用各的 `PLAYWRIGHT_BROWSERS_PATH`。
- 新下载的浏览器二进制首次启动很慢：本机首次运行时前 9 次打开会话都在 30 秒超时上失败，约 4.5 分钟后才正常。部署后第一次启动预留时间，或先把浏览器预热一遍。

## 15. 验证

测试都在模块内，`mvn test` 默认跑不依赖浏览器的 61 个单元测试（含 3 个本地 OCR）。

| 类别 | 数量 | 内容 |
|---|---|---|
| 单元测试（默认运行） | 58 | 设备档案确定性与脚本内容、代理端点与错误分类、代理池冷却恢复、求解链顺序与回退、Capsolver 与 2Captcha 的请求格式 / 轮询 / 熔断（对着本地替身服务）、滑块缺口定位（合成图）、自动配置装配与链排序 |
| 本地 OCR 准确率（需 `WEBOT_MODEL_DIR`） | 3 | 200 张合成图形码的识别准确率、透明背景合成、坏数据 |
| 真实浏览器（需 `WEBOT_BROWSER_TEST=1`） | 44 | 取值与指纹、4 页签 × 25 次并发操作、同页签不交错、页签上限与关闭、登录态导入导出、换代理、卡死代码块收尾、同页签锁等待超时、执行中关闭、名额上限、空闲回收、`step` / `commit`、拟人操作、条件等待、图形码与滑块全流程、令牌回填、取码、人工介入 |

真实浏览器测试必须在隔离环境里跑：

```bash
PLAYWRIGHT_BROWSERS_PATH=/path/to/isolated PLAYWRIGHT_SKIP_BROWSER_GC=1 \
WEBOT_BROWSER_TEST=1 WEBOT_MODEL_DIR=/path/to/ddddocr \
mvn -pl uw-webot -am test -Dtest='uw.webot.**'
```

本机结果：92 个全部通过（单元 53、本地 OCR 3、真实浏览器 36），真实浏览器部分约 68 秒，跑完后没有残留的驱动或浏览器进程。

## 16. 裁决记录

实现按当时的推荐落地：

| # | 问题 | 落地 |
|---|---|---|
| 1 | 取消浏览器进程池 | 取消 |
| 2 | 默认无头模式 | 无头壳 + 补丁脚本 + CDP 下发 UA-CH；检测严格的站点单独配 `chromium` |
| 3 | 本地验证码识别是否纳入 | 纳入并默认启用；模型免费、识别不出时自动落到云端，没有理由关掉 |
| 4 | 云端平台 | Capsolver 主、2Captcha 回退；CapMonster 未接入 |
| 5 | 大模型验证码实现 | 不做，留扩展点 |
| 6 | 人工介入通道 | 只定接口，通道由程序实现 |
| 7 | `step` / `commit` 是否保留 | 保留为可选，下单场景用 `commit` |

## 17. 实测结果与未验证项

已实测（1.65.2，本机）：

| 项 | 结果 |
|---|---|
| JVM 被 `kill -9` 后进程是否残留 | 运行中驱动与浏览器共 5 个进程，强杀后 1 秒内全部消失 |
| 页面脚本死循环时会话能否收尾 | 代码块超时后会话在 0.05–0.5 秒内关闭，会话线程结束，没有残留进程 |
| 执行中主动 `close()` | 同上，名额随即释放，可以再开会话 |
| 排除 `slf4j-simple` | 正常，无多绑定告警 |
| 本地 OCR | 200 张合成字母数字码（含大小写与 0/O、1/l/I 这类易混字符）：整串完全正确 166 张（83%），按字符 94.6%。约 1.6 秒跑完 200 张 |
| 滑块缺口定位 | 合成图 5 个位置全部命中（误差 ≤ 2 像素）；真实浏览器里在缺口 40 / 137 / 230 三个位置拖动都被页面判定通过 |
| 指纹 | UA、品牌列表、平台、语言、CPU 核数、内存、WebGL 渲染器、webdriver、`window.chrome`、插件数都与设备档案一致，没有 `HeadlessChrome` |

没有验证：

| 项 | 说明 |
|---|---|
| 本地 OCR 在目标站点验证码上的准确率 | 测的是合成图。目标站点的字体、干扰方式不同，准确率会不一样，需要在真实样本上再测 |
| 补丁脚本对真实检测的效果 | 只验证了各项取值，没有拿检测服务或目标站点测登录成功率 |
| 带代理求解令牌类验证码 | 两个平台的请求格式对着本地替身测过，没有用真实密钥和真实站点跑过 |
| `channel=chromium` 档 | 没有测试覆盖 |
| 无头壳以外平台的首次启动耗时 | 只在本机观察到新二进制首次启动很慢 |
