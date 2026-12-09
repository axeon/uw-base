package uw.common.app.vo;

import java.util.Date;
import java.util.List;

/**
 * 应用版本信息。
 * <p>
 * 除 activeProfiles（取自 Spring 环境）外，数据来自构建产物：{@code git.properties}（git-commit-id-maven-plugin 生成）；
 * 未经 Maven 打包直接运行（IDE、单测）时该文件可能缺失，对应字段为空值。
 * </p>
 */
public class SysAppInfo {

    /**
     * 应用名称（Maven artifactId）。
     */
    private String appName;

    /**
     * 应用版本（Maven version）。
     */
    private String appVersion;

    /**
     * 最近一次提交的 id。
     */
    private String gitCommit;

    /**
     * 构建所在的分支。
     */
    private String gitBranch;
    
    /**
     * 生效的 profile 列表。
     */
    private List<String> activeProfiles;

    /**
     * 最近一次提交的时间。
     */
    private Date commitTime;

    /**
     * 构建时间。
     */
    private Date buildTime;

    /**
     * 进程启动时间。
     */
    private Date startTime;

    /**
     * 获取应用名称。
     *
     * @return 应用名称
     */
    public String getAppName() {
        return appName;
    }

    /**
     * 设置应用名称。
     *
     * @param appName 应用名称
     */
    public void setAppName(String appName) {
        this.appName = appName;
    }

    /**
     * 获取应用版本。
     *
     * @return 应用版本
     */
    public String getAppVersion() {
        return appVersion;
    }

    /**
     * 设置应用版本。
     *
     * @param appVersion 应用版本
     */
    public void setAppVersion(String appVersion) {
        this.appVersion = appVersion;
    }

    /**
     * 获取最近一次提交的 id。
     *
     * @return 提交 id
     */
    public String getGitCommit() {
        return gitCommit;
    }

    /**
     * 设置最近一次提交的 id。
     *
     * @param gitCommit 提交 id
     */
    public void setGitCommit(String gitCommit) {
        this.gitCommit = gitCommit;
    }

    /**
     * 获取构建所在的分支。
     *
     * @return 分支名
     */
    public String getGitBranch() {
        return gitBranch;
    }

    /**
     * 设置构建所在的分支。
     *
     * @param gitBranch 分支名
     */
    public void setGitBranch(String gitBranch) {
        this.gitBranch = gitBranch;
    }

    /**
     * 获取生效的 profile 列表。
     *
     * @return 生效的 profile 列表，没有生效的 profile 时为空列表
     */
    public List<String> getActiveProfiles() {
        return activeProfiles;
    }

    /**
     * 设置生效的 profile 列表。
     *
     * @param activeProfiles 生效的 profile 列表
     */
    public void setActiveProfiles(List<String> activeProfiles) {
        this.activeProfiles = activeProfiles;
    }

    /**
     * 获取最近一次提交的时间。
     *
     * @return 提交时间
     */
    public Date getCommitTime() {
        return commitTime;
    }

    /**
     * 设置最近一次提交的时间。
     *
     * @param commitTime 提交时间
     */
    public void setCommitTime(Date commitTime) {
        this.commitTime = commitTime;
    }

    /**
     * 获取构建时间。
     *
     * @return 构建时间
     */
    public Date getBuildTime() {
        return buildTime;
    }

    /**
     * 设置构建时间。
     *
     * @param buildTime 构建时间
     */
    public void setBuildTime(Date buildTime) {
        this.buildTime = buildTime;
    }

    /**
     * 获取进程启动时间。
     *
     * @return 启动时间
     */
    public Date getStartTime() {
        return startTime;
    }

    /**
     * 设置进程启动时间。
     *
     * @param startTime 启动时间
     */
    public void setStartTime(Date startTime) {
        this.startTime = startTime;
    }

}
