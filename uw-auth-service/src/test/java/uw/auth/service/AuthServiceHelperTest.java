package uw.auth.service;

import org.junit.jupiter.api.Test;
import uw.auth.service.annotation.MscPermDeclare;
import uw.auth.service.constant.AuthType;
import uw.auth.service.constant.TokenType;
import uw.auth.service.constant.UserType;
import uw.auth.service.service.MscAuthPermService;
import uw.auth.service.token.AuthTokenData;
import uw.common.response.ResponseData;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 匿名 token 的访问范围：它是客户端自报的访客标识，解析后 tokenType 为 NONE，
 * 只能访问不鉴权(NONE)的接口；TEMP 接口留给认证中心签发的临时 token。
 */
class AuthServiceHelperTest {

    /**
     * 匿名 token 解析：类型为 NONE，自报的商户与运营商照常带出。
     */
    @Test
    void anonymousToken_isTokenTypeNone() {
        ResponseData<AuthTokenData> response = AuthServiceHelper.parseRawToken("10.0.0.9", "Bearer " + AuthServiceHelper.genAnonymousToken(7, 5));

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getTokenType()).isEqualTo(TokenType.NONE.getValue());
        assertThat(response.getData().getUserType()).isEqualTo(UserType.ANY.getValue());
        assertThat(response.getData().getSaasId()).isEqualTo(7L);
        assertThat(response.getData().getMchId()).isEqualTo(5L);
    }

    /**
     * 匿名 token 进不了 TEMP 接口；认证中心签发的临时 token（TEMP）可以。
     */
    @Test
    void anonymousToken_cannotAccessTempApi() throws Exception {
        MscAuthPermService permService = new MscAuthPermService();
        MscPermDeclare tempApi = tempApi();

        AuthTokenData anonymous = AuthServiceHelper.parseRawToken("10.0.0.9", "Bearer " + AuthServiceHelper.genAnonymousToken(7, 5)).getData();
        assertThat(permService.hasPerm(anonymous, tempApi, "/user/mfaTypes:GET").isSuccess()).isFalse();

        AuthTokenData temp = new AuthTokenData();
        temp.setUserType(UserType.SAAS.getValue());
        temp.setTokenType(TokenType.TEMP.getValue());
        assertThat(permService.hasPerm(temp, tempApi, "/user/mfaTypes:GET").isSuccess()).isTrue();
    }

    /**
     * 匿名 token 可以访问不鉴权(NONE)的接口。
     */
    @Test
    void anonymousToken_canAccessNoneApi() throws Exception {
        AuthTokenData anonymous = AuthServiceHelper.parseRawToken("10.0.0.9", "Bearer " + AuthServiceHelper.genAnonymousToken(7, 5)).getData();

        assertThat(new MscAuthPermService().hasPerm(anonymous, noneApi(), "/x:GET").isSuccess()).isTrue();
    }

    MscPermDeclare tempApi() throws Exception {
        return declare("temp");
    }

    MscPermDeclare noneApi() throws Exception {
        return declare("none");
    }

    MscPermDeclare declare(String name) throws Exception {
        Method method = Sample.class.getDeclaredMethod(name);
        return method.getAnnotation(MscPermDeclare.class);
    }

    /**
     * 提供注解用的样例接口。
     */
    static class Sample {

        /**
         * 临时授权接口。
         */
        @MscPermDeclare(auth = AuthType.TEMP)
        public void temp() {
        }

        /**
         * 不鉴权接口。
         */
        @MscPermDeclare(auth = AuthType.NONE)
        public void none() {
        }
    }
}
