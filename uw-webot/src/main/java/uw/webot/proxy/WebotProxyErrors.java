package uw.webot.proxy;

/**
 * 从 Playwright 抛出的异常里识别代理类错误。
 * <p>
 * 浏览器经代理访问失败时的错误码（Chromium net error）：代理连接失败 {@code ERR_PROXY_CONNECTION_FAILED}、
 * 隧道失败 {@code ERR_TUNNEL_CONNECTION_FAILED}、代理要求认证 {@code ERR_PROXY_AUTH_REQUESTED}、
 * SOCKS 连接失败 {@code ERR_SOCKS_CONNECTION_FAILED}、{@code ERR_SOCKS_CONNECTION_HOST_UNREACHABLE}。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class WebotProxyErrors {

    /**
     * Chromium 报错里表示代理不可用的错误码。
     */
    private static final String[] PROXY_CODES = {
            "ERR_PROXY_CONNECTION_FAILED",
            "ERR_TUNNEL_CONNECTION_FAILED",
            "ERR_PROXY_AUTH_REQUESTED",
            "ERR_SOCKS_CONNECTION_FAILED",
            "ERR_SOCKS_CONNECTION_HOST_UNREACHABLE",
    };

    /**
     * 异常信息里表示浏览器连接已断开的片段。
     */
    private static final String[] CLOSED_MARKS = {
            "Connection closed",
            "has been closed",
            "Target page, context or browser has been closed",
            "playwright connection closed",
    };

    /**
     * 只有静态方法。
     */
    private WebotProxyErrors() {
    }

    /**
     * 异常是否为代理不可用所致。
     *
     * @param e 异常
     * @return 是代理类错误返回 true
     */
    public static boolean isProxyFailure(Throwable e) {
        String message = messageOf(e);
        for (String code : PROXY_CODES) {
            if (message.contains(code)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 异常是否为浏览器连接断开所致（浏览器崩溃、会话被强制结束）。
     *
     * @param e 异常
     * @return 是连接断开返回 true
     */
    public static boolean isConnectionLost(Throwable e) {
        String message = messageOf(e);
        for (String mark : CLOSED_MARKS) {
            if (message.contains(mark)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 拼出异常链上各层的报错信息。
     *
     * @param e 异常
     * @return 报错信息
     */
    private static String messageOf(Throwable e) {
        StringBuilder sb = new StringBuilder();
        Throwable t = e;
        for (int i = 0; t != null && i < 5; i++) {
            if (t.getMessage() != null) {
                sb.append(t.getMessage()).append('\n');
            }
            t = t.getCause();
        }
        return sb.toString();
    }

}
