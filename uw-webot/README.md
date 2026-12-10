# uw-webot

登录态的 UI 自动化框架：给没有接口的系统用——登录、刷新订单列表、通过界面下单。基于 Playwright Java 1.65.2。

- **会话为中心**：一个 `WebotSession` 是一个账号实例的一次登录环境，独占一个线程、一个驱动进程、一个浏览器进程。没有浏览器进程池。
- **代理随时可换**：代理是会话级设置，`switchProxy` 换代理时登录态带过去。
- **命名**：对外类都带 `Webot` 前缀（`WebotHuman`、`WebotAwait`、`WebotCaptcha`、`WebotIntervene`、`WebotProxyPool`、异常类等全部对外类），业务代码里不会和别的同名类撞。
- **验证码**：图形码与滑块先本地识别（免费、不出网），解不了再走云端（Capsolver 主、2Captcha 回退）；令牌类走云端。自己的实现注册为 Spring Bean 即接入。
- **不卡死**：代码块超时、会话线程卡住、JVM 被强杀，都有确定的收尾。

设计依据与实测见 [docs/DESIGN-261209-webot-redesign-v2.md](docs/DESIGN-261209-webot-redesign-v2.md)。

常见场景的可运行示例（登录态复用、翻页采集、界面下单与对账、验证码、短信码、人工介入、代理切换、多页签多账号、常驻会话定时刷新、多账号登录态池）在示例工程 [`uw-webot-test`](../../uw-webot-test/README.md)。

## 目录

- [依赖](#依赖)
- [快速开始](#快速开始)
- [提交代码：run 与 exec](#提交代码run-与-exec)
- [页签](#页签)
- [登录态与代理](#登录态与代理)
- [拟人操作与等待](#拟人操作与等待)
- [验证码](#验证码)
- [短信 / 邮件码与人工介入](#短信--邮件码与人工介入)
- [step 与 commit](#step-与-commit)
- [空闲回收](#空闲回收)
- [场景化使用范例](#场景化使用范例)
- [配置](#配置)
- [异常](#异常)
- [扩展点](#扩展点)
- [包结构](#包结构)
- [运行环境注意](#运行环境注意)

## 依赖

```xml

<dependency>
    <groupId>pub.xili</groupId>
    <artifactId>uw-webot</artifactId>
    <version>${uw-webot.version}</version>
</dependency>

```

引入即自动装配 `WebotManager`（`uw.webot.enabled=false` 关闭）。业务里不用注入任何东西：开会话是静态的 `WebotManager.open`，操作页面是 `WebotHuman` / `WebotAwait` / `WebotCaptcha` 的静态方法。本地验证码识别需要把 ddddocr 安装包里的 `common_old.onnx` 放到 `uw.webot.captcha.local.model-dir`，模块不带模型；没有模型时图形码落到云端，滑块定位不受影响。

## 快速开始

```java
public List<String> listOrders(String instanceKey) {
    try (WebotSession session = WebotManager.open(instanceKey)) {
        WebotTab tab = session.mainTab();
        tab.exec(p -> p.navigate(loginUrl));
        return tab.run(p -> p.locator(".order-row").allInnerTexts());
    }
}
```

`open()` 返回时会话已就绪。用完必须 `close()`（一个会话约 340 MB），推荐 try-with-resources。需要指定代理、设备档案、已保存的登录态时用 `WebotSessionConfig`：

```java
WebotSession session = WebotManager.open(new WebotSessionConfig("erp/alice",
        WebotDeviceProfile.of("erp/alice", "zh-CN", "Asia/Shanghai"),
        new WebotProxyEndpoint("http", "1.2.3.4", 8080, "u", "p"),
        savedStateJson));
```

## 提交代码：run 与 exec

```java
String title = tab.run(p -> p.title());              // run：有返回值，代码块 return 什么就返回什么
List<String> rows = tab.run(p -> p.locator(".row").allInnerTexts());
tab.exec(p -> p.locator("#next").click());           // exec：无返回值
String html = tab.run(Duration.ofSeconds(5), p -> p.content());   // 指定超时，不指定用 run-timeout
```

- 代码块里就是普通的 Playwright 调用。任何线程都可以提交；同一会话的代码块排队执行，同一页签的不交错，不同页签之间交错。
- `run` 与 `exec` 是两个名字：`tab.run(p -> p.navigate(url))` 这种单表达式写法同时满足两种函数接口，重载会歧义。
- 代码块只提交到页签上：操作主页签就写 `session.mainTab().exec(...)`。
- `page.evaluate` 返回的数值先转 `Number` 再取值（`Integer` 与 `Long` 都可能出现）。
- `Page`、`Locator` 对象只在代码块内部有效，不要带出去。
- 代码块要短，不要在里面写长循环等待。等待用 [`WebotAwait`](#拟人操作与等待)。
- 代码块抛出的异常原样抛给调用方。代码块不能抛受检异常（Playwright 的 API 都是运行时异常）。

## 页签

```java
WebotTab tab2 = session.newTab();        // 上限 session.max-tabs，超出抛 WebotException
try (tab2) {
    tab2.exec(p -> p.navigate(stockUrl));
    String stock = tab2.run(p -> p.locator("#stock").innerText());
}
List<WebotTab> open = session.tabs();
```

页签句柄可以在任何地方、任何线程使用。`tab.close()` 之后句柄不可再用。

## 登录态与代理

```java
String state = session.exportState();    // storageState JSON，含登录凭据，按敏感数据保存
session.importState(state);
session.switchUser("zhangsan", stateOfZhangsan);   // 换账号：同一个驱动和浏览器里换成另一个账号的登录态与设备档案

WebotProxyPool pool = WebotProxyPool.get("cn-telecom");
WebotProxyEndpoint proxy = pool.next();
try {
    session.mainTab().exec(p -> p.navigate(ordersUrl));
    pool.reportSuccess(proxy);
} catch (PlaywrightException e) {
    if (WebotProxyErrors.isProxyFailure(e)) {           // 代理不通
        pool.reportFailure(proxy);                 // 连续失败达上限后进入冷却
        session.switchProxy(pool.next());          // 换代理，登录态带过去
    }
}
```

- `switchProxy(null)` 改为直连。
- `switchUser(instanceKey, state)` 换账号：不新起驱动和浏览器，只按新账号的实例标识重建设备档案、带上新登录态重建 Context（实测每次几十毫秒，重开会话约三百多毫秒）。代理保持不变；页面变空白页，由调用方重新打开要去的地址。
- 换代理、导入登录态都会重建 Context：页签句柄不变，页面自动导航回原来的地址（`tab.getUrl()` 可随时读当前地址）；新代理不通时导航失败，页面停在空白页。新 Context 建不起来（登录态 JSON 不合法、代理不合法）时会话随之关闭并抛 `WebotException`。
- 带认证的 SOCKS 浏览器不支持，`WebotProxyEndpoint.validate()` 直接报错。
- 设备档案按实例标识确定生成（UA、平台、屏幕、语言、时区、硬件信息），同一实例每次相同。需要按代理所在地指定语言时区时自己建 `WebotDeviceProfile` 传入。

## 拟人操作与等待

```java
WebotHuman.fill(tab, "#username", user);
WebotHuman.click(tab, "#login");
WebotHuman.press(tab, "Enter");
WebotHuman.drag(tab, "#handle", 180, 0);       // 相对位移，向右 180 像素
WebotHuman.select(tab, "#city", "杭州");        // 原生下拉框按显示文字选；自定义下拉用 click 点开再点选项
WebotHuman.upload(tab, "#attach", Path.of("/data/invoice.pdf"));   // 上传文件

Path file = tab.download("#export", Path.of("/data/orders.xlsx"), Duration.ofSeconds(120));   // 点击导出并保存下载的文件

WebotAwait.visible(tab, "#userMenu", Duration.ofSeconds(15));
WebotAwait.until(tab, "列表加载完", p -> p.locator(".order-row").count() > 0, Duration.ofSeconds(20));
```

- 每个动作由多次很短的代码块组成，抖动与间隔在调用方线程上等待，不占用会话线程，其他页签照常执行。
- 都是静态方法，第一个参数是页签。目标直接给 CSS 选择器；需要按角色、文字或 iframe 定位时给 `p -> p.getByRole(...)`。
- 没有拟人方法的动作直接写 Playwright：`tab.exec(p -> p.locator("#x").hover())`。
- 等待超时抛 `WebotTimeoutException`。`download` 超时（元素等不到可点，或点击后没有下载开始）也抛它，会话不受影响；超时里留给"等元素可点"的最多占四分之一，所以别给得太短。

## 验证码

```java
// 都是静态方法，直接调；求解链由配置装配

// 图形码：识别、填入、提交，没通过就换一张重来，默认 3 次
boolean passed = WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captchaImg",
        "#captchaInput", "#submit", "#refresh", "#userMenu"));   // 出现 #userMenu 即通过

// 滑块：定位缺口、拖动
boolean ok = WebotCaptcha.solveSlider(tab, new WebotCaptcha.SliderCaptcha("#bg",
        "#piece", "#handle", p -> "ok".equals(p.locator("#result").innerText())));

// 只取结果，不动页面
String text = WebotCaptcha.recognizeImage(tab, "#captchaImg");
WebotSliderSolution gap = WebotCaptcha.locateSliderGap(tab, "#bg", "#piece");
int angle = WebotCaptcha.rotateAngle(tab, "#rotateImg");

// 令牌类：reCaptcha v2/v3、Turnstile、GeeTest
String token = WebotCaptcha.solveToken(tab, WebotTokenTask.turnstile(pageUrl, siteKey));
String recaptcha = WebotCaptcha.solveToken(tab, WebotTokenTask.recaptchaV2(pageUrl, siteKey));
String v3 = WebotCaptcha.solveToken(tab, WebotTokenTask.recaptchaV3(pageUrl, siteKey, "login", 0.7));
String gee = WebotCaptcha.solveToken(tab, WebotTokenTask.geeTest(pageUrl, gt, challenge));
WebotCaptcha.injectToken(tab, token);            // 写进页面上的隐藏响应框
```

- `passed` 是程序给出的"站点是否接受"的判断，在页签上执行。站点校验是异步的，框架最多等 3 秒。
- 通过的标志直接给选择器更省事：`new WebotCaptcha.ImageCaptcha("#captchaImg", "#code", "#submit", "#refresh", "#userMenu")`，页面上出现匹配的可见元素即通过；CSS 选择器与文本选择器（如 `text=验证通过`，精确匹配写 `text="验证通过"`）都行，写错了抛 `WebotException`。滑块同理。
- 求解链按 `uw.webot.captcha.chain` 的顺序尝试，前一个失败才换下一个；全部失败抛 `WebotCaptchaUnsolvableException`。
- 令牌任务没带代理时自动用会话当前的代理。

## 短信 / 邮件码与人工介入

```java
@Autowired
private WebotOtpProvider mailOtpProvider;                                            // 自己实现的邮件码来源

String code = session.otp(mailOtpProvider, Duration.ofSeconds(60));   // 取不到就每 2 秒再取，超时抛异常
String answer = session.intervene().ask(tab, "滑块解不开，请手动处理后答复");   // 请人处理页面，答复"好了"即继续
String code = session.intervene().ask(tab, "请提供短信验证码");           // 请人答复一段文本
```

`WebotOtpProvider` 与 `WebotInterventionChannel` 都需要程序实现。取码来源在调用时传给 `session.otp`，不用注册，一个项目可以有多个；人工介入通道要注册为 Spring Bean，框架把请求发给每一个。人工介入请求带着给定页签当时的截图（`WebotInterventionRequest.getEvidence()`，文件路径），答复时在任意线程调用 `WebotInterventionRequest.answer(content)`，第一次答复有效。

## 空闲回收

`idle-timeout` 到了，管理器会关掉空闲的会话，释放线程、驱动和浏览器。三种会话不算空闲：

- 打开之后还没提交过代码块的；
- 正在执行代码块的；
- 正在等代码块之外的事情的：`session.otp`、`intervene().ask` 内部已经带上；调用方自己的长等待（等外部审批、等文件生成）包一层 `session.waitingOn(() -> ...)`。

不包的等待（自己 `Thread.sleep` 很久）超过 `idle-timeout` 会被回收，这是"忘了关会话"的兜底。

## step 与 commit

```java
tab.execStep("打开订单页", p -> p.navigate(ordersUrl));
try {
    tab.commit("提交订单", p -> WebotHuman.click(tab, "#submit"));
} catch (WebotUncertainException e) {
    // 操作可能已经生效：先对账，再决定是否重发
}
```

- `step` / `execStep`：成功打一行日志，失败时整页截图。
- `commit`：不重试，前后各截一张图。提交已经开始、结果回来之前会话被关闭（代码块卡死超时）或浏览器连接断开，操作可能已生效，抛 `WebotUncertainException`。
- 截图落到 `uw.webot.evidence.dir/日期/实例标识/时间戳-步骤名[-结果].png`：`step` 失败时带 `-failed`，`commit` 提交前带 `-before`、成功后带 `-after`、失败时带 `-failed`。结果未知时会话已经没了，截不到图。

## 用录制器找选择器

Playwright 自带的录制器能输出 Java 代码，拿它把选择器和操作顺序找出来，再用 `script/codegen2webot.py` 转成 webot 的写法：

```bash
mvn exec:java -e -D exec.mainClass=com.microsoft.playwright.CLI -D exec.args="codegen --target java -o recorded.java https://erp.example.com/login"
```

```bash
python3 script/codegen2webot.py recorded.java -o converted.java
```

转出来的是方法体，外面套上 `try (WebotSession session = WebotManager.open(instanceKey)) { ... }`。对应关系：

| 录制器输出 | 转成 |
|---|---|
| `page.navigate(url)` | `tab.execStep("打开 …", p -> p.navigate(url))` |
| `locator("css")` 的 `click` / `fill` / `press` / `selectOption` / `setInputFiles` | `WebotHuman.click / fill / press / select / upload(tab, "css", ...)` |
| `getByRole(...)` 这类定位 | 原样保留，写成 `p -> p.getByRole(...)` 当目标 |
| `assertThat(...).isVisible()` 等 | `WebotAwait.visible / hidden / textPresent / until` |
| hover、check、带修饰键的点击等 | `tab.exec(p -> 原语句)` |
| 触发下载 | `tab.download(选择器, Path.of("download"), 超时)`，保存位置自己改 |
| `waitForTimeout`、`waitForLoadState` | 丢掉，留一行注释 |
| 弹出新窗口、系统弹窗、转不了的语句 | 留 `// TODO`，文件末尾汇总数量 |

转完必须通读一遍：登录换成自己的站点操作类，密码不要留在录制文件里；`hasText` 断言转成了整页的 `textPresent`，比原来的断言宽松。

## 场景化使用范例

每个场景都是能直接用的完整写法，括号里是对应的可运行示例（在 [`uw-webot-test`](../../uw-webot-test/README.md)）。写业务代码的套路：一个目标系统写一个站点操作类（收拢选择器与登录），业务流程里"打开会话 → 操作页面 → 处理结局 → 关闭会话"。

### 登录并保存登录态，下次免登录

```java
public String loginAndSaveState(String instanceKey, String user, String pass) {
    try (WebotSession session = WebotManager.open(instanceKey)) {
        WebotTab tab = session.mainTab();
        tab.execStep("打开登录页", p -> p.navigate("https://erp.example.com/login"));
        WebotAwait.visible(tab, "#loginForm", Duration.ofSeconds(15));
        WebotHuman.fill(tab, "#username", user);
        WebotHuman.fill(tab, "#password", pass);
        WebotHuman.click(tab, "#submit");
        // 成功与失败的标志一起等，哪个先出现算哪个
        WebotAwait.until(tab, "登录完成", p -> p.locator("#orderTable").count() > 0
                || p.locator("#loginError").innerText().length() > 0, Duration.ofSeconds(20));
        String error = tab.run(p -> p.locator("#loginError").count() > 0 ? p.locator("#loginError").innerText() : "");
        if (!error.isEmpty()) {
            throw new IllegalStateException("登录失败: " + error);
        }
        return session.exportState();                 // 交给业务保存（含凭据，按敏感数据存）
    }
}

// 下次带着登录态开会话，不用再登录；过期时能从页面上看出来，重新登录即可
try (WebotSession session = WebotManager.open(new WebotSessionConfig(instanceKey, null, null, savedState))) {
    WebotTab tab = session.mainTab();
    tab.exec(p -> p.navigate("https://erp.example.com/orders"));
    WebotAwait.until(tab, "页面就绪", p -> p.locator("#orderTable").count() > 0 || p.locator("#loginForm").count() > 0,
            Duration.ofSeconds(15));
    boolean loggedIn = tab.run(p -> p.locator("#orderTable").count()) > 0;
}
```

（示例 `login-state`，站点操作类 `ErpSite.login` / `isLoggedIn`）

### 翻页采集列表

```java
try (WebotSession session = WebotManager.open(instanceKey)) {
    WebotTab tab = session.mainTab();
    List<List<String>> all = new ArrayList<>();
    for (int page = 1; ; page++) {
        tab.execStep("打开订单第 " + page + " 页", p -> p.navigate("https://erp.example.com/orders?page=" + page));
        WebotAwait.visible(tab, "#orderTable", Duration.ofSeconds(15));
        // 整张表用一段 JS 一次取出，不要逐格取
        all.addAll(tab.run(p -> p.locator("#orderTable tbody tr")
                .evaluateAll("rows => rows.map(r => Array.from(r.cells).map(c => c.innerText.trim()))")));
        boolean hasNext = tab.run(p -> p.locator("#next").isEnabled());
        if (!hasNext) {
            break;
        }
    }
    return all;
}
```

（示例 `scrape`）

### 界面下单与对账

下单、支付这类提交操作走 `commit`：不重试，前后各截一张图。拿不到确定结果时不要直接重发，先按下单时写进目标系统的申请单号对账。

```java
String orderNo;
try {
    tab.execStep("填写新订单", p -> fillNewOrder(p, order));       // 申请单号写进备注，作为对账依据
    tab.commit("提交订单", p -> WebotHuman.click(tab, "#submit"));
    WebotAwait.visible(tab, "#orderNo", Duration.ofSeconds(10));
    orderNo = tab.run(p -> p.locator("#orderNo").innerText());
} catch (WebotUncertainException e) {
    // 结果未知，会话已不可用：重新开会话，按申请单号查订单；查到了就是成功
    orderNo = findOrderByRequestNo(requestNo);
}
```

（示例 `order`，`lose=true` 演示提交后响应丢失走对账）

### 过验证码登录

```java
WebotTab tab = session.mainTab();
WebotHuman.fill(tab, "#username", user);
WebotHuman.fill(tab, "#password", pass);

// 图形码：识别、填入、点提交，没通过就换一张重来（默认 3 次）
boolean passed = WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captchaImg", "#captchaInput",
        "#check", "#refresh", p -> "ok".equals(p.locator("#status").innerText())));

// 滑块：定位缺口、拖动
boolean slid = WebotCaptcha.solveSlider(tab, new WebotCaptcha.SliderCaptcha("#bg", "#piece", "#thumb",
        p -> "ok".equals(p.locator("#status").innerText())));

// reCaptcha、Turnstile 这类令牌验证：云端求解后写进页面的隐藏响应框
String token = WebotCaptcha.solveToken(tab, WebotTokenTask.turnstile(pageUrl, siteKey));
WebotCaptcha.injectToken(tab, token);
```

`passed` 由程序判断"站点是否接受"。求解链 `uw.webot.captcha.chain` 前一个失败才换下一个，全失败抛 `WebotCaptchaUnsolvableException`——接住它转人工即可。（示例 `captcha`）

### 短信 / 邮件验证码登录

```java
WebotHuman.click(tab, "#send");
WebotAwait.textPresent(tab, "验证码已发送", Duration.ofSeconds(10));
String code;
try {
    // 向 WebotOtpProvider 取码（自己实现，调用时传入），没取到每 2 秒再取，超时抛 WebotTimeoutException
    code = session.otp(smsOtpProvider, Duration.ofSeconds(60));
} catch (WebotTimeoutException e) {
    code = session.intervene().ask(tab, "短信验证码迟迟未到，请提供收到的验证码");    // 一直没到：转人工
}
WebotHuman.fill(tab, "#code", code);
WebotHuman.click(tab, "#submit");
```

（示例 `otp`）

### 需要人确认时转人工

金额超过上限、验证码解不开、页面出现没见过的情况——发一个人工介入请求并等答复。请求带当前页签的截图，答复可以是任意文本，由程序解释。

```java
if (amount > AUTO_LIMIT) {
    String answer = session.intervene().ask(tab, "订单金额 " + amount + " 元超过上限，申请单号 " + requestNo
            + "。请答复 approve 或 reject");
    if (!"approve".equalsIgnoreCase(answer.trim())) {
        return "rejected";
    }
}
// 请人直接处理完页面再答复，用的也是同一个方法：String done = session.intervene().ask(tab, "滑块解不开，请处理后答复");
```

通道由程序实现，注册为 Spring Bean；只负责送达，答复时在任意线程调 `request.answer(...)`：

```java
@Service
public class ImInterventionChannel implements WebotInterventionChannel {
    @Override
    public void send(WebotInterventionRequest request) {
        im.push(request.getInstanceKey(), request.getReason(), request.getEvidence());   // evidence 是截图文件路径
    }
}

// 收到人的答复时（任意线程）：request.answer("approve");
```

没注册通道时调用直接抛 `WebotException`；超时无人答复抛 `WebotTimeoutException`。（示例 `approve`）

### 代理不通就换

```java
WebotProxyPool pool = WebotProxyPool.get("cn-telecom");        // 配置在 uw.webot.proxy.pools.cn-telecom
WebotProxyEndpoint proxy = pool.next();                      // 全部在冷却时返回 null，即直连
try (WebotSession session = WebotManager.open(new WebotSessionConfig(instanceKey, null, proxy, null))) {
    WebotTab tab = session.mainTab();
    for (int attempt = 1; attempt <= 3; attempt++) {
        try {
            tab.execStep("打开订单页", p -> p.navigate(ordersUrl));
            WebotAwait.visible(tab, "#orderTable", Duration.ofSeconds(15));
            pool.reportSuccess(session.proxy());
            break;
        } catch (PlaywrightException e) {
            if (!WebotProxyErrors.isProxyFailure(e)) {
                throw e;
            }
            pool.reportFailure(session.proxy());         // 连续失败达上限进入冷却
            session.switchProxy(pool.next());           // 换下一个；登录态带过去，页面自动导航回原地址
        }
    }
}
```

（示例 `proxy`）

### 浏览器常驻，隔一段时间刷新一次

```java
try (WebotSession session = WebotManager.open(instanceKey)) {
    WebotTab tab = session.mainTab();
    erp.openOrders(tab);
    while (running) {
        tab.execStep("刷新", p -> p.reload());
        List<Order> orders = erp.readOrders(tab);
        // 间隔短于 idle-timeout：每次提交代码块都会刷新活动时间，不会被回收
        WebotAwait.pause(Duration.ofMinutes(5).toMillis());
    }
}
```

（示例 `watch`）

- 两次操作之间的间隔比 `idle-timeout` 短就会一直留着。中间要等一段比 `idle-timeout` 更长的时间（等外部任务），用 `session.waitingOn(() -> ...)` 把等待包起来。

### 多个账号轮流用，每次操作换一个账号

```java
// 第一阶段：每个账号登录一次，登录态按账号存进库或 Redis（会话用完就关，不留浏览器）
Map<String, String> states = loginEachAccount(accounts);

// 第二阶段：一个会话、一个驱动、一个浏览器，每次操作换一个账号
try (WebotSession session = WebotManager.open(accounts.get(0))) {
    WebotTab tab = session.mainTab();
    for (String user : accounts) {
        session.switchUser(user, states.get(user));      // 只重建 Context，不新起驱动和浏览器
        if (!erp.isLoggedIn(tab)) {
            erp.login(tab, user);
            states.put(user, session.exportState());      // 登录态过期了：重新登录并存回去
        }
        erp.readOrders(tab);
    }
}
```

（示例 `state-pool`，报告里有 `switchUser` 与"关掉会话重开"的耗时对照）

- 账号再多也不需要常驻浏览器：登录态是一个 JSON 字符串，用时才带上去。
- 换完账号页面是空白页，要重新打开地址。

### 多页签、多账号并发

同一会话的不同页签可以同时工作（代码块交错执行，登录态共享）；不同账号各开一个会话，各自有独立的线程与浏览器。

```java
// 一个会话里两个页签同时读
try (WebotSession session = WebotManager.open(instanceKey)) {
    WebotTab ordersTab = session.mainTab();
    WebotTab stockTab = session.newTab();
    try (stockTab) {
        CompletableFuture<List<String>> orders = CompletableFuture.supplyAsync(() -> readOrders(ordersTab));
        CompletableFuture<List<String>> stock = CompletableFuture.supplyAsync(() -> readStock(stockTab));
        report.put("orders", orders.join());
        report.put("stock", stock.join());
        report.put("evidence", ordersTab.captureEvidence("after-scrape"));    // 截图留证，返回文件路径
    }
}

// 多个账号并发：并发数受 max-sessions 限制，达到上限时 open() 会等 acquire-timeout
List<CompletableFuture<Map<String, Object>>> futures = accounts.stream()
        .map(account -> CompletableFuture.supplyAsync(() -> scrape(account)))
        .toList();
```

（示例 `multitab`）

## 配置

```yaml
uw:
  webot:
    enabled: true
    max-sessions: 8               # 同时打开的会话上限，每个约 340 MB
    acquire-timeout: 60s
    idle-timeout: 15m             # 提交过代码块的会话多久没再提交就自动关闭，0 表示不关闭
    session:
      run-timeout: 15m
      action-timeout: 30s
      max-tabs: 20
      open-timeout: 60s
    browser:
      channel: shell              # shell | chromium
      headless: true
      args: []
      no-sandbox: false
    evidence:
      dir: /data/webot/evidence
    captcha:
      chain: [local, capsolver, twocaptcha]
      solve-timeout: 3m
      poll-interval: 5s
      breaker-timeout: 5m
      local:
        enabled: true
        model-dir: /data/webot/ddddocr
      providers:
        - { type: capsolver,  api-key: ${CAPSOLVER_KEY} }
        - { type: twocaptcha, api-key: ${TWOCAPTCHA_KEY} }
    proxy:
      max-failures: 3
      cooldown: 5m
      pools:
        cn-telecom:
          servers:
            - { scheme: http, host: 1.2.3.4, port: 8080, username: u, password: p }
    intervention:
      timeout: 10m
```

## 异常

| 异常 | 含义 | 会话状态 |
|---|---|---|
| `WebotClosedException` | 会话或页签已关闭 | 已关闭，需要重新 `open` |
| `WebotTimeoutException` | 等待超时：代码块、`WebotAwait` 条件、取码、人工介入答复 | 代码块已开始执行才超时的会关闭会话，用 `session.isOpen()` 判断 |
| `WebotUncertainException` | `commit` 的结果未知，先对账再决定是否重发 | 已关闭或浏览器连接已断 |
| `WebotCaptchaUnsolvableException` | 验证码没有解开：没有可用的求解器，或全部失败 | 不受影响 |
| `WebotException` | 其余框架错误：会话名额或页签数已满、打开会话失败、被中断 | 不受影响 |

以上都是 `WebotException` 的子类；代码块里 Playwright 抛出的异常原样抛出。

## 扩展点

注册为 Spring Bean 即接入：

| 接口 | 用途 | 内置实现 |
|---|---|---|
| `CaptchaSolver` | 验证码求解 | `LocalCaptchaSolver`、`CapsolverSolver`、`TwoCaptchaSolver` |
| `WebotOtpProvider` | 短信 / 邮件码来源 | 无 |
| `WebotInterventionChannel` | 人工介入通知通道 | 无 |

## 运行环境注意

- **浏览器缓存**：Playwright 启动驱动时会清理"没有客户端引用"的浏览器版本。一台机器上有多个工具共用 `~/Library/Caches/ms-playwright`（或 Linux 的 `~/.cache/ms-playwright`）时，设 `PLAYWRIGHT_SKIP_BROWSER_GC=1`，或给本模块单独指定 `PLAYWRIGHT_BROWSERS_PATH`。
- **首次启动**：新下载的浏览器二进制首次启动很慢，部署后先预热一遍。
- **测试**：`mvn test` 默认只跑不依赖浏览器与模型的单元测试。真实浏览器测试需要 `WEBOT_BROWSER_TEST=1`，本地 OCR 测试需要 `WEBOT_MODEL_DIR`，运行方式见设计文档 §15。

## 包结构

| 包 | 内容 |
|---|---|
| `uw.webot` | `WebotManager`、`WebotSession`、`WebotTab`、`WebotSessionConfig`、代码块接口 `WebotSessionCode` / `WebotSessionConsumer` |
| `uw.webot.captcha` | `WebotCaptcha`、`CaptchaChain`、`CaptchaSolver` 及其入参出参；`local`（ddddocr 识别、缺口定位）、`cloud`（Capsolver、2Captcha） |
| `uw.webot.human` | `WebotHuman` 拟人操作、`WebotAwait` 条件等待 |
| `uw.webot.intervene` | 人工介入：`WebotIntervene`、`WebotInterventionChannel`、`WebotInterventionRequest` |
| `uw.webot.otp` | `WebotOtpProvider` |
| `uw.webot.profile` | `WebotDeviceProfile` 设备档案、`WebotFingerprintScript` 指纹脚本 |
| `uw.webot.proxy` | `WebotProxyEndpoint`、`WebotProxyPool`、`WebotProxyErrors` |
| `uw.webot.conf` | 配置与自动装配 |
| `uw.webot.exception` | 5 个异常类 |
