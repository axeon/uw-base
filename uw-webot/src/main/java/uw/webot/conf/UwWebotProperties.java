package uw.webot.conf;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import uw.webot.proxy.WebotProxyEndpoint;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * uw-webot 配置属性，前缀 {@code uw.webot}。
 *
 * @author axeon
 * @since 1.0.0
 */
@Validated
@ConfigurationProperties(prefix = "uw.webot")
public class UwWebotProperties {

    /**
     * 是否启用。
     */
    private boolean enabled = true;

    /**
     * 同时打开的会话上限。每个会话独占一个驱动进程和一个浏览器进程，无头模式下约 340 MB。
     */
    @Min(1)
    private int maxSessions = 8;

    /**
     * 达到会话上限时等待的时长，超时抛 WebotException。
     */
    private Duration acquireTimeout = Duration.ofSeconds(60);

    /**
     * 提交过代码块的会话，多久没有再提交就自动关闭，0 表示不自动关闭。打开后一直没提交过代码块、正在执行代码块、
     * 正在等验证码或人工答复（{@code session.waitingOn}）的会话不算空闲。
     */
    private Duration idleTimeout = Duration.ofMinutes(15);

    /**
     * 会话相关配置。
     */
    @Valid
    private SessionProperties session = new SessionProperties();

    /**
     * 浏览器相关配置。
     */
    @Valid
    private BrowserProperties browser = new BrowserProperties();

    /**
     * 失败证据相关配置。
     */
    @Valid
    private EvidenceProperties evidence = new EvidenceProperties();

    /**
     * 验证码相关配置。
     */
    @Valid
    private CaptchaProperties captcha = new CaptchaProperties();

    /**
     * 代理相关配置。
     */
    @Valid
    private ProxyProperties proxy = new ProxyProperties();

    /**
     * 人工介入相关配置。
     */
    @Valid
    private InterventionProperties intervention = new InterventionProperties();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxSessions() {
        return maxSessions;
    }

    public void setMaxSessions(int maxSessions) {
        this.maxSessions = maxSessions;
    }

    public Duration getAcquireTimeout() {
        return acquireTimeout;
    }

    public void setAcquireTimeout(Duration acquireTimeout) {
        this.acquireTimeout = acquireTimeout;
    }

    public Duration getIdleTimeout() {
        return idleTimeout;
    }

    public void setIdleTimeout(Duration idleTimeout) {
        this.idleTimeout = idleTimeout;
    }

    public SessionProperties getSession() {
        return session;
    }

    public void setSession(SessionProperties session) {
        this.session = session;
    }

    public BrowserProperties getBrowser() {
        return browser;
    }

    public void setBrowser(BrowserProperties browser) {
        this.browser = browser;
    }

    public EvidenceProperties getEvidence() {
        return evidence;
    }

    public void setEvidence(EvidenceProperties evidence) {
        this.evidence = evidence;
    }

    public CaptchaProperties getCaptcha() {
        return captcha;
    }

    public void setCaptcha(CaptchaProperties captcha) {
        this.captcha = captcha;
    }

    public ProxyProperties getProxy() {
        return proxy;
    }

    public void setProxy(ProxyProperties proxy) {
        this.proxy = proxy;
    }

    public InterventionProperties getIntervention() {
        return intervention;
    }

    public void setIntervention(InterventionProperties intervention) {
        this.intervention = intervention;
    }

    /**
     * 会话相关配置。
     */
    @Valid
    public static class SessionProperties {

        /**
         * run() 代码块的兜底超时。Playwright 调用自身有 action-timeout，一般到不了这里。
         */
        private Duration runTimeout = Duration.ofMinutes(15);

        /**
         * Playwright 调用（导航、点击、填充等）的默认超时。
         */
        private Duration actionTimeout = Duration.ofSeconds(30);

        /**
         * 单个会话的页签数上限。
         */
        @Min(1)
        private int maxTabs = 20;

        /**
         * 打开会话（启动驱动、浏览器、创建 Context）的超时。
         */
        private Duration openTimeout = Duration.ofSeconds(60);

        public Duration getRunTimeout() {
            return runTimeout;
        }

        public void setRunTimeout(Duration runTimeout) {
            this.runTimeout = runTimeout;
        }

        public Duration getActionTimeout() {
            return actionTimeout;
        }

        public void setActionTimeout(Duration actionTimeout) {
            this.actionTimeout = actionTimeout;
        }

        public int getMaxTabs() {
            return maxTabs;
        }

        public void setMaxTabs(int maxTabs) {
            this.maxTabs = maxTabs;
        }

        public Duration getOpenTimeout() {
            return openTimeout;
        }

        public void setOpenTimeout(Duration openTimeout) {
            this.openTimeout = openTimeout;
        }

    }

    /**
     * 浏览器相关配置。启动参数对整个会话生效，不随页签变化。
     */
    @Valid
    public static class BrowserProperties {

        /**
         * 无头模式：{@code shell} 是 Playwright 默认的无头壳（轻量），{@code chromium} 是完整版 Chromium 的无头模式（更接近真实浏览器，每会话多约 370 MB）。
         */
        private String channel = Channel.SHELL;

        /**
         * 是否无头运行。
         */
        private boolean headless = true;

        /**
         * 额外启动参数，追加在框架内置参数之后。
         */
        private List<String> args = new ArrayList<>();

        /**
         * 是否关闭 Chromium 沙箱，容器内运行时按需打开。
         */
        private boolean noSandbox = false;

        public String getChannel() {
            return channel;
        }

        public void setChannel(String channel) {
            this.channel = channel;
        }

        public boolean isHeadless() {
            return headless;
        }

        public void setHeadless(boolean headless) {
            this.headless = headless;
        }

        public List<String> getArgs() {
            return args;
        }

        public void setArgs(List<String> args) {
            this.args = args;
        }

        public boolean isNoSandbox() {
            return noSandbox;
        }

        public void setNoSandbox(boolean noSandbox) {
            this.noSandbox = noSandbox;
        }

        /**
         * 可选的无头模式取值。
         */
        public static final class Channel {

            /**
             * 无头壳（默认）。
             */
            public static final String SHELL = "shell";

            /**
             * 完整版 Chromium 的无头模式。
             */
            public static final String CHROMIUM = "chromium";

            private Channel() {
            }

        }

    }

    /**
     * 失败证据相关配置。
     */
    @Valid
    public static class EvidenceProperties {

        /**
         * 证据（截图）的保存目录。
         */
        private String dir = System.getProperty("java.io.tmpdir") + "/uw-webot/evidence";

        public String getDir() {
            return dir;
        }

        public void setDir(String dir) {
            this.dir = dir;
        }

    }

    /**
     * 验证码相关配置。
     */
    @Valid
    public static class CaptchaProperties {

        /**
         * 尝试顺序，每项是求解器的 name()（内置有 local、capsolver、twocaptcha）。前一个失败才轮到下一个；没列到的求解器排在最后。
         */
        private List<String> chain = new ArrayList<>();

        /**
         * 本地识别配置。
         */
        @Valid
        private LocalProperties local = new LocalProperties();

        /**
         * 云端平台配置，按配置顺序创建。
         */
        @Valid
        private List<ProviderProperties> providers = new ArrayList<>();

        /**
         * 单次云端解题（提交到拿到结果）的总超时。
         */
        private Duration solveTimeout = Duration.ofMinutes(3);

        /**
         * 查询结果的间隔。
         */
        private Duration pollInterval = Duration.ofSeconds(5);

        /**
         * 余额不足或密钥错误后，该平台的熔断时长。
         */
        private Duration breakerTimeout = Duration.ofMinutes(5);

        public List<String> getChain() {
            return chain;
        }

        public void setChain(List<String> chain) {
            this.chain = chain;
        }

        public LocalProperties getLocal() {
            return local;
        }

        public void setLocal(LocalProperties local) {
            this.local = local;
        }

        public List<ProviderProperties> getProviders() {
            return providers;
        }

        public void setProviders(List<ProviderProperties> providers) {
            this.providers = providers;
        }

        public Duration getSolveTimeout() {
            return solveTimeout;
        }

        public void setSolveTimeout(Duration solveTimeout) {
            this.solveTimeout = solveTimeout;
        }

        public Duration getPollInterval() {
            return pollInterval;
        }

        public void setPollInterval(Duration pollInterval) {
            this.pollInterval = pollInterval;
        }

        public Duration getBreakerTimeout() {
            return breakerTimeout;
        }

        public void setBreakerTimeout(Duration breakerTimeout) {
            this.breakerTimeout = breakerTimeout;
        }

    }

    /**
     * 本地验证码识别配置。模型文件来自 ddddocr（MIT）：把安装包里的 common_old.onnx 放到 model-dir 下，字符集随模块自带。
     */
    @Valid
    public static class LocalProperties {

        /**
         * 是否启用本地识别。
         */
        private boolean enabled = true;

        /**
         * 模型目录，留空表示不加载模型（滑块缺口定位不依赖模型，仍然可用）。
         */
        private String modelDir = "";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getModelDir() {
            return modelDir;
        }

        public void setModelDir(String modelDir) {
            this.modelDir = modelDir;
        }

    }

    /**
     * 云端验证码平台。
     */
    public enum ProviderType {

        /**
         * Capsolver。
         */
        CAPSOLVER,

        /**
         * 2Captcha。
         */
        TWOCAPTCHA

    }

    /**
     * 云端验证码平台配置。
     */
    @Valid
    public static class ProviderProperties {

        /**
         * 平台类型。求解器名即平台类型（小写），没出现在 chain 里的求解器排在链尾。
         */
        @NotNull
        private ProviderType type = ProviderType.CAPSOLVER;

        /**
         * 平台密钥。
         */
        @NotBlank
        private String apiKey;

        /**
         * 接口地址，留空用平台默认地址。
         */
        private String baseUrl = "";

        public ProviderType getType() {
            return type;
        }

        public void setType(ProviderType type) {
            this.type = type;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }


    }

    /**
     * 代理相关配置。
     */
    @Valid
    public static class ProxyProperties {

        /**
         * 代理连续失败达到 max-failures 后的冷却时长。
         */
        private Duration cooldown = Duration.ofMinutes(5);

        /**
         * 代理进入冷却前的连续失败次数。
         */
        @Min(1)
        private int maxFailures = 3;

        /**
         * 代理池，键是池名。
         */
        private Map<String, PoolProperties> pools = new LinkedHashMap<>();

        public Duration getCooldown() {
            return cooldown;
        }

        public void setCooldown(Duration cooldown) {
            this.cooldown = cooldown;
        }

        public int getMaxFailures() {
            return maxFailures;
        }

        public void setMaxFailures(int maxFailures) {
            this.maxFailures = maxFailures;
        }

        public Map<String, PoolProperties> getPools() {
            return pools;
        }

        public void setPools(Map<String, PoolProperties> pools) {
            this.pools = pools;
        }

    }

    /**
     * 单个代理池配置。
     */
    @Valid
    public static class PoolProperties {

        /**
         * 代理端点列表。
         */
        @Valid
        private List<WebotProxyEndpoint> servers = new ArrayList<>();

        public List<WebotProxyEndpoint> getServers() {
            return servers;
        }

        public void setServers(List<WebotProxyEndpoint> servers) {
            this.servers = servers;
        }

    }

    /**
     * 人工介入相关配置。
     */
    @Valid
    public static class InterventionProperties {

        /**
         * 等待人工答复的默认时长。
         */
        private Duration timeout = Duration.ofMinutes(10);

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

    }

}
