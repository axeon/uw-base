package uw.auth.service.advice;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import uw.auth.service.constant.AuthServiceConstants;
import uw.auth.service.exception.*;
import uw.common.response.ResponseData;
import uw.common.util.ExceptionUtils;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;

/**
 * 全局异常处理器。
 * <p>
 * 捕获所有未处理的异常，按异常类型映射为对应的 HTTP 状态码，并统一返回 {@code ResponseData} 错误响应。
 * 认证类异常（TokenInvalid/Expired/Perm 等）映射为各自的业务状态码，其它异常统一为 500。
 * <p>
 * 500 的提示语只含 IP、请求路径、方法与异常摘要；完整堆栈仅在 dev/debug/test 环境（非生产）随 data 返回，其他环境只写日志。
 *
 * @author axeon
 */
@RestControllerAdvice
public class GlobalExceptionAdvice {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionAdvice.class);

    /** 返回堆栈的 profile：非生产环境。 */
    private static final Set<String> DEV_PROFILES = Set.of("dev", "debug", "test");

    /** 是否为 dev/debug/test 环境：是则 500 响应的 data 带完整堆栈。 */
    private final boolean stackToResponse;

    public GlobalExceptionAdvice(Environment environment) {
        stackToResponse = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(DEV_PROFILES::contains);
        log.info("Init GlobalExceptionAdvice. stackToResponse={}", stackToResponse);
    }

    /**
     * 处理所有未捕获的异常，按类型映射 HTTP 状态码并返回统一错误响应。
     *
     * @param ex       抛出的异常
     * @param request  HTTP 请求
     * @param response HTTP 响应
     * @return 统一的 {@code ResponseData} 错误响应（只含状态码与含 IP/路径/方法/异常摘要的提示语）；500 在 dev/debug/test 环境时 data 为完整堆栈、否则为 null；IO 异常（客户端断开）返回 null
     */
    @ExceptionHandler({Throwable.class})
    public ResponseData<String> exceptionHandle(Throwable ex, HttpServletRequest request, HttpServletResponse response) {
        //针对不同类型异常，设置不同的详细消息。
        String userIp = request.getRemoteAddr();
        String msg = "UserIp: [" + userIp + "], Request Path: [" + request.getRequestURI() + "], Method: [" + request.getMethod() + "], Msg: " + ex.toString();
        String data = null;
        // 针对ErrorResponse异常，设置不同的状态码。
        if (ex instanceof ErrorResponse errorResponse) {
            response.setStatus(errorResponse.getStatusCode().value());
            log.warn(msg);
        } else if (ex instanceof TokenInvalidException) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
        } else if (ex instanceof TokenExpiredException) {
            response.setStatus(Integer.parseInt(AuthServiceConstants.HTTP_TOKEN_EXPIRED_CODE));
        } else if (ex instanceof TokenPermException) {
            response.setStatus(Integer.parseInt(AuthServiceConstants.HTTP_FORBIDDEN_CODE));
        } else if (ex instanceof TokenPayException) {
            response.setStatus(Integer.parseInt(AuthServiceConstants.HTTP_PAYMENT_REQUIRED_CODE));
        } else if (ex instanceof TokenServiceException) {
            response.setStatus(Integer.parseInt(AuthServiceConstants.HTTP_SERVICE_UNAVAILABLE_CODE));
        } else if (ex instanceof TokenSudoException) {
            response.setStatus(Integer.parseInt(AuthServiceConstants.HTTP_UPGRADE_REQUIRED_CODE));
        } else if (ex instanceof IOException) {
            //IO异常（如AsyncRequestNotUsableException），一般是客户端主动断开的请求，这里返回null，不返回错误信息。
            log.warn(msg);
            return null;
        } else {
            //其它错误都当做500类异常。
            response.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
            //500类异常，要打印到日志里。
            //堆栈会暴露类名、包结构与框架版本：生产环境只进日志；dev/debug/test 环境放进 data，便于联调时直接定位
            log.error(msg, ex);
            if (stackToResponse) {
                data = ExceptionUtils.exceptionToString(ex);
            }
        }
        return ResponseData.error(data, "http.status." + response.getStatus(), msg);
    }

}
