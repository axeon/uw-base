package uw.webot;

import com.microsoft.playwright.Page;

/**
 * 在会话线程上执行、无返回值的代码块。
 *
 * @author axeon
 * @since 1.0.0
 */
@FunctionalInterface
public interface WebotSessionConsumer {

    /**
     * 执行代码块。
     *
     * @param page 代码块所属页签的页面；会话级操作的代码块收到 null
     */
    void run(Page page);

}
