package uw.common.app;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import uw.common.app.vo.AppInfoVo;
import uw.common.util.DateTools;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Date;
import java.util.Properties;

/**
 * 应用版本信息装载器。
 * <p>
 * 读取 classpath 上的 {@value #GIT_PROPERTIES}（git-commit-id-maven-plugin 在构建时生成），
 * 组装成 {@link AppInfoVo} 后以静态门面提供：{@link #load} 在应用启动时调用一次，
 * {@link #get} 供接口取用。未经 Maven 打包直接运行（IDE、单测）时文件不存在，对应字段为空值。
 * </p>
 */
public final class AppInfoLoader {

    /**
     * 日志记录器。
     */
    private static final Logger logger = LoggerFactory.getLogger(AppInfoLoader.class);

    /**
     * git 提交信息文件。
     */
    public static final String GIT_PROPERTIES = "git.properties";

    /**
     * 应用版本信息。
     */
    private static AppInfoVo appInfo;

    /**
     * 私有构造器，禁止实例化。
     */
    private AppInfoLoader() {
    }

    /**
     * 装载应用版本信息并输出一行启动日志。
     *
     * @param environment Spring 环境，从中取 spring.application.name 作为应用名称
     * @return 应用版本信息
     */
    public static synchronized AppInfoVo load(Environment environment) {
        if (appInfo == null) {
            Properties properties = new Properties();
            Resource resource = new ClassPathResource(GIT_PROPERTIES);
            if (resource.exists()) {
                try (InputStream inputStream = resource.getInputStream()) {
                    properties.load(inputStream);
                } catch (IOException e) {
                    throw new IllegalStateException("failed to load " + GIT_PROPERTIES, e);
                }
            }
            appInfo = of(properties, environment);
            logger.info("AppInfo: name={} version={} commit={} branch={} buildTime={} commitTime={} startTime={}",
                    appInfo.getAppName(), appInfo.getAppVersion(), appInfo.getGitCommit(), appInfo.getGitBranch(),
                    DateTools.dateToString(appInfo.getBuildTime(), DateTools.DATE_MILLIS_ISO),
                    DateTools.dateToString(appInfo.getCommitTime(), DateTools.DATE_MILLIS_ISO),
                    DateTools.dateToString(appInfo.getStartTime(), DateTools.DATE_MILLIS_ISO));
        }
        return appInfo;
    }

    /**
     * 获取已装载的应用版本信息。
     *
     * @return 应用版本信息，未装载时为 null
     */
    public static AppInfoVo get() {
        return appInfo;
    }

    /**
     * 由已读取的属性组装应用版本信息。
     *
     * @param properties  属性集合（git.*）
     * @param environment Spring 环境，从中取 spring.application.name 作为应用名称
     * @return 应用版本信息
     */
    public static AppInfoVo of(Properties properties, Environment environment) {
        AppInfoVo info = new AppInfoVo();
        info.setAppName(environment.getProperty("spring.application.name"));
        info.setAppVersion(properties.getProperty("git.build.version"));
        info.setGitCommit(properties.getProperty("git.commit.id"));
        info.setGitBranch(properties.getProperty("git.branch"));
        info.setCommitTime(parseTime(properties.getProperty("git.commit.time")));
        info.setBuildTime(parseTime(properties.getProperty("git.build.time")));
        info.setStartTime(new Date());
        return info;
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
