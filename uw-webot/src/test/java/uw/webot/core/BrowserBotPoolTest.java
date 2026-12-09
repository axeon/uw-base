package uw.webot.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import uw.webot.WebotSession;
import uw.webot.conf.UwWebotProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BrowserInstancePool单元测试。
 */
class BrowserBotPoolTest {

    private UwWebotProperties properties;
    private BrowserBotPool instancePool;

    @BeforeEach
    void setUp() throws Exception {
        properties = new UwWebotProperties();
        properties.getBotPool().setMaxBrowsersPerGroup(2);
        properties.getBotPool().setMaxTabsPerBrowser(5);

        instancePool = new BrowserBotPool(properties.getBotPool());
    }

    @AfterEach
    void tearDown() {
        if (instancePool != null) {
            instancePool.shutdown();
        }
    }

    @Test
    @Timeout(30)
    void testAcquireAndCloseBrowserTab() throws Exception {
        WebotSession webotSession = createDefaultConfig();

        BrowserTab browserTab = instancePool.openBrowserTab(webotSession);
        assertNotNull(browserTab);
        assertNotNull(browserTab.getBrowserTabId());

        // 归还Context
        browserTab.close();

        // 验证统计信息
        BrowserBotPool.PoolStats stats = instancePool.getStats();
        assertEquals(1, stats.totalTabsCreated());
        assertEquals(0, stats.activeTabs());
    }


    @Test
    @Timeout(60)
    void testConcurrentAcquire() throws Exception {
        int threadCount = 10;
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            executor.submit(() -> {
                try {
                    WebotSession webotSession = createDefaultConfig();
                    BrowserTab browserTab = instancePool.openBrowserTab(webotSession);

                    // 模拟一些操作
                    Thread.sleep(100);

                    browserTab.close();
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(30, TimeUnit.SECONDS));
        assertEquals(threadCount, successCount.get());

        // 验证所有Context都已归还
        BrowserBotPool.PoolStats stats = instancePool.getStats();
        assertEquals(0, stats.activeTabs());

        executor.shutdown();
    }

    /**
     * 并发借页超过单个浏览器的标签页上限：名额必须在挑选实例时占用，多出的请求落到第二个浏览器；
     * 整组满载时以 TimeoutException 拒绝，而不是在已满的浏览器上抛 IllegalStateException。
     */
    @Test
    @Timeout(60)
    void testConcurrentAcquireSpillsToNewBrowser() throws Exception {
        int threadCount = 12;
        CountDownLatch opened = new CountDownLatch(threadCount);
        CountDownLatch release = new CountDownLatch(1);
        List<BrowserTab> tabs = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger rejected = new AtomicInteger(0);
        AtomicInteger illegalState = new AtomicInteger(0);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        try {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        BrowserTab browserTab = instancePool.openBrowserTab(createDefaultConfig());
                        tabs.add(browserTab);
                        opened.countDown();
                        // 占住标签页不关，直到主线程放行
                        release.await();
                        browserTab.close();
                    } catch (IllegalStateException e) {
                        illegalState.incrementAndGet();
                    } catch (TimeoutException e) {
                        rejected.incrementAndGet();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    } finally {
                        opened.countDown();
                    }
                });
            }
            assertTrue(opened.await(30, TimeUnit.SECONDS));

            // 2 个浏览器 × 5 个标签页 = 10 个占用，其余 2 个被拒绝
            BrowserBotPool.PoolStats stats = instancePool.getStats();
            assertEquals(10, tabs.size());
            assertEquals(2, rejected.get());
            assertEquals(0, illegalState.get());
            assertEquals(2, stats.totalBrowsers());
            assertEquals(10, stats.activeTabs());
            // 每个标签页的页面都是活的（能在自己的上下文里执行脚本），且 10 个标签页按 5 + 5 分属两个浏览器
            Map<String, Integer> tabsPerBrowser = new HashMap<>();
            for (BrowserTab tab : new ArrayList<>(tabs)) {
                assertEquals(42, tab.evaluate("6 * 7"), tab.getBrowserTabId());
                String browserId = tab.getBrowserTabId().replaceAll(":tab-\\d+$", "");
                tabsPerBrowser.merge(browserId, 1, Integer::sum);
            }
            assertEquals(2, tabsPerBrowser.size(), tabsPerBrowser.toString());
            tabsPerBrowser.values().forEach(count -> assertEquals(5, count));
        } finally {
            release.countDown();
            executor.shutdown();
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
        }
        // 名额随标签页关闭归还
        assertEquals(0, instancePool.getStats().activeTabs());
        tabs.clear();
    }

    @Test
    @Timeout(30)
    void testDifferentBrowserTypes() throws Exception {
        // Chromium
        WebotSession chromiumConfig = WebotSession.builder()
                .browserConfig(BrowserConfig.builder().browserType(BrowserType.CHROMIUM).build())
                .build();

        BrowserTab chromiumContext = instancePool.openBrowserTab(chromiumConfig);
        assertNotNull(chromiumContext);
        chromiumContext.close();

        // Firefox
        WebotSession firefoxConfig = WebotSession.builder()
                .browserConfig(BrowserConfig.builder().browserType(BrowserType.FIREFOX).build())
                .build();

        BrowserTab firefoxContext = instancePool.openBrowserTab(firefoxConfig);
        assertNotNull(firefoxContext);
        firefoxContext.close();

        // 验证有两个Group
        BrowserBotPool.PoolStats stats = instancePool.getStats();
        assertEquals(2, stats.totalGroups());
    }

    @Test
    @Timeout(30)
    void testExecuteFunction() throws Exception {
        WebotSession webotSession = createDefaultConfig();

        String result = instancePool.execute(webotSession, context -> {
            return "Context ID: " + context.getBrowserTabId();
        });

        assertNotNull(result);
        assertTrue(result.contains("Context ID:"));

        // 验证Context已自动归还
        BrowserBotPool.PoolStats stats = instancePool.getStats();
        assertEquals(0, stats.activeTabs());
    }

    @Test
    @Timeout(30)
    void testStatistics() throws Exception {
        WebotSession webotSession = createDefaultConfig();

        // 获取多个Context
        BrowserTab tab1 = instancePool.openBrowserTab(webotSession);
        BrowserTab tab2 = instancePool.openBrowserTab(webotSession);

        BrowserBotPool.PoolStats stats = instancePool.getStats();
        assertTrue(stats.totalTabsCreated() >= 2);
        assertEquals(2, stats.activeTabs());
        assertTrue(stats.maxTabs() > 0);
        assertTrue(stats.uptime() > 0);

        tab1.close();
        tab2.close();
    }

    @Test
    @Timeout(30)
    void testShutdownPoolRejectsOpenBrowserTab() {
        // 关闭池后，再获取 BrowserTab 应抛 IllegalStateException
        instancePool.shutdown();

        WebotSession webotSession = createDefaultConfig();
        assertThrows(IllegalStateException.class, () -> instancePool.openBrowserTab(webotSession));

        // 防止 tearDown 再次 shutdown 已关闭的池（shutdown 是幂等的，这里仅为语义清晰）
        instancePool = null;
    }

    private WebotSession createDefaultConfig() {
        return WebotSession.builder()
                .browserConfig(new BrowserConfig())
                .build();
    }
}
