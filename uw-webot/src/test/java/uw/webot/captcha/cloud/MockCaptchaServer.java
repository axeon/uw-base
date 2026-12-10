package uw.webot.captcha.cloud;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 云端验证码服务的本地替身：记录收到的请求，按脚本返回响应。
 */
final class MockCaptchaServer implements AutoCloseable {

    private final HttpServer server;

    private final ObjectMapper mapper = JsonMapper.builder().build();

    /**
     * 收到的请求：第一项是路径加查询串，第二项是请求体。
     */
    final List<String[]> requests = new ArrayList<>();

    private volatile Function<Request, String> responder = request -> "{\"errorId\":0}";

    MockCaptchaServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void respond(Function<Request, String> function) {
        responder = function;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String target = exchange.getRequestURI().toString();
        requests.add(new String[]{target, body});
        String response;
        try {
            response = responder.apply(new Request(target, body, mapper));
        } catch (RuntimeException e) {
            response = "{\"status\":0,\"request\":\"" + e.getMessage() + "\"}";
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    int count(String path) {
        int count = 0;
        for (String[] request : requests) {
            if (request[0].startsWith(path)) {
                count++;
            }
        }
        return count;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /**
     * 一次收到的请求。
     */
    record Request(String target, String body, JsonNode json) {

        Request(String target, String body, ObjectMapper mapper) {
            this(target, body, parse(body, mapper));
        }

        private static JsonNode parse(String body, ObjectMapper mapper) {
            try {
                return mapper.readTree(body);
            } catch (RuntimeException e) {
                return mapper.nullNode();
            }
        }

        String query(String name) {
            for (String pair : target.substring(target.indexOf('?') + 1).split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && kv[0].equals(name)) {
                    return URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                }
            }
            return null;
        }

    }

}
