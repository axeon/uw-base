package uw.webot;

import com.microsoft.playwright.Page;

/**
 * 在会话线程上执行、带返回值的代码块。
 * <p>
 * 代码块里就是普通的 Playwright 调用，抛出的异常原样交给调用方；带出去的返回值必须是普通 Java 数据，不能是 Page、Locator 等 Playwright 对象。
 * </p>
 *
 * @param <T> 返回类型
 * @author axeon
 * @since 1.0.0
 */
@FunctionalInterface
public interface WebotSessionCode<T> {

    /**
     * 执行代码块。
     *
     * @param page 代码块所属页签的页面；会话级操作的代码块收到 null
     * @return 结果
     */
    T run(Page page);

}
