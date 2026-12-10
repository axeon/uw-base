package uw.common.app.helper;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import uw.common.app.vo.SysAppInfo;

import java.util.Calendar;
import java.util.Date;
import java.util.Properties;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 应用版本信息装载：classpath 上有 git.properties 时逐项读取（时间带时区偏移，按绝对时刻解析），没有构建产物时除启动时间外
 * 字段为空、应用名称取 spring.application.name。
 */
class SysAppInfoHelperTest {

    /**
     * classpath 上有 git.properties：版本、提交、分支与各时间全部读出，应用名称取 spring.application.name，时间按绝对时刻解析。
     */
    @Test
    void constructor_readsGitProperties() {
        SysAppInfo appInfo = new SysAppInfoHelper(new MockEnvironment().withProperty("spring.application.name", "uw-auth-center")).getAppInfo();

        assertThat(appInfo.getAppName()).isEqualTo("uw-auth-center");
        assertThat(appInfo.getAppVersion()).isEqualTo("6.2.5");
        assertThat(appInfo.getGitCommit()).isEqualTo("1fd5b41a2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f");
        assertThat(appInfo.getGitBranch()).isEqualTo("main");
        assertThat(appInfo.getCommitTime()).isEqualTo(time(2026, Calendar.DECEMBER, 9, 1, 0, 0, 0));
        assertThat(appInfo.getBuildTime()).isEqualTo(time(2026, Calendar.DECEMBER, 9, 2, 30, 0, 0));
        assertThat(appInfo.getStartTime()).isNotNull();
    }


    private static Date time(int year, int month, int day, int hour, int minute, int second, int millis) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        calendar.clear();
        calendar.set(year, month, day, hour, minute, second);
        calendar.set(Calendar.MILLISECOND, millis);
        return calendar.getTime();
    }

}
