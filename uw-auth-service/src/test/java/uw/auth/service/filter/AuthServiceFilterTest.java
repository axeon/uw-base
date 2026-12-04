package uw.auth.service.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import uw.auth.service.AuthServiceHelper;
import uw.auth.service.annotation.MscPermDeclare;
import uw.auth.service.conf.UwAuthServiceProperties;
import uw.auth.service.constant.AuthServiceConstants;
import uw.auth.service.constant.AuthType;
import uw.auth.service.constant.UserType;
import uw.auth.service.log.AuthCriticalLogStorage;
import uw.auth.service.service.MscAuthPermService;
import uw.auth.service.token.AuthTokenData;
import uw.common.response.ResponseData;
import uw.log.es.LogClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 认证授权过滤器的权限码口径：用命中的路由模板 + 请求方法（与注册权限时一致），
 * 带路径变量的接口以实际 URI（/user/123/list）访问时，按模板（/user/{id}/list:GET）判定权限。
 * 不起 Spring 容器：handler 查找、权限服务、token 解析均用桩替换。
 */
class AuthServiceFilterTest {

    /**
     * 样例请求携带的 token。
     */
    static final String TOKEN = "Bearer 300$abc";

    /**
     * 实际请求 /user/123/list，按模板 /user/{id}/list:GET 判定权限，通过后放行。
     *
     * @throws Exception 过滤器执行失败
     */
    @Test
    void pathVariableEndpoint_isCheckedByPathPattern() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        AuthTokenData token = new AuthTokenData();
        MockedStatic<AuthServiceHelper> helper = mockStatic(AuthServiceHelper.class);
        try (helper) {
            helper.when(() -> AuthServiceHelper.parseRawToken("10.0.0.9", TOKEN)).thenAnswer(inv -> ResponseData.success(token));
            helper.when(AuthServiceHelper::getContextLog).thenReturn(null);
            MscAuthPermService permService = mock(MscAuthPermService.class);
            when(permService.hasPerm(eq(token), any(MscPermDeclare.class), eq("/user/{id}/list:GET"))).thenAnswer(inv -> ResponseData.SUCCESS);

            filter(permService).doFilter(request("/user/123/list", "GET"), new MockHttpServletResponse(), chain);

            verify(permService).hasPerm(eq(token), any(MscPermDeclare.class), eq("/user/{id}/list:GET"));
            verify(chain).doFilter(any(), any());
        }
    }

    /**
     * 操作日志记录的是实际请求 URI，不是路由模板。
     *
     * @throws Exception 过滤器执行失败
     */
    @Test
    void actionLog_recordsActualUri() throws Exception {
        AuthTokenData token = new AuthTokenData();
        try (MockedStatic<AuthServiceHelper> helper = mockStatic(AuthServiceHelper.class)) {
            helper.when(() -> AuthServiceHelper.parseRawToken(any(), any())).thenAnswer(inv -> ResponseData.success(token));
            MscAuthPermService permService = mock(MscAuthPermService.class);
            when(permService.hasPerm(any(), any(), any())).thenAnswer(inv -> ResponseData.SUCCESS);

            filter(permService).doFilter(request("/user/123/list", "GET"), new MockHttpServletResponse(), mock(FilterChain.class));

            ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
            helper.verify(() -> AuthServiceHelper.setContextLog((uw.auth.service.vo.MscActionLog) captor.capture()));
            assertThat(((uw.auth.service.vo.MscActionLog) captor.getValue()).getApiUri()).isEqualTo("/user/123/list:GET");
        }
    }

    HttpServletRequest request(String uri, String method) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(uri);
        when(request.getMethod()).thenReturn(method);
        when(request.getRemoteAddr()).thenReturn("10.0.0.9");
        when(request.getHeader(AuthServiceConstants.TOKEN_HEADER_PARAM)).thenReturn(TOKEN);
        //Spring 查找 handler 时写入的命中模板
        when(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).thenReturn("/user/{id}/list");
        return request;
    }

    AuthServiceFilter filter(MscAuthPermService permService) throws Exception {
        RequestMappingHandlerMapping mapping = mock(RequestMappingHandlerMapping.class);
        HandlerMethod handler = new HandlerMethod(new Sample(), "list");
        when(mapping.getHandler(any(HttpServletRequest.class))).thenReturn(new HandlerExecutionChain(handler));
        return new AuthServiceFilter(mock(UwAuthServiceProperties.class), mapping, mock(HandlerExceptionResolver.class), permService, mock(LogClient.class), mock(AuthCriticalLogStorage.class));
    }

    /**
     * 带路径变量、声明权限的样例接口。
     */
    static class Sample {

        /**
         * 样例接口：记录操作日志。
         */
        @MscPermDeclare(auth = AuthType.PERM, user = UserType.SAAS, log = uw.auth.service.constant.ActionLog.CRIT)
        public void list() {
        }
    }
}
