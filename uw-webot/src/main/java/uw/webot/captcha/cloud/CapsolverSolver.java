package uw.webot.captcha.cloud;

import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Capsolver 求解器：图片字符、滑块缺口、旋转角度、reCAPTCHA v2/v3、Turnstile、GeeTest。
 *
 * @author axeon
 * @since 1.0.0
 */
public final class CapsolverSolver extends CloudCaptchaSolver {

    /**
     * 求解器名。
     */
    public static final String NAME = "capsolver";

    /**
     * 让服务熔断的错误码：密钥、余额、封禁、限流、服务不可用。
     */
    private static final List<String> BREAKER_CODES = List.of(
            "ERROR_KEY_DENIED_ACCESS", "ERROR_KEY_TEMP_BLOCKED", "ERROR_ZERO_BALANCE", "ERROR_IP_BANNED",
            "ERROR_SERVICE_UNAVALIABLE", "ERROR_RATE_LIMIT");

    /**
     * 构造求解器。
     *
     * @param apiKey         密钥
     * @param baseUrl        接口地址，空则用官方地址
     * @param pollInterval   轮询结果的间隔
     * @param breakerTimeout 熔断时长
     */
    public CapsolverSolver(String apiKey, String baseUrl, Duration pollInterval, Duration breakerTimeout) {
        super(apiKey, baseUrl, "https://api.capsolver.com", pollInterval, breakerTimeout, BREAKER_CODES);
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
     * 支持全部类型。
     */
    @Override
    public boolean supports(CaptchaKind kind) {
        return true;
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public String recognizeImage(byte[] imagePng, Duration timeout) {
        Map<String, Object> task = new HashMap<>();
        task.put("type", "ImageToTextTask");
        task.put("module", "common");
        task.put("body", encode(imagePng));
        Map<String, Object> solution = solve(task, timeout);
        String result = text(solution, "text");
        if (result == null || result.isBlank()) {
            throw new WebotCaptchaUnsolvableException("capsolver returned empty text");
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
        Map<String, Object> task = new HashMap<>();
        task.put("type", "VisionEngine");
        task.put("module", "slider_1");
        task.put("image", encode(targetPng));
        task.put("imageBackground", encode(backgroundPng));
        Map<String, Object> solution = solve(task, timeout);
        Number distance = number(solution, "distance");
        if (distance == null) {
            throw new WebotCaptchaUnsolvableException("capsolver returned no distance");
        }
        return new WebotSliderSolution(distance.intValue(), -1, 1.0);
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public int rotateAngle(byte[] imagePng, Duration timeout) {
        Map<String, Object> task = new HashMap<>();
        task.put("type", "VisionEngine");
        task.put("module", "rotate_1");
        task.put("image", encode(imagePng));
        Map<String, Object> solution = solve(task, timeout);
        Number angle = number(solution, "angle");
        if (angle == null) {
            throw new WebotCaptchaUnsolvableException("capsolver returned no angle");
        }
        return angle.intValue();
    }

    /**
     * 识别或求解。
     *
     * @throws WebotCaptchaUnsolvableException 创建任务失败、超时或平台报错
     */
    @Override
    public WebotTokenSolution solveToken(WebotTokenTask tokenTask, Duration timeout) {
        Map<String, Object> task = tokenTaskOf(tokenTask);
        Map<String, Object> solution = solve(task, timeout);
        Map<String, Object> rawCookies = section(solution, "cookies");
        Map<String, String> cookies = new LinkedHashMap<>();
        if (rawCookies != null) {
            rawCookies.forEach((key, value) -> cookies.put(key, String.valueOf(value)));
        }
        return new WebotTokenSolution(firstNonBlank(text(solution, "gRecaptchaResponse"), text(solution, "token"),
                text(solution, "validate"), text(solution, "lot_number")), cookies);
    }

    /**
     * 取第一个非空值。
     *
     * @param values 候选值
     * @return 第一个非空值，都为空返回 null
     */
    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    /**
     * 把任务参数转成 Capsolver 的 task 对象：类型名按是否带代理选择。
     */
    private Map<String, Object> tokenTaskOf(WebotTokenTask tokenTask) {
        boolean withProxy = tokenTask.getProxy() != null;
        Map<String, Object> task = new HashMap<>();
        switch (tokenTask.getKind()) {
            case RECAPTCHA_V2 -> {
                task.put("type", withProxy ? "ReCaptchaV2Task" : "ReCaptchaV2TaskProxyLess");
                task.put("websiteURL", tokenTask.getWebsiteUrl());
                task.put("websiteKey", tokenTask.getWebsiteKey());
            }
            case RECAPTCHA_V3 -> {
                task.put("type", withProxy ? "ReCaptchaV3Task" : "ReCaptchaV3TaskProxyLess");
                task.put("websiteURL", tokenTask.getWebsiteUrl());
                task.put("websiteKey", tokenTask.getWebsiteKey());
                if (tokenTask.getPageAction() != null && !tokenTask.getPageAction().isBlank()) {
                    task.put("pageAction", tokenTask.getPageAction());
                }
                if (tokenTask.getMinScore() > 0) {
                    task.put("minScore", tokenTask.getMinScore());
                }
            }
            case TURNSTILE -> {
                task.put("type", withProxy ? "AntiTurnstileTask" : "AntiTurnstileTaskProxyLess");
                task.put("websiteURL", tokenTask.getWebsiteUrl());
                task.put("websiteKey", tokenTask.getWebsiteKey());
            }
            case GEETEST -> {
                task.put("type", withProxy ? "GeeTestTask" : "GeeTestTaskProxyLess");
                task.put("websiteURL", tokenTask.getWebsiteUrl());
                if (tokenTask.getCaptchaId() != null && !tokenTask.getCaptchaId().isBlank()) {
                    task.put("version", 4);
                    task.put("captchaId", tokenTask.getCaptchaId());
                } else {
                    task.put("version", 3);
                    task.put("gt", tokenTask.getGt());
                    task.put("challenge", tokenTask.getChallenge());
                }
            }
            default -> throw new WebotCaptchaUnsolvableException("capsolver does not support " + tokenTask.getKind());
        }
        if (withProxy) {
            task.put("proxy", tokenTask.getProxy().toProviderString());
        }
        return task;
    }

    /**
     * 创建任务并等到结果：同步任务直接带 solution，异步任务拿 taskId 轮询。
     */
    private Map<String, Object> solve(Map<String, Object> task, Duration timeout) {
        long deadline = deadline(timeout);
        Map<String, Object> body = new HashMap<>();
        body.put("clientKey", apiKey());
        body.put("task", task);
        Map<String, Object> response = post(url("/createTask"), body);
        check(response);
        Map<String, Object> solution = section(response, "solution");
        if (solution != null) {
            return solution;
        }
        String taskId = text(response, "taskId");
        if (taskId == null || taskId.isBlank()) {
            throw new WebotCaptchaUnsolvableException("capsolver returned neither solution nor taskId");
        }
        Map<String, Object> query = new HashMap<>();
        query.put("clientKey", apiKey());
        query.put("taskId", taskId);
        String resultUrl = url("/getTaskResult");
        while (true) {
            pause(deadline);
            Map<String, Object> result = post(resultUrl, query);
            check(result);
            Map<String, Object> ready = section(result, "solution");
            if (ready != null) {
                return ready;
            }
            String status = text(result, "status");
            if (!"processing".equals(status) && !"idle".equals(status)) {
                throw new WebotCaptchaUnsolvableException("capsolver task " + status);
            }
        }
    }

    /**
     * 服务端报错则抛出。
     */
    private void check(Map<String, Object> response) {
        Number errorId = number(response, "errorId");
        if (errorId != null && errorId.intValue() != 0) {
            throw serviceError(text(response, "errorCode"), text(response, "errorDescription"));
        }
    }

}
