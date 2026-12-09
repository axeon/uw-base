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

    /**
     * 没有构建产物：除启动时间外字段为空值，应用名称回落到 spring.application.name。
     */
    @Test
    void of_withoutGitProperties_fieldsEmpty() {
        SysAppInfo appInfo = SysAppInfoHelper.of(new Properties(), new MockEnvironment().withProperty("spring.application.name", "demo-center"));

        assertThat(appInfo.getAppName()).isEqualTo("demo-center");
        assertThat(appInfo.getAppVersion()).isNull();
        assertThat(appInfo.getGitCommit()).isNull();
        assertThat(appInfo.getGitBranch()).isNull();
        assertThat(appInfo.getCommitTime()).isNull();
        assertThat(appInfo.getBuildTime()).isNull();
        assertThat(appInfo.getStartTime()).isNotNull();
    }

    /**
     * 构造 UTC 时刻。
     *
     * @param year   年
     * @param month  月
     * @param day    日
     * @param hour   时
     * @param minute 分
     * @param second 秒
     * @param millis 毫秒
     * @return UTC 时刻
     */
    /**
     * 生效的 profile 列表按 Spring 给出的顺序输出；没有生效的 profile 时为空列表。
     */
    @Test
    void of_readsActiveProfiles() {
        SysAppInfo none = SysAppInfoHelper.of(new Properties(), new MockEnvironment());
        MockEnvironment devEnvironment = new MockEnvironment().withProperty("spring.application.name", "demo-center");
        devEnvironment.setActiveProfiles("test", "async");

        SysAppInfo dev = SysAppInfoHelper.of(new Properties(), devEnvironment);

        assertThat(none.getActiveProfiles()).isEmpty();
        assertThat(dev.getActiveProfiles()).containsExactly("test", "async");
    }

    private static Date time(int year, int month, int day, int hour, int minute, int second, int millis) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        calendar.clear();
        calendar.set(year, month, day, hour, minute, second);
        calendar.set(Calendar.MILLISECOND, millis);
        return calendar.getTime();
    }

}
