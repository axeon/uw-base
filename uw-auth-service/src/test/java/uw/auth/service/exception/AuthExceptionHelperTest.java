package uw.auth.service.exception;

import org.junit.jupiter.api.Test;
import uw.common.response.ResponseData;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 鉴权响应码到异常的转换：已知码转各自的认证异常；未识别的码（含空码）转服务不可用异常并带回原始码与信息。
 */
class AuthExceptionHelperTest {

    /**
     * 已知的六种 HTTP 码各自转换。
     */
    @Test
    void knownCodes_convertToOwnException() {
        assertThat(AuthExceptionHelper.convertException(ResponseData.errorCode("401", "a"))).isInstanceOf(TokenInvalidException.class);
        assertThat(AuthExceptionHelper.convertException(ResponseData.errorCode("403", "a"))).isInstanceOf(TokenPermException.class);
        assertThat(AuthExceptionHelper.convertException(ResponseData.errorCode("498", "a"))).isInstanceOf(TokenExpiredException.class);
        assertThat(AuthExceptionHelper.convertException(ResponseData.errorCode("402", "a"))).isInstanceOf(TokenPayException.class);
        assertThat(AuthExceptionHelper.convertException(ResponseData.errorCode("426", "a"))).isInstanceOf(TokenSudoException.class);
        assertThat(AuthExceptionHelper.convertException(ResponseData.errorCode("503", "a"))).isInstanceOf(TokenServiceException.class);
    }

    /**
     * 未识别的业务码：转服务不可用异常，提示语带回原始码与信息。
     */
    @Test
    void unknownCode_convertsToServiceUnavailableWithOriginalCode() {
        RuntimeException ex = AuthExceptionHelper.convertException(ResponseData.errorCode("uw.auth.center.user.state.error", "user disabled"));

        assertThat(ex).isInstanceOf(TokenServiceException.class);
        assertThat(ex.getMessage()).isEqualTo("[code=uw.auth.center.user.state.error]user disabled");
    }

    /**
     * 空码：同样转服务不可用异常，不返回 null。
     */
    @Test
    void blankCode_convertsToServiceUnavailable() {
        RuntimeException ex = AuthExceptionHelper.convertException(ResponseData.error(null, null, "unknown"));

        assertThat(ex).isInstanceOf(TokenServiceException.class);
        assertThat(ex.getMessage()).isEqualTo("[code=null]unknown");
    }
}
