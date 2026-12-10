package uw.webot.profile;

/**
 * 设备档案的初始化脚本：在每个页面的站点脚本之前运行，补齐无头模式暴露的特征。
 * <p>
 * 以字符串形式交给 Playwright 时脚本只被求值、不会被调用，所以整段写成自执行函数。
 * </p>
 * <p>
 * 只做 JS 可见层的修正，且每个会话固定不变：webdriver、{@code window.chrome} 与插件列表（无头壳缺这两项）、
 * 语言、平台、CPU 核数与内存、WebGL 厂商、按种子的确定性 canvas 噪声。UA、视口、时区走 Context 选项；
 * UA-CH 走 CDP，HTTP 头与 JS 一致。
 * 每段都用 try 包住，单项失败不影响其他项。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class WebotFingerprintScript {






    /**
     * 注入页面的指纹脚本：隐藏自动化标记，并按设备档案改写屏幕、显卡等指纹。
     */
    private static final String SCRIPT = """
            (() => {
              try {
                Object.defineProperty(Object.getPrototypeOf(navigator), 'webdriver', { get: () => undefined });
              } catch (e) {}
              try {
                if (!window.chrome) {
                  window.chrome = { runtime: {}, loadTimes: function() {}, csi: function() {}, app: {} };
                }
              } catch (e) {}
              try {
                const pdf = { name: 'Chrome PDF Plugin', filename: 'internal-pdf-viewer', description: 'Portable Document Format' };
                const viewer = { name: 'Chrome PDF Viewer', filename: 'mhjfbmdgcfjbbpaeojofohoefgiehjai', description: '' };
                const client = { name: 'Native Client', filename: 'internal-nacl-plugin', description: '' };
                const plugins = [pdf, viewer, client];
                plugins.forEach((p, i) => {
                  p.length = i === 2 ? 2 : 1;
                  p.item = function() { return this[0] || null; };
                  p.namedItem = function(n) { return plugins.some(x => x.name === n) ? this[0] : null; };
                });
                Object.defineProperty(navigator, 'plugins', { get: () => plugins });
                Object.defineProperty(navigator, 'mimeTypes', {
                  get: () => [
                    { type: 'application/pdf', suffixes: 'pdf', description: 'Portable Document Format', enabledPlugin: pdf },
                    { type: 'application/x-google-chrome-pdf', suffixes: 'pdf', description: 'Portable Document Format', enabledPlugin: pdf },
                    { type: 'application/x-nacl', suffixes: '', description: 'Native Client Executable', enabledPlugin: client },
                    { type: 'application/x-pnacl', suffixes: '', description: 'Portable Native Client Executable', enabledPlugin: client }
                  ]
                });
              } catch (e) {}
              try {
                Object.defineProperty(navigator, 'languages', { get: () => %s });
              } catch (e) {}
              try {
                Object.defineProperty(navigator, 'hardwareConcurrency', { get: () => %s });
              } catch (e) {}
              try {
                Object.defineProperty(navigator, 'deviceMemory', { get: () => %s });
              } catch (e) {}
              // platform 在部分内核上是实例上不可重定义的属性，实例不行就改原型
              try {
                Object.defineProperty(navigator, 'platform', { get: () => %s });
                if (navigator.platform !== %s) {
                  Object.defineProperty(Object.getPrototypeOf(navigator), 'platform', { get: () => %s });
                }
              } catch (e) {}
              try {
                const vendor = %s;
                const renderer = %s;
                const getParameter = WebGLRenderingContext.prototype.getParameter;
                const patched = function(parameter) {
                  if (parameter === 37445 || parameter === 7937) {
                    return vendor;
                  }
                  if (parameter === 37446 || parameter === 7936) {
                    return renderer;
                  }
                  return getParameter.call(this, parameter);
                };
                WebGLRenderingContext.prototype.getParameter = patched;
                WebGL2RenderingContext.prototype.getParameter = patched;
              } catch (e) {}
              try {
                // 确定性噪声：同一账号每次相同，不同账号不同
                const seed = %s | 0;
                const noise = (x, y) => ((((x * 73856093) ^ (y * 19349663) ^ seed) >>> 0) %% 3) - 1;
                const disturb = (imageData) => {
                  if (!imageData || !imageData.data) {
                    return imageData;
                  }
                  const d = imageData.data;
                  const w = imageData.width;
                  for (let i = 0; i < d.length; i += 4) {
                    const pixel = i >> 2;
                    const n = noise(pixel %% w, (pixel / w) | 0);
                    d[i] = Math.min(255, Math.max(0, d[i] + n));
                  }
                  return imageData;
                };
                const getImageData = CanvasRenderingContext2D.prototype.getImageData;
                CanvasRenderingContext2D.prototype.getImageData = function(x, y, w, h) {
                  return disturb(getImageData.call(this, x, y, w, h));
                };
                const toDataURL = HTMLCanvasElement.prototype.toDataURL;
                HTMLCanvasElement.prototype.toDataURL = function() {
                  try {
                    const ctx = this.getContext('2d');
                    if (ctx && this.width > 0 && this.height > 0) {
                      ctx.putImageData(disturb(ctx.getImageData(0, 0, this.width, this.height)), 0, 0);
                    }
                  } catch (e) {}
                  return toDataURL.apply(this, arguments);
                };
              } catch (e) {}
            })();
            """;

    /**
     * 只有静态方法。
     */
    private WebotFingerprintScript() {
    }

    /**
     * 生成初始化脚本。
     *
     * @param profile 设备档案
     * @return JS 脚本
     */
    public static String build(WebotDeviceProfile profile) {
        return SCRIPT.formatted(languagesOf(profile), String.valueOf(profile.hardwareConcurrency()),
                String.valueOf(profile.deviceMemory()), quote(profile.platform()), quote(profile.platform()),
                quote(profile.platform()), quote(profile.webglVendor()),
                quote(profile.webglRenderer()),
                String.valueOf(profile.canvasSeed()));
    }

    /**
     * 由语言推出 navigator.languages：本语言、同语系主语言、英文。
     *
     * @param profile 设备档案
     * @return JS 数组字面量
     */
    static String languagesOf(WebotDeviceProfile profile) {
        String locale = profile.locale();
        String primary = locale.replace('_', '-');
        String base = primary.contains("-") ? primary.substring(0, primary.indexOf('-')) : primary;
        if ("en".equals(base)) {
            return "['" + primary + "']";
        }
        return "['" + primary + "', '" + base + "', 'en']";
    }

    /**
     * 转成单引号的 JS 字符串字面量。
     *
     * @param text 文本
     * @return 字面量
     */
    private static String quote(String text) {
        return "'" + String.valueOf(text).replace("\\", "\\\\").replace("'", "\\'") + "'";
    }


}
