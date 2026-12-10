package uw.webot.human;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.options.WaitForSelectorState;
import uw.webot.WebotTab;

import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * 拟人操作：点击、输入、按键、拖动、下拉选择、上传。方法都是静态的，第一个参数是页签。
 * <p>
 * 每个动作拆成多次很短的页签代码块，坐标抖动、分段移动、按键间隔都放在代码块之间的睡眠里，
 * 睡眠发生在调用方线程，不占用会话线程。调用期间其他页签照常执行。
 * </p>
 * <p>
 * 目标可以直接给 CSS 选择器；需要按角色、文字或 iframe 定位时给一个"由页面得到 Locator"的函数
 * （{@code p -> p.getByRole(...)}，或 {@link #selector(String)}）。Locator 对象只能在代码块内部创建，不能从外面传进来。
 * </p>
 *
 * @author axeon
 * @since 1.0.0
 */
public final class WebotHuman {

    /**
     * 相邻两次按键的间隔（毫秒）。
     */
    private static final int[] KEY_DELAY = {40, 160};

    /**
     * 输入过程中偶尔出现的停顿（毫秒）。
     */
    private static final int[] LONG_PAUSE = {250, 600};

    /**
     * 各页签上鼠标最近一次所在位置，键为页签，值为 {x, y}；下一次移动从这里出发。页签没人引用后自动清掉。
     */
    private static final Map<WebotTab, double[]> MOUSE = new WeakHashMap<>();

    /**
     * 只有静态方法。
     */
    private WebotHuman() {
    }

    /**
     * 按选择器定位目标。
     *
     * @param selector CSS 选择器
     * @return 目标（匹配多个时取第一个）
     */
    public static Function<Page, Locator> selector(String selector) {
        return page -> page.locator(selector).first();
    }

    /**
     * 拟人点击：滚到可见处，从当前位置分多段移到目标内部的一个随机点，按下、短暂停顿、抬起。
     *
     * @param tab      页签
     * @param selector 目标的 CSS 选择器
     */
    public static void click(WebotTab tab, String selector) {
        click(tab, selector(selector));
    }

    /**
     * 拟人点击。
     *
     * @param tab    页签
     * @param target 目标
     */
    public static void click(WebotTab tab, Function<Page, Locator> target) {
        double[] point = tab.run(page -> {
            Locator locator = target.apply(page);
            locator.scrollIntoViewIfNeeded();
            locator.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE));
            double[] rect = box(locator);
            return new double[]{rect[0] + rect[2] * random(0.3, 0.7), rect[1] + rect[3] * random(0.3, 0.7)};
        });
        moveTo(tab, point[0], point[1]);
        // 抬起之前重新确认目标还在原处，页面滚动或重排时按新位置抬起
        tab.exec(page -> {
            double[] rect = box(target.apply(page));
            if (point[0] < rect[0] || point[0] > rect[0] + rect[2] || point[1] < rect[1] || point[1] > rect[1] + rect[3]) {
                throw new IllegalStateException("target moved away while clicking");
            }
            page.mouse().down();
        });
        WebotAwait.pause(random(60, 140));
        tab.exec(page -> page.mouse().up());
        WebotAwait.pause(random(80, 200));
    }

    /**
     * 拟人输入：先点进输入框，全选删除原有内容，再逐字符输入。
     *
     * @param tab      页签
     * @param selector 输入框的 CSS 选择器
     * @param text     文本
     */
    public static void fill(WebotTab tab, String selector, String text) {
        fill(tab, selector(selector), text);
    }

    /**
     * 拟人输入。
     *
     * @param tab    页签
     * @param target 输入框
     * @param text   文本
     */
    public static void fill(WebotTab tab, Function<Page, Locator> target, String text) {
        click(tab, target);
        tab.exec(page -> {
            page.keyboard().press("ControlOrMeta+A");
            page.keyboard().press("Backspace");
        });
        WebotAwait.pause(random(100, 300));
        type(tab, text);
    }

    /**
     * 逐字符输入，要求焦点已经在目标输入框上。
     *
     * @param tab  页签
     * @param text 文本
     */
    public static void type(WebotTab tab, String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            String key = new String(Character.toChars(cp));
            tab.exec(page -> page.keyboard().type(key));
            boolean pause = Math.random() < 0.05;
            WebotAwait.pause(pause ? random(LONG_PAUSE[0], LONG_PAUSE[1]) : random(KEY_DELAY[0], KEY_DELAY[1]));
        }
    }

    /**
     * 按一个键。
     *
     * @param tab 页签
     * @param key 键名，如 Enter、Tab，取值见 Playwright 键名表
     */
    public static void press(WebotTab tab, String key) {
        tab.exec(page -> page.keyboard().press(key));
        WebotAwait.pause(random(KEY_DELAY[0], KEY_DELAY[1]));
    }

    /**
     * 拟人拖动：按住源元素中心，带着一定的纵向弧度分多段移动给定的位移，到点后停顿再抬起。
     *
     * @param tab      页签
     * @param selector 被拖动元素的 CSS 选择器
     * @param dx       横向位移（CSS 像素，向右为正）
     * @param dy       纵向位移（CSS 像素，向下为正）
     */
    public static void drag(WebotTab tab, String selector, double dx, double dy) {
        drag(tab, selector(selector), dx, dy);
    }

    /**
     * 拟人拖动。
     *
     * @param tab    页签
     * @param source 被拖动的元素
     * @param dx     横向位移（CSS 像素，向右为正）
     * @param dy     纵向位移（CSS 像素，向下为正）
     */
    public static void drag(WebotTab tab, Function<Page, Locator> source, double dx, double dy) {
        double[] center = tab.run(page -> {
            Locator locator = source.apply(page);
            locator.scrollIntoViewIfNeeded();
            locator.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE));
            double[] rect = box(locator);
            return new double[]{rect[0] + rect[2] / 2, rect[1] + rect[3] / 2};
        });
        moveTo(tab, center[0], center[1]);
        tab.exec(page -> page.mouse().down());
        WebotAwait.pause(random(100, 250));
        double[] end = mouse(tab);
        moveTo(tab, end[0] + dx, end[1] + dy);
        WebotAwait.pause(random(80, 200));
        tab.exec(page -> page.mouse().up());
    }

    /**
     * 原生下拉框（{@code <select>}）选一项：按显示文字选。自定义下拉（div 模拟的）用 {@link #click} 点开再点选项。
     *
     * @param tab      页签
     * @param selector 下拉框的 CSS 选择器
     * @param option   选项的显示文字
     */
    public static void select(WebotTab tab, String selector, String option) {
        select(tab, selector(selector), option);
    }

    /**
     * 原生下拉框（{@code <select>}）选一项：按显示文字选。
     *
     * @param tab    页签
     * @param target 下拉框
     * @param option 选项的显示文字
     */
    public static void select(WebotTab tab, Function<Page, Locator> target, String option) {
        tab.exec(page -> target.apply(page).selectOption(option));
        WebotAwait.pause(random(80, 200));
    }

    /**
     * 上传文件：把文件路径设进文件输入框。
     *
     * @param tab      页签
     * @param selector 文件输入框（{@code input[type=file]}）的 CSS 选择器
     * @param files    要上传的文件
     */
    public static void upload(WebotTab tab, String selector, Path... files) {
        tab.exec(page -> page.locator(selector).setInputFiles(files));
    }

    /**
     * 分段移动鼠标：先快后慢，每段一次代码块，段间睡眠。第一次移动从视口内一个随机点出发。
     */
    private static void moveTo(WebotTab tab, double toX, double toY) {
        double[] at = mouse(tab);
        double fromX = at[0];
        double fromY = at[1];
        if (fromX < 0) {
            double[] start = tab.run(page -> new double[]{
                    random(50, page.viewportSize().width - 50), random(50, page.viewportSize().height - 50)});
            fromX = start[0];
            fromY = start[1];
        }
        double distance = Math.hypot(toX - fromX, toY - fromY);
        int steps = (int) Math.max(4, Math.min(24, distance / 25));
        double dx = toX - fromX;
        double dy = toY - fromY;
        // 垂直方向带一点弧度
        double bend = random(-0.15, 0.15) * distance;
        for (int i = 1; i <= steps; i++) {
            double t = easeOut(i / (double) steps);
            double x = fromX + dx * t;
            double y = fromY + dy * t + bend * Math.sin(Math.PI * t);
            tab.exec(page -> page.mouse().move(x, y));
            remember(tab, x, y);
            WebotAwait.pause(random(8, 28));
        }
        WebotAwait.pause(random(40, 120));
    }

    /**
     * 鼠标在这个页签上的最近位置；没移动过返回 {-1, -1}。
     */
    private static double[] mouse(WebotTab tab) {
        synchronized (MOUSE) {
            double[] at = MOUSE.get(tab);
            return at == null ? new double[]{-1, -1} : at;
        }
    }

    /**
     * 记下鼠标在这个页签上的位置。
     */
    private static void remember(WebotTab tab, double x, double y) {
        synchronized (MOUSE) {
            double[] at = MOUSE.computeIfAbsent(tab, key -> new double[2]);
            at[0] = x;
            at[1] = y;
        }
    }

    /**
     * 减速曲线：前段快后段慢。
     */
    private static double easeOut(double t) {
        return 1 - (1 - t) * (1 - t);
    }

    /**
     * 取元素在页面上的位置与尺寸。
     *
     * @param locator 元素
     * @return {x, y, 宽, 高}
     * @throws IllegalStateException 元素不可见或没有尺寸
     */
    private static double[] box(Locator locator) {
        BoundingBox box = locator.boundingBox();
        if (box == null) {
            throw new IllegalStateException("target has no visible box");
        }
        return new double[]{box.x, box.y, box.width, box.height};
    }

    /**
     * 区间内的随机整数，含两端。
     *
     * @param min 最小值
     * @param max 最大值
     * @return 随机整数
     */
    private static int random(int min, int max) {
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    /**
     * 区间内的随机小数。
     *
     * @param min 最小值
     * @param max 最大值（取不到）
     * @return 随机小数
     */
    private static double random(double min, double max) {
        return ThreadLocalRandom.current().nextDouble(min, max);
    }

}
