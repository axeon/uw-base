package uw.webot.proxy;

import com.microsoft.playwright.options.Proxy;

/**
 * 代理端点：协议、地址、端口与认证信息，作为会话级（Context 级）设置传给浏览器。
 * <p>
 * 带认证的 SOCKS 代理浏览器不支持，{@link #validate()} 直接拒绝。带认证的代理请用 HTTP 或 HTTPS。
 * 配置绑定（{@code uw.webot.proxy.pools.*.servers}）用无参构造加 setter，代码里用五参构造。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public class WebotProxyEndpoint {

    /**
     * 协议：HTTP。
     */
    private static final String SCHEME_HTTP = "http";

    /**
     * 协议：HTTPS。
     */
    private static final String SCHEME_HTTPS = "https";

    /**
     * 协议：SOCKS4。
     */
    private static final String SCHEME_SOCKS4 = "socks4";

    /**
     * 协议：SOCKS5。
     */
    private static final String SCHEME_SOCKS5 = "socks5";

    /**
     * 协议，http / https / socks4 / socks5。
     */
    private String scheme = SCHEME_HTTP;

    /**
     * 主机。
     */
    private String host;

    /**
     * 端口。
     */
    private int port;

    /**
     * 认证用户名。
     */
    private String username;

    /**
     * 认证密码。
     */
    private String password;

    /**
     * 给配置绑定用。
     */
    public WebotProxyEndpoint() {
    }

    /**
     * @param scheme   协议，http / https / socks4 / socks5
     * @param host     主机
     * @param port     端口
     * @param username 认证用户名，可空
     * @param password 认证密码，可空
     */
    public WebotProxyEndpoint(String scheme, String host, int port, String username, String password) {
        this.scheme = scheme;
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
    }

    /**
     * 校验配置：地址与端口必填，带认证的 SOCKS 不支持。
     *
     * @throws IllegalArgumentException 配置不合法
     */
    public void validate() {
        if (scheme == null || scheme.isBlank()) {
            throw new IllegalArgumentException("proxy scheme is blank");
        }
        String s = scheme.toLowerCase();
        if (!SCHEME_HTTP.equals(s) && !SCHEME_HTTPS.equals(s) && !SCHEME_SOCKS4.equals(s) && !SCHEME_SOCKS5.equals(s)) {
            throw new IllegalArgumentException("unsupported proxy scheme: " + scheme);
        }
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("proxy host is blank");
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException("proxy port out of range: " + port);
        }
        if (isSocks() && hasAuth()) {
            throw new IllegalArgumentException("browser does not support " + s + " proxy authentication, use http/https proxy instead: " + host + ":" + port);
        }
    }

    /**
     * 转成 Playwright 的 Context 级代理选项。
     *
     * @return 代理选项
     */
    public Proxy toPlaywright() {
        validate();
        Proxy proxy = new Proxy(scheme.toLowerCase() + "://" + host + ":" + port);
        if (hasAuth()) {
            proxy.setUsername(username);
            proxy.setPassword(password);
        }
        return proxy;
    }

    /**
     * 转成打码平台通用的代理串：{@code 协议:主机:端口:用户名:密码}。
     *
     * @return 代理串
     */
    public String toProviderString() {
        String s = scheme.toLowerCase();
        if (hasAuth()) {
            return s + ":" + host + ":" + port + ":" + username + ":" + password;
        }
        return s + ":" + host + ":" + port;
    }

    /**
     * 是否 SOCKS 代理。
     *
     * @return 是否 SOCKS
     */
    public boolean isSocks() {
        String s = scheme == null ? "" : scheme.toLowerCase();
        return SCHEME_SOCKS4.equals(s) || SCHEME_SOCKS5.equals(s);
    }

    /**
     * 是否带认证信息。
     *
     * @return 是否带认证
     */
    public boolean hasAuth() {
        return username != null && !username.isEmpty();
    }

    /**
     * 日志用的描述，不含密码。
     *
     * @return 描述
     */
    public String describe() {
        return scheme + "://" + (hasAuth() ? username + "@" : "") + host + ":" + port;
    }

    @Override
    /**
     * 同 {@link #describe()}，不含密码。
     *
     * @return 描述
     */
    public String toString() {
        return describe();
    }

    /**
     * 协议，http / https / socks4 / socks5。
     *
     * @return 协议
     */
    public String getScheme() {
        return scheme;
    }

    /**
     * @param scheme 协议，http / https / socks4 / socks5
     */
    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    /**
     * 主机。
     *
     * @return 主机
     */
    public String getHost() {
        return host;
    }

    /**
     * @param host 主机
     */
    public void setHost(String host) {
        this.host = host;
    }

    /**
     * 端口。
     *
     * @return 端口
     */
    public int getPort() {
        return port;
    }

    /**
     * @param port 端口
     */
    public void setPort(int port) {
        this.port = port;
    }

    /**
     * 认证用户名。
     *
     * @return 用户名，没设为 null
     */
    public String getUsername() {
        return username;
    }

    /**
     * @param username 认证用户名
     */
    public void setUsername(String username) {
        this.username = username;
    }

    /**
     * 认证密码。
     *
     * @return 密码，没设为 null
     */
    public String getPassword() {
        return password;
    }

    /**
     * @param password 认证密码
     */
    public void setPassword(String password) {
        this.password = password;
    }

}
