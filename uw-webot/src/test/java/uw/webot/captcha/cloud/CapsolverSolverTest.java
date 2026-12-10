package uw.webot.captcha.cloud;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.WebotSliderSolution;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.exception.WebotCaptchaUnsolvableException;
import uw.webot.proxy.WebotProxyEndpoint;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapsolverSolverTest {

    private static final byte[] IMAGE = "png-bytes".getBytes(StandardCharsets.UTF_8);

    private MockCaptchaServer server;

    private CapsolverSolver solver;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockCaptchaServer();
        solver = new CapsolverSolver("key-1", server.baseUrl(), Duration.ofMillis(20), Duration.ofMinutes(5));
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void testRecognizeImage_SyncTask_ReturnsTextAndSendsBase64() {
        server.respond(request -> "{\"errorId\":0,\"status\":\"ready\",\"solution\":{\"text\":\"a7k2\"}}");
        assertEquals("a7k2", solver.recognizeImage(IMAGE, Duration.ofSeconds(5)));
        String body = server.requests.get(0)[1];
        assertTrue(body.contains("\"clientKey\":\"key-1\""));
        assertTrue(body.contains("\"type\":\"ImageToTextTask\""));
        assertTrue(body.contains(Base64.getEncoder().encodeToString(IMAGE)));
        assertTrue(server.requests.get(0)[0].equals("/createTask"));
    }

    @Test
    void testRecognizeImage_ErrorResponse_UnsolvableWithoutBreaker() {
        server.respond(request -> "{\"errorId\":1,\"errorCode\":\"ERROR_CAPTCHA_UNSOLVABLE\",\"errorDescription\":\"nope\"}");
        WebotCaptchaUnsolvableException e = assertThrows(WebotCaptchaUnsolvableException.class,
                () -> solver.recognizeImage(IMAGE, Duration.ofSeconds(5)));
        assertTrue(e.getMessage().contains("ERROR_CAPTCHA_UNSOLVABLE"));
        assertTrue(solver.isAvailable());
    }

    @Test
    void testSolveToken_ZeroBalance_TripsBreaker() {
        server.respond(request -> "{\"errorId\":1,\"errorCode\":\"ERROR_ZERO_BALANCE\",\"errorDescription\":\"no money\"}");
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(task(null), Duration.ofSeconds(5)));
        assertFalse(solver.isAvailable());
        // 熔断期间不再发请求
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.recognizeImage(IMAGE, Duration.ofSeconds(5)));
        assertEquals(1, server.requests.size());
    }

    @Test
    void testSolveToken_AsyncTask_PollsUntilReady() {
        AtomicInteger polls = new AtomicInteger();
        server.respond(request -> {
            if (request.target().startsWith("/createTask")) {
                return "{\"errorId\":0,\"taskId\":\"t-1\"}";
            }
            return polls.incrementAndGet() < 3 ? "{\"errorId\":0,\"status\":\"processing\"}"
                    : "{\"errorId\":0,\"status\":\"ready\",\"solution\":{\"gRecaptchaResponse\":\"tok-1\",\"userAgent\":\"UA/1\"}}";
        });
        WebotTokenSolution solution = solver.solveToken(task(null), Duration.ofSeconds(5));
        assertEquals("tok-1", solution.token());
        assertEquals(4, server.requests.size());
        String create = server.requests.get(0)[1];
        assertTrue(create.contains("\"type\":\"ReCaptchaV2TaskProxyLess\""));
        assertTrue(create.contains("\"websiteKey\":\"site\""));
        String poll = server.requests.get(1)[1];
        assertTrue(poll.contains("\"taskId\":\"t-1\""));
        assertTrue(server.requests.get(1)[0].equals("/getTaskResult"));
    }

    @Test
    void testSolveToken_WithProxy_UsesProxyTaskTypeAndProviderFormat() {
        server.respond(request -> "{\"errorId\":0,\"taskId\":\"t-2\"}");
        WebotProxyEndpoint proxy = new WebotProxyEndpoint("http", "1.2.3.4", 8080, "u", "p");
        assertThrows(WebotCaptchaUnsolvableException.class,
                () -> solver.solveToken(WebotTokenTask.recaptchaV3("https://example.com", "site", "login", 0.7).withProxy(proxy),
                        Duration.ofMillis(60)));
        String create = server.requests.get(0)[1];
        assertTrue(create.contains("\"type\":\"ReCaptchaV3Task\""));
        assertTrue(create.contains("\"proxy\":\"http:1.2.3.4:8080:u:p\""));
        assertTrue(create.contains("\"pageAction\":\"login\""));
        assertTrue(create.contains("\"minScore\":0.7"));
    }

    @Test
    void testSolveToken_NeverReady_TimesOut() {
        server.respond(request -> request.target().startsWith("/createTask") ? "{\"errorId\":0,\"taskId\":\"t-3\"}"
                : "{\"errorId\":0,\"status\":\"processing\"}");
        WebotCaptchaUnsolvableException e = assertThrows(WebotCaptchaUnsolvableException.class,
                () -> solver.solveToken(task(null), Duration.ofMillis(150)));
        assertTrue(e.getMessage().contains("timeout"));
        assertTrue(server.count("/getTaskResult") >= 2);
    }

    @Test
    void testSolveToken_TaskKinds_MapToCapsolverTypes() {
        server.respond(request -> "{\"errorId\":0,\"taskId\":\"t\"}");
        for (CaptchaKind kind : new CaptchaKind[]{CaptchaKind.TURNSTILE, CaptchaKind.GEETEST}) {
            WebotTokenTask task = kind == CaptchaKind.GEETEST
                    ? WebotTokenTask.geeTest("https://example.com", "gt-1", "ch-1")
                    : WebotTokenTask.turnstile("https://example.com", "site");
            assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(task, Duration.ofMillis(30)));
        }
        String turnstile = server.requests.get(0)[1];
        assertTrue(turnstile.contains("\"type\":\"AntiTurnstileTaskProxyLess\""));
        String geetest = server.requests.get(2)[1];
        assertTrue(geetest.contains("\"type\":\"GeeTestTaskProxyLess\""));
        assertTrue(geetest.contains("\"gt\":\"gt-1\""));
        assertTrue(geetest.contains("\"challenge\":\"ch-1\""));
    }

    @Test
    void testSolveToken_GeetestV4_SendsCaptchaId() {
        server.respond(request -> "{\"errorId\":0,\"taskId\":\"t\"}");
        WebotTokenTask task = WebotTokenTask.geeTest4("https://example.com", "cap-4");
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(task, Duration.ofMillis(30)));
        assertTrue(server.requests.get(0)[1].contains("\"captchaId\":\"cap-4\""));
    }

    @Test
    void testLocateSliderGap_VisionEngine_ReturnsDistance() {
        server.respond(request -> "{\"errorId\":0,\"status\":\"ready\",\"solution\":{\"distance\":213}}");
        WebotSliderSolution solution = solver.locateSliderGap(IMAGE, "target".getBytes(StandardCharsets.UTF_8), Duration.ofSeconds(5));
        assertEquals(213, solution.left());
        String body = server.requests.get(0)[1];
        assertTrue(body.contains("\"type\":\"VisionEngine\""));
        assertTrue(body.contains("\"module\":\"slider_1\""));
    }

    @Test
    void testRotateAngle_VisionEngine_ReturnsAngle() {
        server.respond(request -> "{\"errorId\":0,\"status\":\"ready\",\"solution\":{\"angle\":154}}");
        assertEquals(154, solver.rotateAngle(IMAGE, Duration.ofSeconds(5)));
        assertTrue(server.requests.get(0)[1].contains("\"module\":\"rotate_1\""));
    }

    @Test
    void testRecognizeImage_NetworkError_TripsBreaker() {
        server.close();
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.recognizeImage(IMAGE, Duration.ofSeconds(5)));
        assertFalse(solver.isAvailable());
    }

    private static WebotTokenTask task(WebotProxyEndpoint proxy) {
        return WebotTokenTask.recaptchaV2("https://example.com/login", "site").withProxy(proxy);
    }

}
