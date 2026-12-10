package uw.webot.captcha;

import org.junit.jupiter.api.Test;
import uw.webot.exception.WebotCaptchaUnsolvableException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaptchaChainTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);

    @Test
    void testSolve_FirstSucceeds_SecondNotTried() {
        List<String> tried = new ArrayList<>();
        String result = new CaptchaChain(List.of(solver("first", "abc"), solver("second", "xyz")))
                .solve(CaptchaKind.IMAGE, "recognize image", TIMEOUT, (solver, timeout) -> {
                    tried.add(solver.name());
                    return solver.recognizeImage(null, timeout);
                });
        assertEquals("abc", result);
        assertEquals(List.of("first"), tried);
    }

    @Test
    void testSolve_FirstFails_FallsToSecond() {
        CaptchaChain chain = new CaptchaChain(List.of(solver("first", null), solver("second", "xyz")));
        assertEquals("xyz", chain.solve(CaptchaKind.IMAGE, "recognize image", TIMEOUT,
                (solver, timeout) -> solver.recognizeImage(null, timeout)));
    }

    @Test
    void testSolve_UnsupportedKind_Skipped() {
        CaptchaSolver imageOnly = new CaptchaSolver() {
            @Override
            public String name() {
                return "image-only";
            }

            @Override
            public boolean supports(CaptchaKind kind) {
                return kind == CaptchaKind.IMAGE;
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String recognizeImage(byte[] imagePng, Duration timeout) {
                return "text";
            }

            @Override
            public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int rotateAngle(byte[] imagePng, Duration timeout) {
                throw new UnsupportedOperationException();
            }

            @Override
            public WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout) {
                throw new UnsupportedOperationException();
            }
        };
        CaptchaChain chain = new CaptchaChain(List.of(imageOnly, solver("token", "t")));
        assertEquals("t", chain.solve(CaptchaKind.TURNSTILE, "solve TURNSTILE", TIMEOUT,
                (solver, timeout) -> solver.solveToken(null, timeout)).token());
    }

    @Test
    void testSolve_AllFail_UnsolvableWithLastCause() {
        CaptchaChain chain = new CaptchaChain(List.of(solver("a", null), solver("b", null)));
        WebotCaptchaUnsolvableException e = assertThrows(WebotCaptchaUnsolvableException.class, () -> chain.solve(
                CaptchaKind.IMAGE, "recognize image", TIMEOUT, (solver, timeout) -> solver.recognizeImage(null, timeout)));
        assertTrue(e.getMessage().contains("all captcha solvers failed to recognize image"));
        assertEquals("no text", e.getCause().getMessage());
    }

    @Test
    void testSolve_NoSolverForKind_Unsolvable() {
        CaptchaChain chain = new CaptchaChain(List.of());
        WebotCaptchaUnsolvableException e = assertThrows(WebotCaptchaUnsolvableException.class, () -> chain.solve(
                CaptchaKind.IMAGE, "recognize image", TIMEOUT, (solver, timeout) -> "x"));
        assertTrue(e.getMessage().contains("all captcha solvers failed to recognize image"));
    }

    /**
     * 文字为 null 表示识别失败。
     */
    private static CaptchaSolver solver(String name, String text) {
        return new CaptchaSolver() {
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
                if (text == null) {
                    throw new WebotCaptchaUnsolvableException("no text");
                }
                return text;
            }

            @Override
            public WebotSliderSolution locateSliderGap(byte[] backgroundPng, byte[] targetPng, Duration timeout) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int rotateAngle(byte[] imagePng, Duration timeout) {
                throw new UnsupportedOperationException();
            }

            @Override
            public WebotTokenSolution solveToken(WebotTokenTask task, Duration timeout) {
                return new WebotTokenSolution(text, null);
            }
        };
    }

}
