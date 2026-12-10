package uw.webot.proxy;

import com.microsoft.playwright.PlaywrightException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyErrorsTest {

    @Test
    void testIsProxyFailure_ProxyNetErrors_True() {
        assertTrue(WebotProxyErrors.isProxyFailure(new PlaywrightException("Page.navigate: net::ERR_PROXY_CONNECTION_FAILED at http://a")));
        assertTrue(WebotProxyErrors.isProxyFailure(new PlaywrightException("net::ERR_TUNNEL_CONNECTION_FAILED")));
        assertTrue(WebotProxyErrors.isProxyFailure(new RuntimeException(new PlaywrightException("net::ERR_SOCKS_CONNECTION_FAILED"))));
    }

    @Test
    void testIsProxyFailure_OrdinaryError_False() {
        assertFalse(WebotProxyErrors.isProxyFailure(new PlaywrightException("net::ERR_CONNECTION_REFUSED")));
        assertFalse(WebotProxyErrors.isProxyFailure(null));
        assertFalse(WebotProxyErrors.isProxyFailure(new RuntimeException()));
    }

    @Test
    void testIsConnectionLost_ClosedMarks_True() {
        assertTrue(WebotProxyErrors.isConnectionLost(new PlaywrightException("Connection closed")));
        assertTrue(WebotProxyErrors.isConnectionLost(new PlaywrightException("Target page, context or browser has been closed")));
        assertFalse(WebotProxyErrors.isConnectionLost(new PlaywrightException("Timeout 30000ms exceeded.")));
    }

}
