package uw.webot.captcha.cloud;

import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 2Captcha 求解器：图片字符、reCAPTCHA v2/v3、Turnstile、GeeTest v3。不提供滑块与旋转。
 *
 * @author axeon
 * @since 1.0.0
 */
public final class TwoCaptchaSolver extends CloudCaptchaSolver {

    /**
     * 求解器名。
     */
    public static final String NAME = "twocaptcha";

    /**
     * 让服务熔断的错误码：密钥、余额、封禁。
     */
    private static final List<String> BREAKER_CODES = List.of(
            "ERROR_KEY_DOES_NOT_EXIST", "ERROR_WRONG_USER_KEY", "ERROR_ZERO_BALANCE", "ERROR_IP_BANNED");

    /**
     * 构造求解器。
     *
     * @param apiKey         密钥
     * @param baseUrl        接口地址，空则用官方地址
     * @param pollInterval   轮询结果的间隔
     * @param breakerTimeout 熔断时长
     */
    public TwoCaptchaSolver(String apiKey, String baseUrl, Duration pollInterval, Duration breakerTimeout) {
        super(apiKey, baseUrl, "https://2captcha.com", pollInterval, breakerTimeout, BREAKER_CODES);
    }

    /**
     * 求解器名。
     *
     * @return 求解器名，对应 uw.webot.captcha.chain 里的取值
     */
    @Override
    public String name() {
        return NAME;
    }

    /**
     * 是否支持该类型。
     *
     * @param kind 验证码类型
     * @return 是否支持
     */
    @Override
    public boolean supports(CaptchaKind kind) {
        return kind == CaptchaKind.IMAGE || kind == CaptchaKind.RECAPTCHA_V2 || kind == CaptchaKind.RECAPTCHA_V3
                || kind == CaptchaKind.TURNSTILE || kind == CaptchaKind.GEETEST;
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public String recognizeImage(byte[] imagePng, Duration timeout) {
        Map<String, String> form = base();
        form.put("method", "base64");
        form.put("body", encode(imagePng));
        Map<String, Object> response = postForm(url("/in.php"), form);
        String result = submit(response);
        if (result.startsWith("ERROR_")) {
            throw serviceError(result, "");
        }
        return result;
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
        throw new WebotCaptchaUnsolvableException("2captcha does not support slider");
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public int rotateAngle(byte[] imagePng, Duration timeout) {
        throw new WebotCaptchaUnsolvableException("2captcha does not support rotate");
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public WebotTokenSolution solveToken(WebotTokenTask tokenTask, Duration timeout) {
        Map<String, String> form = base();
        form.put("method", methodOf(tokenTask.getKind()));
        form.put("pageurl", tokenTask.getWebsiteUrl());
        switch (tokenTask.getKind()) {
            case RECAPTCHA_V2 -> form.put("googlekey", tokenTask.getWebsiteKey());
            case RECAPTCHA_V3 -> {
                form.put("version", "v3");
                form.put("googlekey", tokenTask.getWebsiteKey());
                if (tokenTask.getPageAction() != null && !tokenTask.getPageAction().isBlank()) {
                    form.put("action", tokenTask.getPageAction());
                }
                if (tokenTask.getMinScore() > 0) {
                    form.put("min_score", String.valueOf(tokenTask.getMinScore()));
                }
            }
            case TURNSTILE -> form.put("sitekey", tokenTask.getWebsiteKey());
            case GEETEST -> {
                if (tokenTask.getCaptchaId() != null && !tokenTask.getCaptchaId().isBlank()) {
                    throw new WebotCaptchaUnsolvableException("2captcha does not support geetest v4");
                }
                form.put("gt", tokenTask.getGt());
                form.put("challenge", tokenTask.getChallenge());
            }
            default -> throw new WebotCaptchaUnsolvableException("2captcha does not support " + tokenTask.getKind());
        }
        if (tokenTask.getProxy() != null) {
            String type = switch (tokenTask.getProxy().getScheme()) {
                case "https" -> "HTTPS";
                case "socks4" -> "SOCKS4";
                case "socks5" -> "SOCKS5";
                default -> "HTTP";
            };
            form.put("proxytype", type);
            form.put("proxyaddress", tokenTask.getProxy().getHost());
            form.put("proxyport", String.valueOf(tokenTask.getProxy().getPort()));
            if (tokenTask.getProxy().hasAuth()) {
                form.put("proxylogin", tokenTask.getProxy().getUsername());
                form.put("proxypassword", tokenTask.getProxy().getPassword());
            }
        }
        Map<String, Object> response = postForm(url("/in.php"), form);
        String taskId = submit(response);
        Map<String, String> query = new HashMap<>();
        query.put("key", apiKey());
        query.put("action", "get");
        query.put("id", taskId);
        query.put("json", "1");
        String resultUrl = url("/res.php");
        long deadline = deadline(timeout);
        while (true) {
            pause(deadline);
            Map<String, Object> result = get(resultUrl, query);
            String request = text(result, "request");
            if (isReady(result)) {
                return new WebotTokenSolution(request, null);
            }
            if (request != null && request.startsWith("ERROR_")) {
                throw serviceError(request, "");
            }
            if (!"CAPCHA_NOT_READY".equals(request)) {
                throw new WebotCaptchaUnsolvableException("2captcha: " + request);
            }
        }
    }

    /**
     * 提交任务的响应：成功时返回任务号（图片字符直接返回识别文字），失败时抛出。
     */
    private String submit(Map<String, Object> response) {
        if (isReady(response)) {
            return text(response, "request");
        }
        throw serviceError(text(response, "request"), "");
    }

    /**
     * 提交与查询的响应是同一个形状：{@code status} 为 1 且 {@code request} 非空即成功。
     */
    private static boolean isReady(Map<String, Object> response) {
        Number status = number(response, "status");
        String request = text(response, "request");
        return status != null && status.intValue() == 1 && request != null && !request.isBlank();
    }

    /**
     * 验证码类型对应的 2Captcha 接口名。
     *
     * @param kind 类型
     * @return 接口名
     * @throws WebotCaptchaUnsolvableException 类型不受支持
     */
    private static String methodOf(CaptchaKind kind) {
        return switch (kind) {
            case RECAPTCHA_V2, RECAPTCHA_V3 -> "userrecaptcha";
            case TURNSTILE -> "turnstile";
            case GEETEST -> "geetest";
            default -> throw new WebotCaptchaUnsolvableException("2captcha does not support " + kind);
        };
    }

    /**
     * 每个请求都带的表单字段：密钥与 JSON 响应开关。
     *
     * @return 表单
     */
    private Map<String, String> base() {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("key", apiKey());
        form.put("json", "1");
        return form;
    }

}
