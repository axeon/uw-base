package uw.common.app.controller;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import uw.auth.service.annotation.MscPermDeclare;
import uw.auth.service.annotation.ResponseAdviceIgnore;
import uw.common.app.helper.SysAppInfoHelper;
import uw.common.app.vo.SysAppInfo;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 应用版本信息接口的对外契约：路径固定为 /sys/info、GET 方法、匿名访问（不加权限声明，否则过滤器会要求 Token），
 * 返回的就是装载器持有的同一份数据，并且不包 ResponseData。
 */
class SysAppInfoControllerTest {

    /**
     * 路径、方法与匿名契约。
     *
     * @throws NoSuchMethodException 接口方法不存在
     */
    @Test
    void mapping_isGetSysInfoWithoutAuth() throws NoSuchMethodException {
        assertThat(SysAppInfoController.class.getAnnotation(RequestMapping.class).value()).containsExactly("/sys/info");
        Method method = SysAppInfoController.class.getMethod("info");
        assertThat(method.isAnnotationPresent(GetMapping.class)).isTrue();
        assertThat(method.isAnnotationPresent(MscPermDeclare.class)).isFalse();
        assertThat(SysAppInfoController.class.isAnnotationPresent(MscPermDeclare.class)).isFalse();
        assertThat(SysAppInfoController.class.getAnnotation(ResponseAdviceIgnore.class)).isNotNull();
        assertThat(method.getReturnType()).isEqualTo(SysAppInfo.class);
    }

    /**
     * 返回装载器的同一份数据。
     *
     * @throws NoSuchMethodException 接口方法不存在
     */
    @Test
    void info_returnsLoaderData() throws NoSuchMethodException {
        SysAppInfoHelper loader = new SysAppInfoHelper(new MockEnvironment().withProperty("spring.application.name", "demo-center"));

        SysAppInfo info = new SysAppInfoController().info();

        assertThat(info).isSameAs(loader.getAppInfo());
        assertThat(info.getAppName()).isEqualTo("demo-center");
    }

}
