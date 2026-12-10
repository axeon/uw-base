package uw.webot.captcha;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.common.util.SystemClock;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.time.Duration;
import java.util.List;
import java.util.function.BiFunction;

/**
 * 求解链：按顺序尝试支持该类型的求解器，前一个失败才换下一个。
 *
 * @author axeon
 * @since 1.0.25
 */
public class CaptchaChain {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(CaptchaChain.class);

    /**
     * 求解器，按尝试顺序排列。
     */
    private final List<CaptchaSolver> solvers;

    /**
     *
     * @param solvers 求解器，按先后顺序尝试
     */
    public CaptchaChain(List<CaptchaSolver> solvers) {
        this.solvers = List.copyOf(solvers);
    }

    /**
     * 依次尝试，返回第一个成功的结果。
     *
     * @param kind    验证码类型
     * @param action  动作名，只用于日志与报错
     * @param timeout 总时间预算
     * @param attempt 用求解器求解一次，入参是求解器与剩余时间
     * @param <T>     结果类型
     * @return 第一个成功的结果
     * @throws WebotCaptchaUnsolvableException 所有求解器都失败或都不可用
     */
    public <T> T solve(CaptchaKind kind, String action, Duration timeout, BiFunction<CaptchaSolver, Duration, T> attempt) {
        long deadline = SystemClock.now() + timeout.toMillis();
        RuntimeException last = null;
        for (CaptchaSolver solver : solvers) {
            if (!solver.supports(kind) || !solver.isAvailable()) {
                continue;
            }
            try {
                return attempt.apply(solver, Duration.ofMillis(deadline - SystemClock.now()));
            } catch (RuntimeException e) {
                last = e;
                log.warn("Captcha solver [{}] failed to {}: {}", solver.name(), action, e.toString());
            }
        }
        throw new WebotCaptchaUnsolvableException("all captcha solvers failed to " + action, last);
    }

}
