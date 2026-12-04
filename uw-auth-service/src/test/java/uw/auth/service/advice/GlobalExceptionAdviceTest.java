package uw.auth.service.advice;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import uw.auth.service.exception.TokenPermException;
import uw.auth.service.exception.TokenServiceException;
import uw.auth.service.exception.TokenSudoException;
import uw.common.response.ResponseData;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全局异常处理器：500 不向客户端返回堆栈，但保留 IP、路径、方法与异常摘要；各类认证异常映射到各自的状态码。
 * 不起 Spring 容器，请求/响应用 Spring 的测试实现。
 */
class GlobalExceptionAdviceTest {

    /**
     * 其他异常（500）：状态码 500，data 为空，提示语含 IP、请求路径、方法与异常摘要，不含堆栈行。
     */
    @Test
    void uncaughtException_returns500WithoutStackTrace() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        IllegalStateException ex = new IllegalStateException("boom");

        ResponseData<String> data = advice().exceptionHandle(ex, request(), response);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(data.getData()).isNull();
        assertThat(data.getCode()).isEqualTo("http.status.500");
        assertThat(data.getMsg()).contains("10.0.0.9").contains("/saas/saas/load").contains("POST")
                .contains("IllegalStateException: boom");
        assertThat(data.getMsg()).doesNotContain("\tat ");
    }

    /**
     * IO 异常（客户端断开）：不返回错误信息。
     */
    @Test
    void ioException_returnsNull() {
        assertThat(advice().exceptionHandle(new IOException("broken pipe"), request(), new MockHttpServletResponse())).isNull();
    }

    /**
     * 认证类异常各自映射状态码，提示语带异常摘要，data 为空。
     */
    @Test
    void authExceptions_mapToOwnStatus() {
        assertStatus(new TokenPermException("No Permission!"), HttpStatus.FORBIDDEN.value(), "No Permission!");
        assertStatus(new TokenSudoException("Upgrade Required!"), HttpStatus.UPGRADE_REQUIRED.value(), "Upgrade Required!");
        assertStatus(new TokenServiceException("[code=x]y"), HttpStatus.SERVICE_UNAVAILABLE.value(), "[code=x]y");
    }

    void assertStatus(RuntimeException ex, int status, String detail) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        ResponseData<String> data = advice().exceptionHandle(ex, request(), response);
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(data.getCode()).isEqualTo("http.status." + status);
        assertThat(data.getMsg()).contains(detail);
        assertThat(data.getData()).isNull();
    }

    MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/saas/saas/load");
        request.setRemoteAddr("10.0.0.9");
        return request;
    }

    GlobalExceptionAdvice advice() {
        return new GlobalExceptionAdvice();
    }
}
