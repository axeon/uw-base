package uw.webot.captcha.cloud;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uw.webot.captcha.CaptchaKind;
import uw.webot.captcha.WebotTokenSolution;
import uw.webot.captcha.WebotTokenTask;
import uw.webot.exception.WebotCaptchaUnsolvableException;
import uw.webot.proxy.WebotProxyEndpoint;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TwoCaptchaSolverTest {

    private static final byte[] IMAGE = "png-bytes".getBytes(StandardCharsets.UTF_8);

    private MockCaptchaServer server;

    private TwoCaptchaSolver solver;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockCaptchaServer();
        solver = new TwoCaptchaSolver("key-2", server.baseUrl(), Duration.ofMillis(20), Duration.ofMinutes(5));
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void testRecognizeImage_TextReturnedDirectly_ReturnsText() {
        server.respond(request -> "{\"status\":1,\"request\":\"x9yz\"}");
        assertEquals("x9yz", solver.recognizeImage(IMAGE, Duration.ofSeconds(5)));
        String body = server.requests.get(0)[1];
        assertTrue(server.requests.get(0)[0].equals("/in.php"));
        assertTrue(body.contains("key=key-2"));
        assertTrue(body.contains("method=base64"));
        assertTrue(body.contains("json=1"));
    }

    @Test
    void testRecognizeImage_ErrorKeyDoesNotExist_TripsBreaker() {
        server.respond(request -> "{\"status\":0,\"request\":\"ERROR_KEY_DOES_NOT_EXIST\"}");
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.recognizeImage(IMAGE, Duration.ofSeconds(5)));
        assertFalse(solver.isAvailable());
    }

    @Test
    void testSupports_SliderAndRotate_False() {
        assertFalse(solver.supports(CaptchaKind.SLIDER));
        assertFalse(solver.supports(CaptchaKind.ROTATE));
        assertTrue(solver.supports(CaptchaKind.RECAPTCHA_V2));
    }

    @Test
    void testSolveToken_RecaptchaV2_PollsResUntilReady() {
        AtomicInteger polls = new AtomicInteger();
        server.respond(request -> {
            if (request.target().startsWith("/in.php")) {
                return "{\"status\":1,\"request\":\"756\"}";
            }
            return polls.incrementAndGet() < 2 ? "{\"status\":0,\"request\":\"CAPCHA_NOT_READY\"}"
                    : "{\"status\":1,\"request\":\"tok-2\"}";
        });
        WebotTokenSolution solution = solver.solveToken(WebotTokenTask.recaptchaV2("https://example.com", "site"),
                Duration.ofSeconds(5));
        assertEquals("tok-2", solution.token());
        String submit = server.requests.get(0)[1];
        assertTrue(submit.contains("method=userrecaptcha"));
        assertTrue(submit.contains("googlekey=site"));
        assertTrue(submit.contains("pageurl=https%3A%2F%2Fexample.com") || submit.contains("pageurl=https://example.com"));
        String firstPoll = server.requests.get(1)[0];
        assertTrue(firstPoll.startsWith("/res.php"));
        assertTrue(firstPoll.contains("action=get"));
        assertTrue(firstPoll.contains("id=756"));
    }

    @Test
    void testSolveToken_RecaptchaV3WithProxy_SendsVersionActionAndProxyFields() {
        server.respond(request -> "{\"status\":0,\"request\":\"CAPCHA_NOT_READY\"}");
        server.respond(request -> "{\"status\":0,\"request\":\"ERROR_BAD_PROXY\"}");
        WebotProxyEndpoint proxy = new WebotProxyEndpoint("socks5", "1.2.3.4", 1080, null, null);
        WebotTokenTask task = WebotTokenTask.recaptchaV3("https://example.com", "site", "login", 0.3).withProxy(proxy);
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(task, Duration.ofSeconds(5)));
        String submit = server.requests.get(0)[1];
        assertTrue(submit.contains("version=v3"));
        assertTrue(submit.contains("action=login"));
        assertTrue(submit.contains("min_score=0.3"));
        assertTrue(submit.contains("proxytype=SOCKS5"));
        assertTrue(submit.contains("proxyaddress=1.2.3.4"));
        assertTrue(submit.contains("proxyport=1080"));
    }

    @Test
    void testSolveToken_TurnstileAndGeetest_SendMethods() {
        server.respond(request -> "{\"status\":0,\"request\":\"ERROR_CAPTCHA_UNSOLVABLE\"}");
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(
                WebotTokenTask.turnstile("https://example.com", "ts-site"), Duration.ofSeconds(5)));
        WebotTokenTask geetest = WebotTokenTask.geeTest("https://example.com", "gt-9", "ch-9");
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(geetest, Duration.ofSeconds(5)));
        assertTrue(server.requests.get(0)[1].contains("method=turnstile"));
        assertTrue(server.requests.get(0)[1].contains("sitekey=ts-site"));
        assertTrue(server.requests.get(1)[1].contains("method=geetest"));
        assertTrue(server.requests.get(1)[1].contains("gt=gt-9"));
        assertTrue(server.requests.get(1)[1].contains("challenge=ch-9"));
    }

    @Test
    void testSolveToken_GeetestV4_Unsolvable() {
        WebotTokenTask task = WebotTokenTask.geeTest4("https://example.com", "cap-4");
        assertThrows(WebotCaptchaUnsolvableException.class, () -> solver.solveToken(task, Duration.ofSeconds(5)));
        assertEquals(0, server.requests.size());
    }

}
