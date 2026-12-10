package uw.webot.profile;

/**
 * 设备档案：浏览器对外的设备特征（系统、屏幕、语言、时区、硬件信息），同一标识每次生成相同的档案。
 * <p>
 * 只有语言、时区需要按代理所在地指定时用 {@link #of(String, String, String)}，其余由标识决定。
 * </p>
 *
 * @param os                 UA 里的系统段
 * @param platform           {@code navigator.platform}
 * @param screenWidth        屏幕宽（像素）
 * @param screenHeight       屏幕高（像素）
 * @param locale             语言
 * @param timezone           时区
 * @param hardwareConcurrency {@code navigator.hardwareConcurrency}
 * @param deviceMemory       {@code navigator.deviceMemory}（GB）
 * @param webglVendor        WebGL 厂商
 * @param webglRenderer      WebGL 渲染器
 * @param canvasSeed         canvas 噪声种子
 * @author axeon
 * @since 1.0.25
 */
public record WebotDeviceProfile(String os, String platform, int screenWidth, int screenHeight, String locale, String timezone,
                            int hardwareConcurrency, int deviceMemory, String webglVendor, String webglRenderer,
                            long canvasSeed) {

    /**
     * UA 模板：系统段与 Chrome 主版本号由档案填入。
     */
    public static final String UA_TEMPLATE = "Mozilla/5.0 (%s) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/%d.0.0.0 Safari/537.36";

    /**
     * Windows 的 UA 系统段。
     */
    public static final String OS_WINDOWS = "Windows NT 10.0; Win64; x64";

    /**
     * Windows 的 {@code navigator.platform}。
     */
    public static final String PLATFORM_WINDOWS = "Win32";

    /**
     * Mac 的 UA 系统段。
     */
    public static final String OS_MAC = "Macintosh; Intel Mac OS X 10_15_7";

    /**
     * Mac 的 {@code navigator.platform}。
     */
    public static final String PLATFORM_MAC = "MacIntel";

    /**
     * 可选的显卡渲染器与厂商。
     */
    private static final String[][] WEBGL = {
            {"Google Inc. (NVIDIA)", "ANGLE (NVIDIA, NVIDIA GeForce GTX 1660 Direct3D11 vs_5_0 ps_5_0, D3D11)"},
            {"Google Inc. (NVIDIA)", "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)"},
            {"Google Inc. (AMD)", "ANGLE (AMD, AMD Radeon RX 6600 Direct3D11 vs_5_0 ps_5_0, D3D11)"},
            {"Google Inc. (Intel)", "ANGLE (Intel, Intel(R) UHD Graphics 630 Direct3D11 vs_5_0 ps_5_0, D3D11)"},
            {"Google Inc. (Apple)", "ANGLE (Apple, ANGLE Metal Renderer: Apple M1, Unspecified Version)"},
    };

    /**
     * 可选的屏幕尺寸。
     */
    private static final int[][] SCREENS = {
            {1920, 1080}, {1680, 1050}, {1536, 864}, {1440, 900}, {2560, 1440},
    };

    /**
     * 按标识确定生成一份档案。
     *
     * @param instanceKey 实例标识
     * @param locale      语言，空则 zh-CN
     * @param timezone    时区，空则 Asia/Shanghai
     * @return 设备档案
     */
    public static WebotDeviceProfile of(String instanceKey, String locale, String timezone) {
        long seed = stableSeed(instanceKey);
        boolean mac = (seed & 1L) == 1L;
        int[] screen = SCREENS[(int) Math.floorMod(seed >>> 1, SCREENS.length)];
        String[] webgl = WEBGL[mac ? WEBGL.length - 1 : (int) Math.floorMod(seed >>> 5, WEBGL.length - 1)];
        return new WebotDeviceProfile(mac ? OS_MAC : OS_WINDOWS, mac ? PLATFORM_MAC : PLATFORM_WINDOWS,
                screen[0], screen[1],
                locale == null || locale.isBlank() ? "zh-CN" : locale,
                timezone == null || timezone.isBlank() ? "Asia/Shanghai" : timezone,
                (seed & 8L) == 0L ? 8 : 4, (seed & 16L) == 0L ? 8 : 4, webgl[0], webgl[1], seed);
    }

    /**
     * 浏览器 UA。
     *
     * @param chromeMajor Chrome 主版本号
     * @return UA
     */
    public String userAgent(int chromeMajor) {
        return String.format(UA_TEMPLATE, os, chromeMajor);
    }

    /**
     * 视口高：屏幕高扣掉浏览器窗口的边框，最小 600。
     *
     * @return 视口高（像素）
     */
    public int viewportHeight() {
        return Math.max(600, screenHeight - 130);
    }

    /**
     * UA-CH（{@code navigator.userAgentData}）里的平台名。
     *
     * @return 平台名
     */
    public String uaChPlatform() {
        return OS_MAC.equals(os) ? "macOS" : "Windows";
    }

    /**
     * 从浏览器版本号里取 Chrome 主版本号。
     *
     * @param browserVersion 浏览器版本号，如 159.0.7441.4
     * @return 主版本号
     * @throws NumberFormatException 版本号不是以数字开头
     */
    public static int majorOf(String browserVersion) {
        return Integer.parseInt(browserVersion.split("\\.")[0]);
    }

    /**
     * 把标识搅成分布均匀的种子。
     *
     * @param key 标识
     * @return 种子
     */
    private static long stableSeed(String key) {
        long seed = 1125899906842597L;
        for (int i = 0; key != null && i < key.length(); i++) {
            seed = 31L * seed + key.charAt(i);
        }
        seed ^= seed >>> 33;
        seed *= 0xff51afd7ed558ccdL;
        return seed ^ seed >>> 33;
    }

}
