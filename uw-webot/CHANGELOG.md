# uw-webot CHANGELOG

> 浏览器机器人池。历史版本变更见 git 历史；自下一版本起在此登记。

## 1.0.24

- 修复浏览器池并发借页超限：标签页名额改为在 `BrowserGroup.selectBrowserInstance()` 挑选实例时原子占用（`BrowserInstance.tryReserveTab()`），标签页关闭或创建失败时归还（`releaseTab()`）。此前按 `browserTabMap.size()` 判断容量，而标签页初始化完成后才登记，并发借页时同一个浏览器会被超额选中，多出的请求直接抛 `IllegalStateException: Maximum number of tabs reached`，且不会落到第二个浏览器。
- 容量统计口径：`BrowserInstance.getActiveTabCount()` 与组统计里的 `activeTabs` 现在含正在初始化的标签页。
- 新增单测 `BrowserBotPoolTest.testConcurrentAcquireSpillsToNewBrowser`（12 路并发、2 个浏览器 × 5 个标签页：10 个成功、2 个以 `TimeoutException` 拒绝、无 `IllegalStateException`，逐页执行脚本确认页面可用，按所属浏览器断言 5 + 5 分布，关闭后名额归零）；`testConcurrentAcquire` 随修复转为通过。

## Unreleased

- 新增 spring-boot-configuration-processor：IDE 配置补全/校验元数据（编译期注解处理器，无运行时影响）。
