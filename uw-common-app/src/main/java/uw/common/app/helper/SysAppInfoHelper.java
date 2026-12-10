package uw.common.app.helper;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import uw.common.app.vo.SysAppInfo;
import uw.common.util.DateTools;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Properties;

/**
 * 应用版本信息 Helper。
 * <p>
 * 创建时读取 classpath 上的 {@value #GIT_PROPERTIES}（git-commit-id-maven-plugin 在构建时生成），
 * 组装成 {@link SysAppInfo} 并输出一行启动日志，之后经 {@link #getAppInfo()} 取用。
 * 由 uw-common-app 注册为 Bean（只为创建时读一次并打日志），业务里直接调静态方法 {@link #getAppInfo()}，不用注入。未经 Maven 打包直接运行（IDE、单测）时文件不存在，对应字段为空值。
 * </p>
 */
public class SysAppInfoHelper {

    /**
     * 日志记录器。
     */
    private static final Logger logger = LoggerFactory.getLogger(SysAppInfoHelper.class);

    /**
     * git 提交信息文件。
     */
    public static final String GIT_PROPERTIES = "git.properties";

    /**
     * 应用版本信息。
     */
    private static final SysAppInfo appInfo = new SysAppInfo();

    /**
     * 构造函数：读取 git.properties 并输出启动日志。
     *
     * @param environment Spring 环境，从中取 spring.application.name 作为应用名称
     */
    public SysAppInfoHelper(Environment environment) {
        Properties properties = new Properties();
        Resource resource = new ClassPathResource(GIT_PROPERTIES);
        if (resource.exists()) {
            try (InputStream inputStream = resource.getInputStream()) {
                properties.load(inputStream);
            } catch (IOException e) {
                throw new IllegalStateException("failed to load " + GIT_PROPERTIES, e);
            }
        }
        appInfo.setAppName(environment.getProperty("spring.application.name"));
        appInfo.setAppVersion(properties.getProperty("git.build.version"));
        appInfo.setGitCommit(properties.getProperty("git.commit.id"));
        appInfo.setGitBranch(properties.getProperty("git.branch"));
        appInfo.setActiveProfiles(List.of(environment.getActiveProfiles()));
        appInfo.setCommitTime(parseTime(properties.getProperty("git.commit.time")));
        appInfo.setBuildTime(parseTime(properties.getProperty("git.build.time")));
        appInfo.setStartTime(new Date());
        logger.info("SysAppInfo: name={} version={} commit={} branch={} buildTime={} commitTime={} startTime={}",
                appInfo.getAppName(), appInfo.getAppVersion(), appInfo.getGitCommit(), appInfo.getGitBranch(),
                DateTools.dateToString(appInfo.getBuildTime(), DateTools.DATE_MILLIS_ISO),
                DateTools.dateToString(appInfo.getCommitTime(), DateTools.DATE_MILLIS_ISO),
                DateTools.dateToString(appInfo.getStartTime(), DateTools.DATE_MILLIS_ISO));
    }

    /**
     * 获取应用版本信息。
     *
     * @return 应用版本信息
     */
    public static SysAppInfo getAppInfo() {
        return appInfo;
    }

    /**
     * 解析 ISO-8601 时间（{@code 2026-12-09T10:00:00+08:00}）。
     *
     * @param time 时间字符串
     * @return 时间，入参为空时返回 null
     */
    private static Date parseTime(String time) {
        return StringUtils.isBlank(time) ? null : Date.from(Instant.parse(time));
    }

}
