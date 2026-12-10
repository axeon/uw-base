package uw.webot.proxy;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyPoolTest {

    private static WebotProxyEndpoint endpoint(String host) {
        return new WebotProxyEndpoint("http", host, 8080, null, null);
    }

    @Test
    void testNext_ThreeEndpoints_RoundRobin() {
        WebotProxyPool pool = new WebotProxyPool("p", List.of(endpoint("a"), endpoint("b"), endpoint("c")), 3, Duration.ofMinutes(5));
        assertNotEquals(pool.next().getHost(), pool.next().getHost());
        assertNotEquals(pool.next().getHost(), pool.next().getHost());
        assertEquals(3, pool.availableCount());
    }

    @Test
    void testNext_EmptyPool_Null() {
        assertNull(new WebotProxyPool("p", List.of(), 3, Duration.ofMinutes(5)).next());
    }

    @Test
    void testNext_MaxFailuresReached_SkipsCooledEndpoint() {
        WebotProxyPool pool = new WebotProxyPool("p", List.of(endpoint("a"), endpoint("b")), 2, Duration.ofMinutes(5));
        WebotProxyEndpoint first = pool.next();
        pool.reportFailure(first);
        assertEquals("a", first.getHost());
        assertEquals(2, pool.availableCount());
        pool.reportFailure(first);
        assertEquals(1, pool.availableCount());
        assertEquals(List.of("a"), pool.cooledEndpoints().stream().map(WebotProxyEndpoint::getHost).toList());
        // 轮询跳过冷却中的端点，只发另一个
        assertEquals("b", pool.next().getHost());
        assertEquals("b", pool.next().getHost());
    }

    @Test
    void testNext_AllCooled_Null() {
        WebotProxyPool pool = new WebotProxyPool("p", List.of(endpoint("a")), 1, Duration.ofMinutes(5));
        pool.reportFailure(pool.endpoints().get(0));
        assertNull(pool.next());
        assertEquals(0, pool.availableCount());
    }

    @Test
    void testReportSuccess_AfterFailure_ResetsCounter() {
        WebotProxyPool pool = new WebotProxyPool("p", List.of(endpoint("a")), 2, Duration.ofMinutes(5));
        WebotProxyEndpoint only = pool.next();
        pool.reportFailure(only);
        pool.reportSuccess(only);
        pool.reportFailure(only);
        assertEquals(1, pool.availableCount());
    }

    @Test
    void testNext_CooldownExpired_EndpointRecovered() throws InterruptedException {
        WebotProxyPool pool = new WebotProxyPool("p", List.of(endpoint("a")), 1, Duration.ofMillis(80));
        WebotProxyEndpoint only = pool.next();
        pool.reportFailure(only);
        assertEquals(0, pool.availableCount());
        Thread.sleep(150);
        assertEquals(only, pool.next());
        assertEquals(1, pool.availableCount());
        // 恢复后失败计数已清零，要再失败一次才重新冷却
        pool.reportFailure(only);
        assertEquals(0, pool.availableCount());
    }

    @Test
    void testReportSuccess_CooledEndpoint_RecoversImmediately() {
        WebotProxyPool pool = new WebotProxyPool("p", List.of(endpoint("a"), endpoint("b")), 1, Duration.ofMinutes(5));
        WebotProxyEndpoint first = pool.next();
        pool.reportFailure(first);
        assertEquals(List.of(first), pool.cooledEndpoints());
        pool.reportSuccess(first);
        assertTrue(pool.cooledEndpoints().isEmpty());
        assertEquals(2, pool.availableCount());
    }

}
