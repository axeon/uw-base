package uw.webot.conf;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import uw.webot.captcha.CaptchaChain;
import uw.webot.captcha.WebotCaptcha;
import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.CaptchaSolver;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.WebotManager;
import uw.webot.exception.WebotCaptchaUnsolvableException;
import uw.webot.proxy.WebotProxyPool;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UwWebotAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UwWebotAutoConfiguration.class));

    @Test
    void testContext_Defaults_DefaultBeansCreated() {
        runner.run(context -> {
            assertNotNull(context.getBean(WebotManager.class));
            assertNotNull(context.getBean(WebotCaptcha.class));
            // 默认不带云端密钥，链上只有本地求解器；模型目录里没有模型，本地求解器什么都不接
            assertEquals(List.of(), triedOrder(context.getBean(CaptchaChain.class)));
            assertTrue(context.getBean(UwWebotProperties.class).getEvidence().getDir().endsWith("/uw-webot/evidence"));
        });
    }

    @Test
    void testContext_EnabledFalse_NoBeans() {
        runner.withPropertyValues("uw.webot.enabled=false").run(context -> {
            assertFalse(context.containsBean("webotManager"));
        });
    }

    @Test
    void testChain_ConfiguredProvidersAndCustomSolver_OrderedByChain() {
        runner.withPropertyValues(
                        "uw.webot.captcha.chain=twocaptcha,custom,unknown,capsolver,local",
                        "uw.webot.captcha.providers[0].type=capsolver",
                        "uw.webot.captcha.providers[0].api-key=cs-key",
                        "uw.webot.captcha.providers[1].type=twocaptcha",
                        "uw.webot.captcha.providers[1].api-key=tc-key",
                        "uw.webot.captcha.local.enabled=false")
                .withBean(CaptchaSolver.class, () -> new NamedSolver("custom"))
                .run(context -> {
                    assertEquals(List.of("twocaptcha", "custom", "capsolver"), triedOrder(context.getBean(CaptchaChain.class)));
                });
    }

    @Test
    void testChain_UnlistedCustomSolver_AppendedAfterChain() {
        runner.withPropertyValues("uw.webot.captcha.local.enabled=false")
                .withBean(CaptchaSolver.class, () -> new NamedSolver("mine"))
                .run(context -> assertEquals(List.of("mine"), triedOrder(context.getBean(CaptchaChain.class))));
    }

    @Test
    void testManager_ProxyPoolsFromConfig_PoolAvailable() {
        runner.withPropertyValues(
                        "uw.webot.proxy.pools.hk.servers[0].scheme=http",
                        "uw.webot.proxy.pools.hk.servers[0].host=1.1.1.1",
                        "uw.webot.proxy.pools.hk.servers[0].port=8080")
                .run(context -> {
                    WebotProxyPool pool = WebotProxyPool.get("hk");
                    assertNotNull(pool);
                    assertEquals(1, pool.availableCount());
                    assertEquals("1.1.1.1", pool.next().getHost());
                });
    }

    @Test
    void testManager_Close_Idempotent() {
        runner.run(context -> {
            WebotManager manager = context.getBean(WebotManager.class);
            manager.close();
            manager.close();
        });
    }

    /**
     * 每个求解器都试一遍（全部失败），得到求解链的实际顺序。
     */
    private static List<String> triedOrder(CaptchaChain chain) {
        List<String> tried = new ArrayList<>();
        assertThrows(WebotCaptchaUnsolvableException.class, () -> chain.solve(CaptchaKind.IMAGE, "test", Duration.ofSeconds(1),
                (solver, timeout) -> {
                    tried.add(solver.name());
                    throw new WebotCaptchaUnsolvableException("try next");
                }));
        return tried;
    }

    private static final class NamedSolver implements CaptchaSolver {

        private final String name;

        NamedSolver(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public boolean supports(CaptchaKind kind) {
            return true;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public String recognizeImage(byte[] imagePng, Duration timeout) {
            return "x";
        }

        @Override
        public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
            return new WebotSliderSolution(0, 0, 1);
        }

        @Override
        public int rotateAngle(byte[] imagePng, Duration timeout) {
            return 0;
        }

        @Override
        public WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout) {
            return new WebotTokenSolution("t", null);
        }

    }

}
