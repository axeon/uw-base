package uw.common.app.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uw.common.app.helper.SysAppInfoHelper;
import uw.common.app.vo.SysAppInfo;
import uw.common.response.ResponseData;

/**
 * 应用版本信息控制器。
 * <p>
 * 供运维与前端查询当前进程的版本与提交信息。匿名接口：不加 {@code @MscPermDeclare}，不校验 Token；
 * 因此只输出构建信息（版本、提交、分支、时间），不放主机、端口、JDK 版本等会扩大攻击面的内容。
 * </p>
 */
@RestController
@RequestMapping("/sys/info")
public class SysAppInfoController {

    /**
     * 应用版本信息装载器。
     */
    private final SysAppInfoHelper sysAppInfoHelper;

    /**
     * 构造函数。
     *
     * @param sysAppInfoHelper 应用版本信息装载器
     */
    public SysAppInfoController(SysAppInfoHelper sysAppInfoHelper) {
        this.sysAppInfoHelper = sysAppInfoHelper;
    }

    /**
     * 查询应用版本信息。
     *
     * @return 应用版本信息
     */
    @GetMapping
    public ResponseData<SysAppInfo> info() {
        return ResponseData.success(sysAppInfoHelper.getAppInfo());
    }

}
