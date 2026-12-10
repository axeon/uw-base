package uw.webot.captcha.cloud;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.SystemClock;
import uw.httpclient.http.HttpConfig;
import uw.httpclient.json.JsonInterfaceHelper;
import uw.webot.captcha.CaptchaSolver;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 云端验证码服务的公共部分：HTTP 调用、熔断、轮询取结果。
 * <p>
 * 熔断：密钥无效、余额为零、IP 被封、限流、服务不可用、网络调不通，都会让该服务在 breaker-timeout 内不再被调用，
 * 求解链直接走下一个服务。单次验证码识别失败（识别不出、任务超时、代理被拒）不熔断。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public abstract class CloudCaptchaSolver implements CaptchaSolver {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(CloudCaptchaSolver.class);

    /**
     * 单次 HTTP 调用超时。
     */
    private static final long HTTP_TIMEOUT_MILLIS = 30000L;

    /**
     * 平台密钥。
     */
    private final String apiKey;

    /**
     * 接口地址，末尾不带斜杠。
     */
    private final String baseUrl;

    /**
     * 触发熔断的错误码，各服务各自的取值。
     */
    private final List<String> breakerCodes;

    /**
     * HTTP 客户端。
     */
    private final JsonInterfaceHelper http;

    /**
     * 轮询间隔（毫秒）。
     */
    private final long pollIntervalMillis;

    /**
     * 熔断时长（毫秒）。
     */
    private final long breakerTimeoutMillis;

    /**
     * 熔断截止时间，0 表示未熔断。
     */
    private final AtomicLong breakerUntil = new AtomicLong();

    /**
     * @param apiKey          平台密钥
     * @param baseUrl         接口地址，空则用 defaultBaseUrl
     * @param defaultBaseUrl  平台官方地址
     * @param pollInterval    轮询结果的间隔
     * @param breakerTimeout  熔断时长
     * @param breakerCodes    触发熔断的错误码
     */
    protected CloudCaptchaSolver(String apiKey, String baseUrl, String defaultBaseUrl, Duration pollInterval,
                                 Duration breakerTimeout, List<String> breakerCodes) {
        String base = baseUrl == null || baseUrl.isBlank() ? defaultBaseUrl : baseUrl;
        this.apiKey = apiKey;
        this.baseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.http = new JsonInterfaceHelper(HttpConfig.builder()
                .connectTimeout(HTTP_TIMEOUT_MILLIS)
                .readTimeout(HTTP_TIMEOUT_MILLIS)
                .writeTimeout(HTTP_TIMEOUT_MILLIS)
                .build());
        this.pollIntervalMillis = pollInterval.toMillis();
        this.breakerTimeoutMillis = breakerTimeout.toMillis();
        this.breakerCodes = List.copyOf(breakerCodes);
    }

    /**
     * 没有在熔断中。
     *
     * @return 是否可用
     */
    @Override
    public boolean isAvailable() {
        return SystemClock.now() >= breakerUntil.get();
    }

    /**
     * 平台密钥。
     *
     * @return 密钥
     */
    protected final String apiKey() {
        return apiKey;
    }

    /**
     * 接口地址加路径。
     *
     * @param path 路径，以 / 开头
     * @return 完整地址
     */
    protected final String url(String path) {
        return baseUrl + path;
    }

    /**
     * 图片转 Base64。
     *
     * @param data 图片字节
     * @return Base64 文本
     */
    protected static String encode(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    /**
     * 发 JSON 请求。
     *
     * @param url  地址
     * @param body 请求体
     * @return 响应
     * @throws WebotCaptchaUnsolvableException 熔断中，或网络不通（同时熔断）
     */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> post(String url, Map<String, Object> body) {
        requireAvailable();
        try {
            return (Map<String, Object>) http.postBodyForEntity(url, Map.class, body).getValue();
        } catch (RuntimeException e) {
            throw trip("request failed: " + e);
        }
    }

    /**
     * 发表单请求。
     *
     * @param url  地址
     * @param form 表单
     * @return 响应
     * @throws WebotCaptchaUnsolvableException 熔断中，或网络不通（同时熔断）
     */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> postForm(String url, Map<String, String> form) {
        requireAvailable();
        try {
            return (Map<String, Object>) http.postFormForEntity(url, Map.class, form).getValue();
        } catch (RuntimeException e) {
            throw trip("request failed: " + e);
        }
    }

    /**
     * 发 GET 请求。
     *
     * @param url   地址
     * @param query 查询参数
     * @return 响应
     * @throws WebotCaptchaUnsolvableException 熔断中，或网络不通（同时熔断）
     */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> get(String url, Map<String, String> query) {
        requireAvailable();
        try {
            return (Map<String, Object>) http.getForEntity(url, Map.class, query).getValue();
        } catch (RuntimeException e) {
            throw trip("request failed: " + e);
        }
    }

    /**
     * 发请求之前确认求解器可用：正在熔断时直接失败，不出网。
     */
    private void requireAvailable() {
        if (!isAvailable()) {
            throw new WebotCaptchaUnsolvableException(name() + " is not available (circuit open)");
        }
    }

    /**
     * 服务端返回了错误。错误码在熔断名单里就熔断。
     *
     * @param code    错误码
     * @param message 错误描述
     * @return 异常
     */
    protected WebotCaptchaUnsolvableException serviceError(String code, String message) {
        String text = code == null ? "" : code + (message == null || message.isBlank() ? "" : ": " + message);
        return code != null && breakerCodes.contains(code) ? trip(text) : new WebotCaptchaUnsolvableException(text);
    }

    /**
     * 熔断并返回异常。
     *
     * @param reason 原因
     * @return 异常
     */
    protected WebotCaptchaUnsolvableException trip(String reason) {
        breakerUntil.set(SystemClock.now() + breakerTimeoutMillis);
        log.warn("Captcha solver [{}] circuit open for {}ms: {}", name(), breakerTimeoutMillis, reason);
        return new WebotCaptchaUnsolvableException(name() + " circuit open: " + reason);
    }

    /**
     * 等到下一次轮询，时间预算用完就放弃。
     *
     * @param deadline 截止时间
     * @throws WebotCaptchaUnsolvableException 时间预算用完
     */
    protected void pause(long deadline) {
        long remain = deadline - SystemClock.now();
        if (remain <= 0) {
            throw new WebotCaptchaUnsolvableException("timeout waiting for result");
        }
        try {
            Thread.sleep(Math.min(pollIntervalMillis, remain));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebotCaptchaUnsolvableException("interrupted waiting for result");
        }
    }

    /**
     * 截止时间。
     *
     * @param timeout 时间预算
     * @return 截止时间
     */
    protected static long deadline(Duration timeout) {
        return SystemClock.now() + timeout.toMillis();
    }

    /**
     * 取字符串字段，取不到返回 null。
     *
     * @param map  响应
     * @param key  字段名
     * @return 字符串
     */
    protected static String text(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 取数值字段，取不到返回 null。
     *
     * @param map  响应
     * @param key  字段名
     * @return 数值
     */
    protected static Number number(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value instanceof Number number ? number : null;
    }

    /**
     * 取嵌套对象字段，取不到返回 null。
     *
     * @param map  响应
     * @param key  字段名
     * @return 嵌套对象
     */
    @SuppressWarnings("unchecked")
    protected static Map<String, Object> section(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value instanceof Map<?, ?> section ? (Map<String, Object>) section : null;
    }

}
