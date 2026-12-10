package uw.webot.proxy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyEndpointTest {

    @Test
    void testValidate_Socks5WithAuth_Rejected() {
        WebotProxyEndpoint endpoint = new WebotProxyEndpoint("socks5", "127.0.0.1", 1080, null, null);
        endpoint.setUsername("u");
        endpoint.setPassword("p");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::validate);
        assertTrue(e.getMessage().contains("socks5"));
    }

    @Test
    void testValidate_BadPort_Rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new WebotProxyEndpoint("http", "127.0.0.1", 0, null, null).validate());
        assertThrows(IllegalArgumentException.class,
                () -> new WebotProxyEndpoint("http", "127.0.0.1", 70000, null, null).validate());
        assertThrows(IllegalArgumentException.class,
                () -> new WebotProxyEndpoint("ftp", "127.0.0.1", 21, null, null).validate());
        assertThrows(IllegalArgumentException.class,
                () -> new WebotProxyEndpoint("http", " ", 8080, null, null).validate());
    }

    @Test
    void testValidate_HttpWithAuth_Accepted() {
        WebotProxyEndpoint endpoint = new WebotProxyEndpoint("http", "127.0.0.1", 8080, "u", "p");
        assertDoesNotThrow(endpoint::validate);
        assertTrue(endpoint.hasAuth());
        assertFalse(endpoint.isSocks());
    }

    @Test
    void testToPlaywright_Auth_SplitsServerAndCredentials() {
        WebotProxyEndpoint endpoint = new WebotProxyEndpoint("http", "127.0.0.1", 8080, "u", "p");
        assertEquals("http://127.0.0.1:8080", endpoint.toPlaywright().server);
        assertEquals("u", endpoint.toPlaywright().username);
        assertEquals("p", endpoint.toPlaywright().password);
    }

    @Test
    void testToProviderString_Auth_ProviderFormat() {
        WebotProxyEndpoint endpoint = new WebotProxyEndpoint("http", "1.2.3.4", 8080, "u", "p");
        assertEquals("http:1.2.3.4:8080:u:p", endpoint.toProviderString());
    }

    @Test
    void testDescribe_PasswordNeverShown() {
        WebotProxyEndpoint endpoint = new WebotProxyEndpoint("http", "1.2.3.4", 8080, "u", "secret-pass");
        assertFalse(endpoint.describe().contains("secret-pass"));
        assertFalse(endpoint.toString().contains("secret-pass"));
    }

}
