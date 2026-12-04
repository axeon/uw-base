package uw.auth.service.exception;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.auth.service.constant.AuthServiceConstants;
import uw.common.response.ResponseData;

/**
 * 认证异常转换辅助类。
 * <p>
 * 将 {@code ResponseData} 携带的业务错误码转换为对应的运行时异常，
 * 供 {@code AuthServiceFilter} 调用 {@code HandlerExceptionResolver} 统一处理，
 * 再由 {@code GlobalExceptionAdvice} 映射为 HTTP 状态码。未识别的响应码一律按 503 拒绝，不放行也不返回空响应。
 *
 * @author axeon
 * @see uw.auth.service.advice.GlobalExceptionAdvice
 */
public class AuthExceptionHelper {

    private static final Logger logger = LoggerFactory.getLogger(AuthExceptionHelper.class);

    /**
     * 将 ResponseData 的 code 转换为对应的认证运行时异常。
     *
     * @param responseData 鉴权流程产生的响应数据
     * @return 对应的 RuntimeException；code 未识别（含空码）时返回 {@link TokenServiceException}（503），提示语带回原始码与信息
     */
    public static RuntimeException convertException(ResponseData<?> responseData) throws RuntimeException {
        String code = responseData.getCode();
        if (AuthServiceConstants.HTTP_UNAUTHORIZED_CODE.equals(code)) {
            return new TokenInvalidException(responseData.getMsg());
        } else if (AuthServiceConstants.HTTP_FORBIDDEN_CODE.equals(code)) {
            return new TokenPermException(responseData.getMsg());
        } else if (AuthServiceConstants.HTTP_TOKEN_EXPIRED_CODE.equals(code)) {
            return new TokenExpiredException(responseData.getMsg());
        } else if (AuthServiceConstants.HTTP_PAYMENT_REQUIRED_CODE.equals(code)) {
            return new TokenPayException(responseData.getMsg());
        } else if (AuthServiceConstants.HTTP_UPGRADE_REQUIRED_CODE.equals(code)) {
            return new TokenSudoException(responseData.getMsg());
        } else if (AuthServiceConstants.HTTP_SERVICE_UNAVAILABLE_CODE.equals(code)) {
            return new TokenServiceException(responseData.getMsg());
        } else {
            //未识别的响应码（含空码）：按服务不可用拒绝，提示语带回原始码与信息；不写响应会表现为空的200
            logger.warn("Auth response code unrecognized, code=[{}], msg=[{}]", StringUtils.defaultString(code), responseData.getMsg());
            return new TokenServiceException("[code=" + code + "]" + responseData.getMsg());
        }
    }

}
