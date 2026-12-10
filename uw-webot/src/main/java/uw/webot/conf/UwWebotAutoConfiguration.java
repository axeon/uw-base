package uw.webot.conf;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import uw.webot.WebotManager;
import uw.webot.captcha.WebotCaptcha;
import uw.webot.captcha.CaptchaChain;
import uw.webot.captcha.CaptchaSolver;
import uw.webot.captcha.cloud.CapsolverSolver;
import uw.webot.captcha.cloud.TwoCaptchaSolver;
import uw.webot.captcha.local.DdddocrOcr;
import uw.webot.captcha.local.LocalCaptchaSolver;
import uw.webot.exception.WebotCaptchaUnsolvableException;
import uw.webot.intervene.WebotInterventionChannel;
import uw.webot.proxy.WebotProxyPool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * uw-webot 自动配置：验证码求解链、验证码工具与代理池（两个静态入口的配置）、会话管理器。
 * <p>
 * 自己的求解器、人工介入通道是普通 Spring Bean，注册即接入；验证码来源（{@code WebotOtpProvider}）由调用方传给 {@code session.otp}，不用注册。
 * </p>
 *
 * @author axeon
 * @since 1.0.25
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "uw.webot", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(UwWebotProperties.class)
public class UwWebotAutoConfiguration {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(UwWebotAutoConfiguration.class);

    /**
     * 求解链：内置求解器（本地、配置里的云端平台）加调用方注册的求解器，按 {@code uw.webot.captcha.chain} 排序，
     * 没列到的排在后面。本地识别需要模型，模型加载不了时本地只做滑块定位。
     *
     * @param props         配置
     * @param customSolvers 调用方注册的求解器
     * @return 求解链
     */
    @Bean
    @ConditionalOnMissingBean
    protected CaptchaChain webotCaptchaChain(UwWebotProperties props, ObjectProvider<CaptchaSolver> customSolvers) {
        UwWebotProperties.CaptchaProperties captcha = props.getCaptcha();
        List<CaptchaSolver> solvers = new ArrayList<>();
        if (captcha.getLocal().isEnabled()) {
            DdddocrOcr ocr = null;
            try {
                ocr = new DdddocrOcr(captcha.getLocal().getModelDir());
            } catch (WebotCaptchaUnsolvableException e) {
                log.warn("Local captcha OCR is disabled: {}", e.getMessage());
            }
            solvers.add(new LocalCaptchaSolver(ocr));
        }
        for (UwWebotProperties.ProviderProperties provider : captcha.getProviders()) {
            solvers.add(provider.getType() == UwWebotProperties.ProviderType.TWOCAPTCHA
                    ? new TwoCaptchaSolver(provider.getApiKey(), provider.getBaseUrl(), captcha.getPollInterval(), captcha.getBreakerTimeout())
                    : new CapsolverSolver(provider.getApiKey(), provider.getBaseUrl(), captcha.getPollInterval(), captcha.getBreakerTimeout()));
        }
        solvers.addAll(customSolvers.orderedStream().toList());
        List<CaptchaSolver> ordered = new ArrayList<>();
        for (String name : captcha.getChain()) {
            solvers.stream().filter(solver -> solver.name().equals(name)).findFirst().ifPresent(ordered::add);
        }
        for (CaptchaSolver solver : solvers) {
            if (!ordered.contains(solver)) {
                ordered.add(solver);
            }
        }
        log.info("Captcha solver chain: {}", ordered.stream().map(CaptchaSolver::name).toList());
        return new CaptchaChain(ordered);
    }

    /**
     * 验证码工具：方法都是静态的，这个 Bean 只负责把求解链与时间预算写进去，业务里不用注入它。
     *
     * @param chain 求解链
     * @param props 配置
     * @return 验证码工具
     */
    @Bean
    @ConditionalOnMissingBean
    protected WebotCaptcha webotCaptcha(CaptchaChain chain, UwWebotProperties props) {
        return new WebotCaptcha(chain, props.getCaptcha().getSolveTimeout());
    }

    /**
     * 按配置建代理池：构造即按名字登记，业务里用 {@code WebotProxyPool.get(name)} 取，不注入。
     *
     * @param props 配置
     * @return 配置里的全部代理池
     */
    @Bean
    protected List<WebotProxyPool> webotProxyPools(UwWebotProperties props) {
        List<WebotProxyPool> pools = new ArrayList<>();
        for (Map.Entry<String, UwWebotProperties.PoolProperties> entry : props.getProxy().getPools().entrySet()) {
            pools.add(new WebotProxyPool(entry.getKey(), entry.getValue().getServers(),
                    props.getProxy().getMaxFailures(), props.getProxy().getCooldown()));
        }
        return pools;
    }

    /**
     * 会话管理器。
     *
     * @param props    配置
     * @param channels 调用方注册的人工介入通道
     * @return 会话管理器
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    protected WebotManager webotManager(UwWebotProperties props, ObjectProvider<WebotInterventionChannel> channels) {
        return new WebotManager(props, channels.orderedStream().toList());
    }

}
