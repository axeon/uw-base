package uw.webot;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import uw.webot.conf.UwWebotProperties;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Random;
import java.util.concurrent.Executors;

/**
 * 浏览器测试用的本地站点与工具。
 */
public final class TestPages implements AutoCloseable {

    /**
     * 滑块页的背景图尺寸与滑块尺寸。
     */
    static final int BG_WIDTH = 320;

    static final int BG_HEIGHT = 160;

    static final int PIECE = 50;

    /**
     * 滑块页当前的缺口横坐标，图片验证码页当前的验证码文字，由测试改写。
     */
    public volatile int gapX = 180;

    public volatile String captchaCode = "a7k2";

    private final HttpServer server;

    public TestPages() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
    }

    /**
     * 页面地址。
     *
     * @param path 路径
     * @return 完整地址
     */
    public String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        switch (path) {
            case "/" -> html(exchange, INDEX);
            case "/slider" -> html(exchange, SLIDER);
            case "/imagecaptcha" -> html(exchange, IMAGE_CAPTCHA);
            case "/token" -> html(exchange, TOKEN);
            case "/cookie" -> html(exchange, "Set-Cookie", "sid=abc123; Path=/", COOKIE);
            case "/bg.png" -> png(exchange, background(gapX));
            case "/piece.png" -> png(exchange, piece());
            case "/captcha.png" -> png(exchange, captcha(captchaCode));
            case "/form" -> html(exchange, FORM);
            case "/report.csv" -> {
                exchange.getResponseHeaders().add("Content-Type", "text/csv");
                exchange.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"report.csv\"");
                bytes(exchange, "text/csv", "id,amount\n1,9.5\n".getBytes(StandardCharsets.UTF_8));
            }
            case "/gap" -> json(exchange, "{\"gap\":" + gapX + "}");
            case "/code" -> json(exchange, "{\"code\":\"" + captchaCode + "\"}");
            default -> {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
            }
        }
    }

    private static void html(HttpExchange exchange, String body) throws IOException {
        html(exchange, null, null, body);
    }

    private static void html(HttpExchange exchange, String header, String headerValue, String body) throws IOException {
        if (header != null) {
            exchange.getResponseHeaders().add(header, headerValue);
        }
        bytes(exchange, "text/html; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void json(HttpExchange exchange, String body) throws IOException {
        bytes(exchange, "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void png(HttpExchange exchange, BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        bytes(exchange, "image/png", out.toByteArray());
    }

    private static void bytes(HttpExchange exchange, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.getResponseHeaders().add("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /**
     * 默认配置，超时都调短。
     */
    public static UwWebotProperties props(String evidenceDir) {
        UwWebotProperties props = new UwWebotProperties();
        props.getSession().setRunTimeout(Duration.ofSeconds(20));
        props.getSession().setActionTimeout(Duration.ofSeconds(5));
        props.getSession().setOpenTimeout(Duration.ofSeconds(30));
        props.setAcquireTimeout(Duration.ofMillis(300));
        props.setIdleTimeout(Duration.ZERO);
        props.getEvidence().setDir(evidenceDir);
        props.getIntervention().setTimeout(Duration.ofMillis(300));
        return props;
    }

    /**
     * 生成滑块背景图：随机纹理，在 gapX 处挖一块带亮边的深色缺口。
     */
    static BufferedImage background(int gapX) {
        Random random = new Random(42);
        BufferedImage image = new BufferedImage(BG_WIDTH, BG_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            for (int y = 0; y < BG_HEIGHT; y += 4) {
                graphics.setColor(new Color(90 + random.nextInt(120), 90 + random.nextInt(120), 90 + random.nextInt(120)));
                graphics.fillRect(0, y, BG_WIDTH, 4);
            }
            for (int i = 0; i < 40; i++) {
                graphics.setColor(new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
                graphics.fillOval(random.nextInt(BG_WIDTH), random.nextInt(BG_HEIGHT), 20 + random.nextInt(40), 10 + random.nextInt(30));
            }
            graphics.setColor(Color.BLACK);
            graphics.fillRect(gapX, 55, PIECE, PIECE);
            graphics.setColor(Color.WHITE);
            graphics.drawRect(gapX, 55, PIECE - 1, PIECE - 1);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    /**
     * 生成滑块小图。
     */
    static BufferedImage piece() {
        BufferedImage piece = new BufferedImage(PIECE, PIECE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = piece.createGraphics();
        try {
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, PIECE, PIECE);
            graphics.setColor(Color.WHITE);
            graphics.drawRect(0, 0, PIECE - 1, PIECE - 1);
        } finally {
            graphics.dispose();
        }
        return piece;
    }

    /**
     * 生成图片验证码。
     */
    static BufferedImage captcha(String code) {
        BufferedImage image = new BufferedImage(130, 53, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, 130, 53);
            graphics.setColor(Color.BLUE);
            graphics.setFont(new Font("Dialog", Font.BOLD, 34));
            graphics.drawString(code, 10, 40);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private static final String INDEX = """
            <!doctype html><html><body style="margin:0">
            <div style="height:120px"></div>
            <button id="btn" style="margin-left:40px;width:200px;height:60px;font-size:20px">Go</button>
            <input id="name" style="display:block;margin-left:40px;margin-top:20px;width:240px;height:40px;font-size:20px" value="old">
            <div id="mirror"></div>
            <div id="status"></div>
            <script>
              let clicks = 0;
              document.getElementById('btn').addEventListener('click', (e) => {
                clicks++;
                document.getElementById('status').textContent = 'clicked ' + clicks + ' at ' + Math.round(e.clientX) + ',' + Math.round(e.clientY);
              });
              const name = document.getElementById('name');
              name.addEventListener('input', () => { document.getElementById('mirror').textContent = name.value; });
              name.addEventListener('keydown', (e) => {
                if (e.key === 'Enter') { document.getElementById('status').textContent = 'enter:' + name.value; }
              });
            </script></body></html>
            """;

    private static final String SLIDER = """
            <!doctype html><html><body style="margin:0">
            <div id="track" style="position:relative;width:320px;height:160px">
              <img id="bg" src="/bg.png" width="320" height="160" style="position:absolute;left:0;top:0">
              <img id="piece" src="/piece.png" width="50" height="50" style="position:absolute;left:0;top:55px">
            </div>
            <div id="handle" style="position:relative;width:50px;height:50px;background:#c33;cursor:grab"></div>
            <div id="status"></div>
            <script>
              const handle = document.getElementById('handle');
              const piece = document.getElementById('piece');
              let startX = 0;
              let origin = 0;
              let down = false;
              handle.addEventListener('mousedown', (e) => { down = true; startX = e.clientX; origin = parseFloat(handle.style.left || 0); });
              document.addEventListener('mousemove', (e) => {
                if (!down) return;
                const dx = e.clientX - startX;
                handle.style.left = (origin + dx) + 'px';
                piece.style.left = dx + 'px';
              });
              document.addEventListener('mouseup', async (e) => {
                if (!down) return;
                down = false;
                const gap = (await (await fetch('/gap')).json()).gap;
                const left = parseFloat(piece.style.left || 0);
                document.getElementById('status').textContent = Math.abs(left - gap) <= 4 ? 'ok' : 'bad:' + Math.round(left);
              });
            </script></body></html>
            """;

    private static final String IMAGE_CAPTCHA = """
            <!doctype html><html><body style="margin:0">
            <img id="captcha" src="/captcha.png" width="130" height="53" style="display:block">
            <input id="code" style="display:block;margin-top:10px;width:160px;height:36px;font-size:20px">
            <button id="submit">Submit</button>
            <button id="refresh">Refresh</button>
            <div id="status"></div>
            <script>
              const code = document.getElementById('code');
              document.getElementById('submit').addEventListener('click', async () => {
                const expected = (await (await fetch('/code')).json()).code;
                document.getElementById('status').textContent = code.value.toLowerCase() === expected.toLowerCase() ? 'ok' : 'bad';
              });
              document.getElementById('refresh').addEventListener('click', () => {
                document.getElementById('captcha').src = '/captcha.png?r=' + Date.now();
                code.value = '';
                document.getElementById('status').textContent = 'refreshed';
              });
            </script></body></html>
            """;

    private static final String TOKEN = """
            <!doctype html><html><body>
            <textarea id="g" name="g-recaptcha-response" style="display:none"></textarea>
            <textarea id="c" name="cf-turnstile-response" style="display:none"></textarea>
            <div id="status"></div>
            <script>
              for (const id of ['g', 'c']) {
                document.getElementById(id).addEventListener('change', (e) => {
                  document.getElementById('status').textContent += id + '=' + e.target.value + ';';
                });
              }
            </script></body></html>
            """;

    /**
     * 表单页：原生下拉、文件输入框，选完把结果显示出来。
     */
    private static final String FORM = """
            <!doctype html><html><body>
            <select id="city"><option value="">请选择</option><option value="sh">上海</option><option value="hz">杭州</option></select>
            <input type="file" id="attach">
            <a id="export" href="/report.csv">导出</a>
            <div id="status"></div>
            <script>
            const show = () => document.getElementById('status').textContent =
                document.getElementById('city').value + '|' + [...document.getElementById('attach').files].map(f => f.name).join(',');
            document.getElementById('city').onchange = show;
            document.getElementById('attach').onchange = show;
            </script>
            </body></html>
            """;

    private static final String COOKIE = """
            <!doctype html><html><body>
            <div id="status"></div>
            <script>document.getElementById('status').textContent = document.cookie;</script>
            </body></html>
            """;

}
