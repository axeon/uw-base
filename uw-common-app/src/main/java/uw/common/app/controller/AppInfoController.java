package uw.common.app.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uw.auth.service.annotation.MscPermDeclare;
import uw.auth.service.constant.AuthType;
import uw.auth.service.constant.UserType;
import uw.common.app.AppInfoLoader;
import uw.common.app.vo.AppInfo;
import uw.common.response.ResponseData;

/**
 * 应用版本信息控制器。
 * <p>
 * 供运维与前端查询当前进程的版本与提交信息。任意已登录用户可访问（不依赖权限表）。
 * </p>
 */
@RestController
@RequestMapping("/uw/appInfo")
public class AppInfoController {

    /**
     * 应用版本信息装载器。
     */
    private final AppInfoLoader appInfoLoader;

    /**
     * 构造函数。
     *
     * @param appInfoLoader 应用版本信息装载器
     */
    public AppInfoController(AppInfoLoader appInfoLoader) {
        this.appInfoLoader = appInfoLoader;
    }

    /**
     * 查询应用版本信息。
     *
     * @return 应用版本信息
     */
    @GetMapping
    @MscPermDeclare(user = UserType.ANY, auth = AuthType.USER, name = "应用版本信息")
    public ResponseData<AppInfo> info() {
        return ResponseData.success(appInfoLoader.getAppInfo());
    }

}
