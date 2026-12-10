package uw.webot.captcha;

import java.util.Map;

/**
 * 令牌类验证码的求解结果。
 *
 * @param token   站点要的 token
 * @param cookies 求解方要求浏览器带的 cookie，没有为空
 * @author axeon
 * @since 1.0.25
 */
public record WebotTokenSolution(String token, Map<String, String> cookies) {

    /**
     * {@code cookies} 为 null 时按空处理。
     */
    public WebotTokenSolution {
        cookies = cookies == null ? Map.of() : cookies;
    }

}
