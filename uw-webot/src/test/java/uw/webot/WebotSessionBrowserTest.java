package uw.webot;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.PlaywrightException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import uw.common.util.SystemClock;
import uw.webot.captcha.WebotCaptcha;
import uw.webot.captcha.CaptchaChain;
import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.CaptchaSolver;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.captcha.local.SliderGapLocator;
import uw.webot.conf.UwWebotProperties;
import uw.webot.exception.WebotCaptchaUnsolvableException;
import uw.webot.exception.WebotUncertainException;
import uw.webot.exception.WebotClosedException;
import uw.webot.exception.WebotException;
import uw.webot.exception.WebotTimeoutException;
import uw.webot.human.WebotAwait;
import uw.webot.human.WebotHuman;
import uw.webot.intervene.WebotInterventionRequest;
import uw.webot.otp.WebotOtpProvider;
import uw.webot.profile.WebotDeviceProfile;
import uw.webot.proxy.WebotProxyEndpoint;
import uw.webot.proxy.WebotProxyErrors;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实浏览器的会话测试。需要 1.65.2 的 Chromium 已安装：设置环境变量 WEBOT_BROWSER_TEST=1 才运行。
 * <p>
 * 运行前务必设置 {@code PLAYWRIGHT_SKIP_BROWSER_GC=1} 与独立的 {@code PLAYWRIGHT_BROWSERS_PATH}，
 * 否则驱动启动时会清掉本机共享缓存里其他版本的浏览器。
 * </p>
 */
@EnabledIfEnvironmentVariable(named = "WEBOT_BROWSER_TEST", matches = "1")
class WebotSessionBrowserTest {

    @TempDir
    Path tempDir;

    TestPages pages;

    WebotManager manager;

    List<WebotInterventionRequest> interventions;

    @BeforeEach
    void setUp() throws IOException {
        pages = new TestPages();
        interventions = new CopyOnWriteArrayList<>();
        manager = manager(TestPages.props(tempDir.resolve("evidence").toString()));
    }

    @AfterEach
    void tearDown() {
        manager.close();
        pages.close();
    }

    /**
     * 换一条求解链，之后的验证码测试用它。
     */
    private void useChain(CaptchaChain chain) {
        new WebotCaptcha(chain, Duration.ofSeconds(10));
    }

    private WebotManager manager(UwWebotProperties props) {
        return new WebotManager(props, List.of(interventions::add));
    }

    private static int liveSessionThreads() {
        return (int) Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive() && thread.getName().startsWith("webot-session-")).count();
    }

    // ==================== 会话与代码块 ====================

    @Test
    void testRun_ExpressionLambda_ReturnsValue() {
        try (WebotSession session = WebotManager.open("acct-1")) {
            String title = session.mainTab().run(page -> {
                page.navigate(pages.url("/"));
                return page.title();
            });
            assertEquals("", title);
            long buttons = session.mainTab().run(page -> (long) page.locator("#btn").count());
            assertEquals(1L, buttons);
            String text = session.mainTab().run(page -> page.locator("#btn").innerText());
            assertEquals("Go", text);
        }
    }

    @Test
    void testRun_DefaultFingerprint_HeadlessMarksRemoved() {
        try (WebotSession session = WebotManager.open("acct-fp")) {
            session.mainTab().exec(page -> page.navigate(pages.url("/")));
            @SuppressWarnings("unchecked")
            Map<String, Object> facts = session.mainTab().run(page -> (Map<String, Object>) page.evaluate("""
                    () => ({
                      ua: navigator.userAgent,
                      webdriver: String(navigator.webdriver),
                      chrome: typeof window.chrome,
                      plugins: navigator.plugins.length,
                      languages: navigator.languages.join(','),
                      cores: navigator.hardwareConcurrency,
                      memory: navigator.deviceMemory,
                      platform: navigator.platform,
                      width: window.innerWidth,
                      screenW: window.screen.width,
                      uaData: navigator.userAgentData ? { brands: navigator.userAgentData.brands.map(b => b.brand + '/' + b.version), platform: navigator.userAgentData.platform } : null,
                      gl: (() => { const c = document.createElement('canvas'); const g = c.getContext('webgl'); const e = g.getExtension('WEBGL_debug_renderer_info'); return g.getParameter(e.UNMASKED_RENDERER_WEBGL); })()
                    })"""));
            String ua = (String) facts.get("ua");
            assertFalse(ua.contains("HeadlessChrome"), ua);
            assertTrue(ua.startsWith("Mozilla/5.0"), ua);
            WebotDeviceProfile profile = WebotDeviceProfile.of("acct-fp", null, null);
            assertEquals(profile.userAgent(WebotDeviceProfile.majorOf(ua.replaceFirst(".*Chrome/([\\d.]+).*", "$1"))), ua);
            assertEquals("undefined", String.valueOf(facts.get("webdriver")));
            assertEquals(String.valueOf(profile.hardwareConcurrency()), String.valueOf(facts.get("cores")));
            @SuppressWarnings("unchecked")
            Map<String, Object> uaData = (Map<String, Object>) facts.get("uaData");
            String brands = String.valueOf(uaData.get("brands"));
            assertFalse(brands.contains("HeadlessChrome"), brands);
            assertEquals(profile.uaChPlatform(), String.valueOf(uaData.get("platform")));
            assertEquals(profile.webglRenderer(), facts.get("gl"));
            assertEquals("object", facts.get("chrome"));
            assertEquals(3L, ((Number) facts.get("plugins")).longValue());
            assertEquals("zh-CN,zh,en", facts.get("languages"));
            assertEquals(profile.platform(), facts.get("platform"));
            assertEquals(String.valueOf(profile.deviceMemory()), String.valueOf(facts.get("memory")));
            assertEquals(profile.screenWidth(), ((Number) facts.get("width")).intValue());
        }
    }

    @Test
    void testRun_ExceptionInsideCodeBlock_Propagates() {
        try (WebotSession session = WebotManager.open("acct-err")) {
            PlaywrightException e = assertThrows(PlaywrightException.class,
                    () -> session.mainTab().exec(page -> page.locator("#nothing").click(new Locator.ClickOptions().setTimeout(500))));
            assertTrue(e.getMessage().contains("#nothing"), e.getMessage());
            // 会话没有因此坏掉
            long body = session.mainTab().run(page -> (long) page.locator("body").count());
            assertEquals(1L, body);
        }
    }

    @Test
    void testRun_FourTabsConcurrent_AllOperationsSucceed() throws Exception {
        try (WebotSession session = WebotManager.open("acct-concurrent")) {
            int tabCount = 4;
            int ops = 25;
            ExecutorService pool = Executors.newFixedThreadPool(tabCount);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            List<Exception> errors = new CopyOnWriteArrayList<>();
            try {
                for (int t = 0; t < tabCount; t++) {
                    WebotTab tab = session.newTab();
                    int index = t;
                    futures.add(pool.submit(() -> {
                        start.await();
                        AtomicInteger ok = new AtomicInteger();
                        for (int i = 0; i < ops; i++) {
                            tab.exec(page -> page.navigate(pages.url("/")));
                            long value = tab.run(page -> ((Number) page.evaluate("() => document.querySelectorAll('#btn').length")).longValue());
                            if (value != 1L) {
                                errors.add(new IllegalStateException("tab " + index + " got " + value));
                                break;
                            }
                            int op = i;
                            String marker = tab.run(page -> {
                                page.evaluate("m => { document.getElementById('status').textContent = m; }", m(index, op));
                                return page.locator("#status").innerText();
                            });
                            if (!m(index, i).equals(marker)) {
                                errors.add(new IllegalStateException("tab " + index + " read " + marker));
                                break;
                            }
                            ok.incrementAndGet();
                        }
                        return ok.get();
                    }));
                }
                start.countDown();
                int total = 0;
                for (Future<Integer> future : futures) {
                    total += future.get(120, TimeUnit.SECONDS);
                }
                assertEquals(tabCount * ops, total);
                assertTrue(errors.isEmpty(), errors.toString());
                assertEquals(tabCount + 1, session.tabs().size());
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void testRun_SameTabConcurrent_CodeBlocksDoNotInterleave() throws Exception {
        try (WebotSession session = WebotManager.open("acct-sametab")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            AtomicInteger inside = new AtomicInteger();
            AtomicInteger maxInside = new AtomicInteger();
            int threads = 6;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            try {
                for (int t = 0; t < threads; t++) {
                    futures.add(pool.submit(() -> {
                        start.await();
                        for (int i = 0; i < 15; i++) {
                            tab.exec(page -> {
                                if (inside.incrementAndGet() > 1) {
                                    maxInside.incrementAndGet();
                                }
                                page.evaluate("() => 1 + 1");
                                inside.decrementAndGet();
                            });
                        }
                        return null;
                    }));
                }
                start.countDown();
                for (Future<?> future : futures) {
                    future.get(60, TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals(0, maxInside.get(), "code blocks on one tab interleaved");
        }
    }

    @Test
    void testNewTab_LimitReached_Exception() {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.getSession().setMaxTabs(2);
        WebotManager limited = manager(props);
        try (WebotSession session = WebotManager.open("acct-tabs")) {
            assertNotNull(session.newTab());
            WebotException e = assertThrows(WebotException.class, session::newTab);
            assertTrue(e.getMessage().contains("tab limit 2"), e.getMessage());
        } finally {
            limited.close();
        }
    }

    @Test
    void testTabClose_RemovedAndOthersKeepWorking() {
        try (WebotSession session = WebotManager.open("acct-close")) {
            WebotTab extra = session.newTab();
            extra.exec(page -> page.navigate(pages.url("/")));
            extra.close();
            assertTrue(extra.isClosed());
            assertEquals(1, session.tabs().size());
            assertThrows(WebotClosedException.class, () -> extra.exec(page -> page.navigate(pages.url("/"))));
            extra.close();
            assertEquals("Go", session.mainTab().run(page -> {
                page.navigate(pages.url("/"));
                return page.locator("#btn").innerText();
            }));
        }
    }

    @Test
    void testRun_AfterSessionClose_ClosedException() {
        WebotSession session = WebotManager.open("acct-after");
        session.close();
        assertFalse(session.isOpen());
        assertThrows(WebotClosedException.class, () -> session.mainTab().exec(page -> page.navigate(pages.url("/"))));
        assertThrows(WebotClosedException.class, session::newTab);
        session.close();
    }

    // ==================== 登录态与代理 ====================

    @Test
    void testExportImportState_CookieKept() throws IOException {
        try (WebotSession session = WebotManager.open("acct-state")) {
            session.mainTab().exec(page -> page.navigate(pages.url("/cookie")));
            String state = session.exportState();
            assertTrue(state.contains("abc123"), state);
            Path file = tempDir.resolve("state.json");
            Files.writeString(file, state, StandardCharsets.UTF_8);
            try (WebotSession restored = WebotManager.open(new WebotSessionConfig("acct-state", null, null, Files.readString(file, StandardCharsets.UTF_8)))) {
                String cookie = restored.mainTab().run(page -> {
                    page.navigate(pages.url("/cookie"));
                    return page.locator("#status").innerText();
                });
                assertEquals("sid=abc123", cookie);
            }
        }
    }

    @Test
    void testSwitchProxy_PageRestoredToSameUrl() {
        try (WebotSession session = WebotManager.open("acct-restore")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            WebotAwait.visible(tab, "#btn", Duration.ofSeconds(5));
            WebotTab extra = session.newTab();
            extra.exec(page -> page.navigate(pages.url("/cookie")));
            WebotAwait.visible(extra, "#status", Duration.ofSeconds(5));
            // 没导航过的页签仍是空白页
            WebotTab blank = session.newTab();
            session.switchProxy(null);
            assertEquals(pages.url("/"), tab.getUrl(), "the page is navigated back after the proxy switch");
            assertEquals(pages.url("/cookie"), extra.getUrl());
            WebotAwait.visible(tab, "#btn", Duration.ofSeconds(5));
            assertEquals("Go", tab.run(page -> page.locator("#btn").innerText()));
            assertNull(blank.getUrl());
            extra.close();
            blank.close();
        }
    }

    @Test
    void testImportState_IntoRunningSession_CookieKept() {
        try (WebotSession session = WebotManager.open("acct-import")) {
            session.mainTab().exec(page -> page.navigate(pages.url("/cookie")));
            String state = session.exportState();
            try (WebotSession other = WebotManager.open("acct-import-2")) {
                other.importState(state);
                String cookie = other.mainTab().run(page -> {
                    page.navigate(pages.url("/cookie"));
                    return page.locator("#status").innerText();
                });
                assertEquals("sid=abc123", cookie);
            }
        }
    }

    @Test
    void testSwitchProxy_DeadProxyFails_ThenDirectWorksAndCookieKept() {
        try (WebotSession session = WebotManager.open("acct-proxy")) {
            session.mainTab().exec(page -> page.navigate(pages.url("/cookie")));
            WebotProxyEndpoint dead = new WebotProxyEndpoint("http", "127.0.0.1", 9, null, null);
            session.switchProxy(dead);
            assertEquals(dead, session.proxy());
            PlaywrightException e = assertThrows(PlaywrightException.class,
                    () -> session.mainTab().exec(page -> page.navigate(pages.url("/cookie"))));
            assertTrue(e.getMessage().contains("ERR_PROXY_CONNECTION_FAILED"), e.getMessage());
            assertTrue(WebotProxyErrors.isProxyFailure(e));
            session.switchProxy(null);
            assertNull(session.proxy());
            String cookie = session.mainTab().run(page -> {
                page.navigate(pages.url("/cookie"));
                return page.locator("#status").innerText();
            });
            assertEquals("sid=abc123", cookie);
            assertTrue(session.isOpen());
        }
    }

    // ==================== 超时、容量、空闲回收 ====================

    @Test
    void testRun_StuckCodeBlock_SessionClosedAndThreadEnds() {
        WebotSession session = WebotManager.open("acct-stuck");
        long start = System.nanoTime();
        // 页面脚本死循环：会话线程卡在驱动调用上，普通中断无效
        session.mainTab().exec(page -> page.navigate(pages.url("/")));
        WebotTimeoutException e = assertThrows(WebotTimeoutException.class, () -> session.mainTab().run(Duration.ofMillis(500), page -> {
            page.evaluate("() => { for (;;) {} }");
            return "never";
        }));
        assertFalse(session.isOpen(), "a started code block that overruns must close the session");
        long costMillis = (System.nanoTime() - start) / 1000000;
        assertTrue(costMillis < 25000, "close took " + costMillis + "ms");
        assertFalse(session.isOpen());
        waitUntil(() -> liveSessionThreads() == 0, 15000, "session thread did not terminate");
    }

    @Test
    void testRun_NotStartedCodeBlock_QueuedBehindStuck_SessionClosed() {
        WebotSession session = WebotManager.open("acct-queue");
        WebotTab first = session.newTab();
        WebotTab second = session.newTab();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<WebotTimeoutException> stuck = pool.submit(() -> assertThrows(WebotTimeoutException.class,
                    () -> first.run(Duration.ofMillis(500), page -> {
                        page.evaluate("() => { for (;;) {} }");
                        return null;
                    })));
            Future<Object> waiting = pool.submit(() -> assertThrows(RuntimeException.class,
                    () -> second.run(Duration.ofMillis(600), page -> page.navigate(pages.url("/")))));
            assertNotNull(stuck.get(30, TimeUnit.SECONDS));
            assertNotNull(waiting.get(30, TimeUnit.SECONDS));
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            pool.shutdownNow();
        }
        assertFalse(session.isOpen());
    }

    @Test
    void testRun_LockWaitTimeoutOnSameTab_TimeoutWithoutClosingSession() throws Exception {
        try (WebotSession session = WebotManager.open("acct-lock")) {
            WebotTab tab = session.mainTab();
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<?> holder = pool.submit(() -> assertThrows(RuntimeException.class,
                        () -> tab.run(Duration.ofMillis(1500), page -> {
                            LockSupport.parkNanos(2_500_000_000L);
                            return null;
                        })));
                Thread.sleep(300);
                WebotTimeoutException e = assertThrows(WebotTimeoutException.class,
                        () -> tab.run(Duration.ofMillis(400), page -> page.navigate(pages.url("/"))));
                assertTrue(session.isOpen(), "waiting for the tab lock must not close the session");
                assertTrue(e.getMessage().contains("another code block holds it"), e.getMessage());
                holder.get(30, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void testClose_WhileCodeBlockRunning_SessionEnds() throws Exception {
        WebotSession session = WebotManager.open("acct-closing");
        WebotTab tab = session.mainTab();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> running = pool.submit(() -> assertThrows(RuntimeException.class,
                    () -> tab.exec(page -> page.evaluate("() => { for (;;) {} }"))));
            Thread.sleep(500);
            long start = System.nanoTime();
            session.close();
            long costMillis = (System.nanoTime() - start) / 1000000;
            assertTrue(costMillis < 15000, "close took " + costMillis + "ms");
            running.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertFalse(session.isOpen());
        waitUntil(() -> liveSessionThreads() == 0, 15000, "session thread did not terminate");
        // 名额已释放，可以再开
        try (WebotSession next = WebotManager.open("acct-closing-2")) {
            assertTrue(next.isOpen());
        }
    }

    @Test
    void testOpen_CapacityFull_ExceptionThenSlotReleased() {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.setMaxSessions(1);
        WebotManager small = manager(props);
        try {
            WebotSession first = WebotManager.open("acct-cap-1");
            try {
                WebotException e = assertThrows(WebotException.class, () -> WebotManager.open("acct-cap-2"));
                assertTrue(e.getMessage().contains("session limit 1"), e.getMessage());
            } finally {
                first.close();
            }
            try (WebotSession second = WebotManager.open("acct-cap-2")) {
                assertTrue(second.isOpen());
            }
        } finally {
            small.close();
        }
    }

    @Test
    void testIdle_ReapedAfterIdleTimeout() throws InterruptedException {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.setIdleTimeout(Duration.ofMillis(1200));
        WebotManager reaping = manager(props);
        try {
            WebotSession session = WebotManager.open("acct-idle");
            assertTrue(session.isOpen());
            // 刚打开、还没提交过代码块的会话不算空闲：等过两个回收周期也还开着
            Thread.sleep(3000);
            assertTrue(session.isOpen(), "a fresh session must not be reaped");
            session.mainTab().exec(page -> page.navigate(pages.url("/")));
            waitUntil(() -> !session.isOpen(), 15000, "idle session was not reaped");
            assertFalse(session.isOpen());
        } finally {
            reaping.close();
        }
    }

    @Test
    void testIdle_PeriodicRefresh_KeepsSessionAlive() {
        // 场景：开着浏览器，隔一段时间刷新一次页面。只要间隔短于 idle-timeout 就一直不会被回收
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.setIdleTimeout(Duration.ofMillis(1200));
        WebotManager reaping = manager(props);
        try {
            WebotSession session = WebotManager.open("acct-idle-refresh");
            WebotTab tab = session.mainTab();
            for (int i = 0; i < 8; i++) {
                tab.exec(page -> page.navigate(pages.url("/")));
                WebotAwait.pause(600);
                assertTrue(session.isOpen(), "a session refreshed every 600ms must survive an idle-timeout of 1200ms");
            }
            // 停止刷新之后照常回收
            waitUntil(() -> !session.isOpen(), 15000, "session was not reaped after refreshes stopped");
        } finally {
            reaping.close();
        }
    }

    @Test
    void testIdle_WaitingForInterventionOrOtp_NotReaped() {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.setIdleTimeout(Duration.ofMillis(800));
        props.getIntervention().setTimeout(Duration.ofSeconds(4));
        WebotManager reaping = manager(props);
        try {
            WebotSession session = WebotManager.open("acct-idle-wait");
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            // 没人答复，等了 4 秒（远超 idle-timeout）：会话不能在等待中途被回收
            assertThrows(WebotTimeoutException.class, () -> session.intervene().ask(tab, "nobody will answer"));
            assertTrue(session.isOpen(), "a session waiting for an intervention must not be reaped");
            // 取验证码同理
            assertThrows(WebotTimeoutException.class, () -> session.otp(instanceKey -> null, Duration.ofSeconds(4)));
            assertTrue(session.isOpen(), "a session waiting for an otp must not be reaped");
            // 等完之后照样按空闲回收
            waitUntil(() -> !session.isOpen(), 15000, "idle session was not reaped after its waits ended");
        } finally {
            reaping.close();
        }
    }

    @Test
    void testSwitchUser_SameDriverAndBrowser_IdentityAndStateSwapped() {
        try (WebotSession session = WebotManager.open("acct-switch-a")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/cookie")));
            assertEquals("acct-switch-a", session.getInstanceKey());
            WebotAwait.textPresent(tab, "sid=abc123", Duration.ofSeconds(5));
            // 同一个会话、同一个线程：只换账号
            String thread = session.getName();
            session.switchUser("acct-switch-b", null);
            assertEquals(thread, session.getName());
            assertEquals("acct-switch-b", session.getInstanceKey());
            // 上一个账号的页面不保留，登录态（Cookie）也不带过来
            assertNull(tab.getUrl());
            assertFalse(session.exportState().contains("abc123"), "cookies of the previous user must not carry over");
            // 带着另一个账号的登录态换过去：不用再访问页面，Cookie 就已经在
            try (WebotSession other = WebotManager.open("acct-switch-c")) {
                other.mainTab().exec(page -> page.navigate(pages.url("/cookie")));
                session.switchUser("acct-switch-c", other.exportState());
            }
            assertTrue(session.exportState().contains("abc123"));
            tab.exec(page -> page.navigate(pages.url("/")));
            assertEquals("Go", tab.run(page -> page.locator("#btn").innerText()));
        }
    }

    @Test
    void testImportState_BrokenJson_SessionClosedNotHalfBroken() {
        WebotSession session = WebotManager.open("acct-bad-state");
        WebotTab tab = session.mainTab();
        tab.exec(page -> page.navigate(pages.url("/")));
        WebotException e = assertThrows(WebotException.class, () -> session.importState("{not json"));
        assertTrue(e.getMessage().contains("context rebuild failed"), e.getMessage());
        assertFalse(session.isOpen(), "a session whose context failed to rebuild must not stay open");
        assertThrows(WebotClosedException.class, () -> tab.exec(page -> page.title()));
        // 名额照样归还
        try (WebotSession next = WebotManager.open("acct-after-bad-state")) {
            assertTrue(next.isOpen());
        }
    }

    @Test
    void testOpen_SessionConstructorThrows_SlotReleased() {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.setMaxSessions(1);
        WebotManager limited = manager(props);
        try {
            // NUL 不能出现在路径里：会话对象建到一半就失败，会话线程没有起来
            props.getEvidence().setDir(tempDir.resolve("evidence") + "\u0000bad");
            assertThrows(RuntimeException.class, () -> WebotManager.open("a"));
            props.getEvidence().setDir(tempDir.resolve("evidence").toString());
            try (WebotSession ok = WebotManager.open("b")) {
                assertTrue(ok.isOpen(), "the slot taken by the failed open must be given back");
            }
        } finally {
            limited.close();
        }
    }

    @Test
    void testManagerClose_SessionsClosedAndRejectsOpen() {
        WebotSession first = WebotManager.open("acct-mgr-1");
        WebotSession second = WebotManager.open("acct-mgr-2");
        manager.close();
        assertFalse(first.isOpen());
        assertFalse(second.isOpen());
        assertThrows(WebotException.class, () -> WebotManager.open("acct-mgr-3"));
    }

    @Test
    void testOpen_InvalidProxy_ExceptionAndSlotReleased() {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.setMaxSessions(1);
        WebotManager limited = manager(props);
        try {
            WebotProxyEndpoint bad = new WebotProxyEndpoint("http", " ", 1, null, null);
            assertThrows(WebotException.class, () -> WebotManager.open(new WebotSessionConfig("a", null, bad, null)));
            // 打开失败也会归还名额
            try (WebotSession ok = WebotManager.open("b")) {
                assertTrue(ok.isOpen());
            }
            // 关闭之后名额也归还
            try (WebotSession again = WebotManager.open("c")) {
                assertTrue(again.isOpen());
            }
        } finally {
            limited.close();
        }
    }

    // ==================== 步骤与提交 ====================

    @Test
    void testStep_FailureSavesEvidence_SuccessReturnsValue() {
        try (WebotSession session = WebotManager.open("acct-step")) {
            WebotTab tab = session.mainTab();
            assertThrows(PlaywrightException.class, () -> tab.execStep("open-missing",
                    page -> page.locator("#nothing").click(new Locator.ClickOptions().setTimeout(300))));
            tab.execStep("open", page -> page.navigate(pages.url("/")));
            assertEquals("Go", tab.step("title", page -> page.locator("#btn").innerText()));
            assertEquals(List.of("open-missing-failed"), evidenceNames(), "only the failed step leaves a screenshot");
        }
    }

    @Test
    void testCommit_Success_BeforeAndAfterEvidence() {
        try (WebotSession session = WebotManager.open("acct-commit")) {
            session.mainTab().exec(page -> page.navigate(pages.url("/")));
            session.mainTab().commit("submit-order", page -> page.locator("#btn").click());
            assertEquals(List.of("submit-order-after", "submit-order-before"), evidenceNames());
        }
    }

    @Test
    void testCommit_PageError_OriginalExceptionAndFailedEvidence() {
        try (WebotSession session = WebotManager.open("acct-commit-fail")) {
            session.mainTab().exec(page -> page.navigate(pages.url("/")));
            assertThrows(PlaywrightException.class, () -> session.mainTab().commit("submit-order",
                    page -> page.locator("#nothing").click(new Locator.ClickOptions().setTimeout(300))));
            assertEquals(List.of("submit-order-before", "submit-order-failed"), evidenceNames());
            assertTrue(session.isOpen());
        }
    }

    @Test
    void testCommit_TimeoutWhileRunning_Uncertain() {
        UwWebotProperties props = TestPages.props(tempDir.resolve("evidence").toString());
        props.getSession().setRunTimeout(Duration.ofMillis(500));
        WebotManager shortRun = manager(props);
        WebotSession session = WebotManager.open("acct-uncertain");
        session.mainTab().exec(page -> page.navigate(pages.url("/")));
        WebotUncertainException e = assertThrows(WebotUncertainException.class, () -> session.mainTab().commit("submit-order", page -> {
            LockSupport.parkNanos(8_000_000_000L);
        }));
        assertEquals("submit-order", e.getStepName());
        assertEquals(List.of("submit-order-before"), evidenceNames(), "session is gone, only the shot taken before the commit is left");
        assertFalse(session.isOpen());
    }

    @Test
    void testCommit_SessionAlreadyClosed_NotUncertain() {
        WebotSession session = WebotManager.open("acct-closed-commit");
        session.mainTab().exec(page -> page.navigate(pages.url("/")));
        session.close();
        assertThrows(WebotClosedException.class,
                () -> session.mainTab().commit("submit-order", page -> page.locator("#btn").click()));
    }

    // ==================== 拟人操作与等待 ====================

    @Test
    void testHuman_ClickFillPress_PageReceivesRealInput() {
        try (WebotSession session = WebotManager.open("acct-human")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            WebotHuman.click(tab, "#btn");
            assertTrue(tab.run(page -> page.locator("#status").innerText()).startsWith("clicked 1 at "));
            WebotHuman.fill(tab, "#name", "张三ab1");
            assertEquals("张三ab1", tab.run(page -> page.locator("#mirror").innerText()));
            assertEquals("张三ab1", tab.run(page -> page.locator("#name").inputValue()));
            WebotHuman.press(tab, "Enter");
            assertEquals("enter:张三ab1", tab.run(page -> page.locator("#status").innerText()));
        }
    }

    @Test
    void testHuman_SelectUpload_And_Download() throws IOException {
        Path upload = Files.writeString(tempDir.resolve("invoice.pdf"), "pdf", StandardCharsets.UTF_8);
        try (WebotSession session = WebotManager.open("acct-form")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/form")));
            // 原生下拉按显示文字选
            WebotHuman.select(tab, "#city", "杭州");
            assertEquals("hz|", tab.run(page -> page.locator("#status").innerText()));
            WebotHuman.upload(tab, "#attach", upload);
            WebotAwait.textPresent(tab, "hz|invoice.pdf", Duration.ofSeconds(5));
            // 点击触发下载，文件存到指定位置
            Path target = tempDir.resolve("out").resolve("report.csv");
            Files.createDirectories(target.getParent());
            tab.download("#export", target, Duration.ofSeconds(10));
            assertEquals("id,amount\n1,9.5\n", Files.readString(target, StandardCharsets.UTF_8));
            // 等不到下载：只抛超时，会话不受影响
            long at = System.currentTimeMillis();
            assertThrows(WebotTimeoutException.class,
                    () -> tab.download("#nothing", target, Duration.ofSeconds(3)));
            long cost = System.currentTimeMillis() - at;
            assertTrue(cost < 3000, "download timeout took " + cost + "ms");
            assertTrue(session.isOpen());
            assertEquals("hz|invoice.pdf", tab.run(page -> page.locator("#status").innerText()));
        }
    }

    @Test
    void testAwait_Conditions_TimeoutAndSuccess() {
        try (WebotSession session = WebotManager.open("acct-await")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            WebotAwait.visible(tab, "#btn", Duration.ofSeconds(3));
            WebotAwait.hidden(tab, "#nothing", Duration.ofSeconds(1));
            WebotAwait.urlContains(tab, "127.0.0.1", Duration.ofSeconds(1));
            WebotAwait.textPresent(tab, "Go", Duration.ofSeconds(1));
            WebotTimeoutException e = assertThrows(WebotTimeoutException.class,
                    () -> WebotAwait.until(tab, "btn says stop", page -> "stop".equals(page.locator("#btn").innerText()), Duration.ofMillis(800)));
            assertTrue(e.getMessage().contains("btn says stop"), e.getMessage());
            // 条件代码块抛异常按未满足处理，到点超时
            assertThrows(WebotTimeoutException.class,
                    () -> WebotAwait.until(tab, "never", page -> page.locator("#nope").innerText().equals("x"), Duration.ofMillis(500)));
            AtomicInteger checks = new AtomicInteger();
            WebotAwait.until(tab, "third time", page -> checks.incrementAndGet() >= 3, Duration.ofSeconds(3));
            assertTrue(checks.get() >= 3);
        }
    }

    // ==================== 验证码 ====================

    @Test
    void testCaptcha_FillImageCaptcha_RetriesWithRefreshUntilPassed() {
        pages.captchaCode = "a7k2";
        List<String> answers = new CopyOnWriteArrayList<>(List.of("zzzz", "a7k2"));
        List<byte[]> images = new CopyOnWriteArrayList<>();
        CaptchaSolver solver = new FixedSolver() {
            @Override
            public String recognizeImage(byte[] imagePng, Duration timeout) {
                images.add(imagePng);
                return answers.remove(0);
            }
        };
        useChain(new CaptchaChain(List.of(solver)));
        try (WebotSession session = WebotManager.open("acct-img")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/imagecaptcha")));
            boolean passed = WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captcha", "#code", "#submit", "#refresh", page -> "ok".equals(page.locator("#status").innerText())));
            assertTrue(passed);
            assertEquals(2, images.size(), "first attempt is rejected, second passes after refresh");
            assertTrue(images.get(0).length > 100);
            assertEquals("ok", tab.run(page -> page.locator("#status").innerText()));
        }
    }

    @Test
    void testCaptcha_PassedSelector_TextAndCss() {
        pages.captchaCode = "zzzz";
        List<byte[]> images = new CopyOnWriteArrayList<>();
        CaptchaSolver solver = new FixedSolver() {
            @Override
            public boolean supports(CaptchaKind kind) {
                return kind == CaptchaKind.IMAGE;
            }

            @Override
            public String recognizeImage(byte[] imagePng, Duration timeout) {
                images.add(imagePng);
                return "zzzz";
            }
        };
        useChain(new CaptchaChain(List.of(solver)));
        try (WebotSession session = WebotManager.open("acct-img-selector")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/imagecaptcha")));
            WebotAwait.visible(tab, "#captcha", Duration.ofSeconds(5));
            // 文本选择器
            assertTrue(WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captcha", "#code",
                    "#submit", "#refresh", "text=ok")));
            assertEquals(1, images.size());
            tab.exec(page -> page.navigate(pages.url("/imagecaptcha")));
            WebotAwait.visible(tab, "#captcha", Duration.ofSeconds(5));
            // CSS 选择器：不会通过的标志
            assertFalse(WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captcha", "#code",
                    "#submit", "#refresh", "#nothing-on-page", 1)));
            assertEquals(2, images.size());
            // 选择器写错了要直接报出来，不能当成"没通过"
            tab.exec(page -> page.navigate(pages.url("/imagecaptcha")));
            WebotAwait.visible(tab, "#captcha", Duration.ofSeconds(5));
            WebotException e = assertThrows(WebotException.class, () -> WebotCaptcha.fillImageCaptcha(tab,
                    new WebotCaptcha.ImageCaptcha("#captcha", "#code", "#submit", "#refresh", "#status:text-is(ok)", 1)));
            assertTrue(e.getMessage().contains("passed selector"), e.getMessage());
        }
    }

    @Test
    void testCaptcha_FillImageCaptcha_AlwaysWrong_ReturnsFalse() {
        pages.captchaCode = "a7k2";
        CaptchaSolver solver = new FixedSolver() {
            @Override
            public String recognizeImage(byte[] imagePng, Duration timeout) {
                return "zzzz";
            }
        };
        useChain(new CaptchaChain(List.of(solver)));
        try (WebotSession session = WebotManager.open("acct-img-2")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/imagecaptcha")));
            boolean passed = WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captcha", "#code", "#submit", null, page -> "ok".equals(page.locator("#status").innerText()), 2));
            assertFalse(passed);
            assertEquals("bad", tab.run(page -> page.locator("#status").innerText()));
        }
    }

    @Test
    void testCaptcha_FillImageCaptcha_NoSolver_Unsolvable() {
        // 求解链是全局的：这个测试要的是空链
        useChain(new CaptchaChain(List.of()));
        try (WebotSession session = WebotManager.open("acct-img-3")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/imagecaptcha")));
            assertThrows(WebotCaptchaUnsolvableException.class, () -> WebotCaptcha.fillImageCaptcha(tab, new WebotCaptcha.ImageCaptcha("#captcha", "#code", null, null, page -> true)));
        }
    }

    @Test
    void testCaptcha_SolveSlider_LocalLocatorAndHumanDrag_Passed() {
        for (int gap : new int[]{40, 137, 230}) {
            pages.gapX = gap;
            useChain(new CaptchaChain(List.of(new LocalSolver())));
        try (WebotSession session = WebotManager.open("acct-slider-" + gap)) {
                WebotTab tab = session.mainTab();
                tab.exec(page -> page.navigate(pages.url("/slider")));
                WebotSliderSolution located = WebotCaptcha.locateSliderGap(tab, "#bg", "#piece");
                assertTrue(Math.abs(located.left() - gap) <= 2, "gap " + gap + " located " + located);
                boolean passed = WebotCaptcha.solveSlider(tab, new WebotCaptcha.SliderCaptcha("#bg", "#piece", "#handle", page -> "ok".equals(page.locator("#status").innerText())));
                assertTrue(passed, "gap " + gap + " status " + tab.run(page -> page.locator("#status").innerText()));
            }
        }
    }

    @Test
    void testCaptcha_SolveSlider_PassedPredicateNeverTrue_ReturnsFalseAfterAttempts() {
        useChain(new CaptchaChain(List.of(new LocalSolver())));
        try (WebotSession session = WebotManager.open("acct-slider-bad")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/slider")));
            boolean passed = WebotCaptcha.solveSlider(tab, new WebotCaptcha.SliderCaptcha("#bg", "#piece", "#handle", page -> false, 2));
            assertFalse(passed);
            assertTrue(session.isOpen());
        }
    }

    @Test
    void testCaptcha_InjectToken_FillsHiddenTextareas() {
        try (WebotSession session = WebotManager.open("acct-token")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/token")));
            WebotCaptcha.injectToken(tab, "tok-123");
            assertEquals("tok-123", tab.run(page -> page.locator("#g").inputValue()));
            assertEquals("tok-123", tab.run(page -> page.locator("#c").inputValue()));
            assertEquals("g=tok-123;c=tok-123;", tab.run(page -> page.locator("#status").innerText()));
        }
    }

    @Test
    void testCaptcha_SolveToken_UsesSessionProxyAndWritesCookies() {
        List<WebotTokenTask> seen = new CopyOnWriteArrayList<>();
        CaptchaSolver solver = new FixedSolver() {
            @Override
            public WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout) {
                seen.add(task);
                return new WebotTokenSolution("tok-9", Map.of("__cf_bm", "cookie-1"));
            }
        };
        useChain(new CaptchaChain(List.of(solver)));
        try (WebotSession session = WebotManager.open("acct-token-2")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/cookie")));
            // 不带代理的任务带上会话当前的代理；这里会话是直连，所以任务也不带
            String token = WebotCaptcha.solveToken(tab, WebotTokenTask.turnstile(pages.url("/token"), "site"));
            assertEquals("tok-9", token);
            assertNull(seen.get(0).getProxy());
            assertEquals(CaptchaKind.TURNSTILE, seen.get(0).getKind());
            // 调用方指定的代理不被覆盖
            WebotProxyEndpoint proxy = new WebotProxyEndpoint("http", "127.0.0.1", 18080, null, null);
            WebotCaptcha.solveToken(tab, WebotTokenTask.turnstile(pages.url("/token"), "site").withProxy(proxy));
            assertEquals(proxy, seen.get(1).getProxy());
            // 求解方要求的 cookie 写进了会话当前页面的主机
            String cookies = session.mainTab().run(page -> {
                page.navigate(pages.url("/cookie"));
                return page.locator("#status").innerText();
            });
            assertTrue(cookies.contains("__cf_bm=cookie-1"), cookies);
            assertTrue(cookies.contains("sid=abc123"), cookies);
        }
    }

    // ==================== 验证码来源与人工介入 ====================

    @Test
    void testOtp_WaitsUntilProviderHasCode() {
        AtomicInteger calls = new AtomicInteger();
        WebotOtpProvider provider = instanceKey -> "acct-otp".equals(instanceKey) && calls.incrementAndGet() >= 2 ? "654321" : null;
        try (WebotSession session = WebotManager.open("acct-otp")) {
            assertEquals("654321", session.otp(provider, Duration.ofSeconds(10)));
            assertTrue(calls.get() >= 2);
            WebotTimeoutException e = assertThrows(WebotTimeoutException.class,
                    () -> session.otp(instanceKey -> null, Duration.ofSeconds(1)));
            assertTrue(e.getMessage().contains("acct-otp"), e.getMessage());
        }
    }

    @Test
    void testIntervene_NotifiesAndWaitsForAnswer() {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (WebotSession session = WebotManager.open("acct-intervene")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            Future<String> waiting = pool.submit(() -> session.intervene().ask(tab, "slider cannot be solved"));
            waitUntil(() -> !interventions.isEmpty(), 5000, "intervention was not sent");
            WebotInterventionRequest request = interventions.get(0);
            assertEquals("acct-intervene", request.getInstanceKey());
            assertTrue(request.getEvidence().endsWith("intervene.png"), request.getEvidence());
            assertFalse(request.isAnswered());
            assertNull(request.getAnswer());
            assertFalse(waiting.isDone());
            request.answer("done");
            request.answer("ignored");
            assertEquals("done", waiting.get(5, TimeUnit.SECONDS));
            assertTrue(request.isAnswered());
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void testIntervene_NobodyAnswers_Timeout() {
        try (WebotSession session = WebotManager.open("acct-intervene-2")) {
            WebotTab tab = session.mainTab();
            tab.exec(page -> page.navigate(pages.url("/")));
            WebotTimeoutException e = assertThrows(WebotTimeoutException.class,
                    () -> session.intervene().ask(tab, "sms code please"));
            assertTrue(e.getMessage().contains("acct-intervene-2"));
            assertEquals("sms code please", interventions.get(0).getReason());
        }
    }

    // ==================== 工具 ====================



    /**
     * 证据目录下所有截图的文件名，去掉时间戳前缀与扩展名，按名字排序。
     */
    private List<String> evidenceNames() {
        try (Stream<Path> files = Files.walk(tempDir.resolve("evidence"))) {
            return files.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".png"))
                    .map(name -> name.substring(name.indexOf('-') + 1, name.length() - 4)).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void waitUntil(BooleanSupplier condition, long timeoutMillis, String message) {
        long deadline = SystemClock.now() + timeoutMillis;
        while (!condition.getAsBoolean() && SystemClock.now() < deadline) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
        assertTrue(condition.getAsBoolean(), message);
    }

    private static String m(int tab, int op) {
        return "t" + tab + "-" + op;
    }

    /**
     * 什么都不支持的求解器，测试里按需覆盖。
     */
    private static class FixedSolver implements CaptchaSolver {

        @Override
        public String name() {
            return "fixed";
        }

        @Override
        public boolean supports(CaptchaKind kind) {
            return true;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public String recognizeImage(byte[] imagePng, Duration timeout) {
            throw new WebotCaptchaUnsolvableException("no image support");
        }

        @Override
        public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
            throw new WebotCaptchaUnsolvableException("no slider support");
        }

        @Override
        public int rotateAngle(byte[] imagePng, Duration timeout) {
            throw new WebotCaptchaUnsolvableException("no rotate support");
        }

        @Override
        public WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout) {
            throw new WebotCaptchaUnsolvableException("no token support");
        }

    }

    /**
     * 用本地缺口定位的求解器。
     */
    private static final class LocalSolver extends FixedSolver {

        @Override
        public String name() {
            return "local-test";
        }

        @Override
        public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
            return SliderGapLocator.locate(backgroundPng, targetPng);
        }

    }

}
