package uw.dao;

import org.junit.jupiter.api.Assumptions;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.lang.ref.Reference;
import java.lang.management.ManagementFactory;
import java.lang.ref.SoftReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link DaoManager#getLatestErrors()} 的内存与耗时评估。直接读线程的 ThreadLocal 表数格子、量堆占用，
 * 所以只在 {@code -Deval=true} 且 JVM 开了 {@code --add-opens java.base/java.lang=ALL-UNNAMED} 时跑，平时全量测试里跳过：
 * <pre>
 * mvn -pl uw-dao test -Dtest=DaoManagerLatestErrorsEvalTest -Deval=true \
 *     "-DargLine=-Xmx3g -XX:+ExplicitGCInvokesConcurrent --add-opens java.base/java.lang=ALL-UNNAMED"
 * </pre>
 * 评估结论（数据随运行打印）：错误记在线程上而不是 DaoManager 实例上，每个线程的 ThreadLocal 表里最多一格、取走即删；
 * 没人取时每个线程的驻留量 = 存活条数 × 单条大小；线程结束后它的 ThreadLocal 表被清空；软引用在内存紧张时被回收；失败路径每次多几百纳秒。
 * <p>
 * 堆的前后差在并发 GC 下读数不可靠，评估里不用它下结论。
 */
class DaoManagerLatestErrorsEvalTest {

    private static final boolean EVAL = Boolean.getBoolean("eval");

    private static final int VIRTUAL_THREADS = 20000;

    /**
     * 同一个线程上 2000 个 DaoManager 实例各失败一次：线程的 ThreadLocal 表只多一格，取走后回到原样。
     */
    @Test
    void manyInstancesOneEntryPerThread() throws Exception {
        Assumptions.assumeTrue(EVAL);
        Thread thread = Thread.currentThread();
        //预热：日志框架在该线程首次打日志时会建自己的 ThreadLocal，先让它建完再量基线
        fail();
        DaoManager.getLatestErrors();
        int before = entries(thread);
        int lengthBefore = tableLength(thread);

        List<DaoManager> instances = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            DaoManager instance = instance();
            instances.add(instance);
            responseError(instance, new TransactionException("e" + i, new SQLException("boom")));
        }
        int afterFail = entries(thread);
        int lengthAfter = tableLength(thread);

        List<Throwable> errors = DaoManager.getLatestErrors();
        int afterGet = entries(thread);

        System.out.println("EVAL instances: entries before=" + before + " after 2000 instances failed=" + afterFail
                + " after get=" + afterGet + " | table length " + lengthBefore + " -> " + lengthAfter);
        assertThat(afterFail - before).isEqualTo(1);
        assertThat(afterGet).isEqualTo(before);
        //2000 次失败没人取：留最近 8 条（上限），表里始终只有一格
        assertThat(errors).hasSize(8);
        assertThat(errors.get(7).getMessage()).isEqualTo("boom");
        assertThat(instances).hasSize(2000);
    }

    /**
     * 2 万个虚拟线程各建一个 DaoManager 停在闩上，分三组（不打日志 / 只打错误日志 / 经 responseError 失败且不取）：
     * 失败组里每个线程的 ThreadLocal 表只多 LATEST_ERRORS 一格，表长不变；全部线程结束后各线程的 ThreadLocal 表被清空。
     */
    @Test
    void virtualThreadCostAndRelease() throws Exception {
        Assumptions.assumeTrue(EVAL);
        VirtualThreadSample quiet = new VirtualThreadSample();
        runVirtualBatch(0, 1, VIRTUAL_THREADS, quiet);
        VirtualThreadSample logged = new VirtualThreadSample();
        runVirtualBatch(1, 1, VIRTUAL_THREADS, logged);
        VirtualThreadSample failed = new VirtualThreadSample();
        runVirtualBatch(2, 1, VIRTUAL_THREADS, failed);

        System.out.println("EVAL virtual threads x" + VIRTUAL_THREADS + " parked, each with own DaoManager:");
        System.out.println("EVAL   no log at all            : thread-local entries " + quiet.entriesMin + "~" + quiet.entriesMax + "/table " + quiet.length
                + ", LATEST_ERRORS entries " + quiet.ours + ", tables left after finish " + quiet.tablesAfterFinish);
        System.out.println("EVAL   log only (no getLatest)  : thread-local entries " + logged.entriesMin + "~" + logged.entriesMax + "/table " + logged.length
                + ", LATEST_ERRORS entries " + logged.ours + ", tables left after finish " + logged.tablesAfterFinish);
        System.out.println("EVAL   dao failure, nobody gets : thread-local entries " + failed.entriesMin + "~" + failed.entriesMax + "/table " + failed.length
                + ", LATEST_ERRORS entries " + failed.ours + ", tables left after finish " + failed.tablesAfterFinish);
        //表里其余格是日志框架自己的 ThreadLocal（该线程首次打日志时才建），只数 key 是 LATEST_ERRORS 的那一格
        assertThat(quiet.ours).isZero();
        assertThat(logged.ours).isZero();
        assertThat(failed.ours).isEqualTo(1);
        assertThat(failed.length).isEqualTo(logged.length);
        //线程结束后它的 ThreadLocal 表被清空：直接看表，比堆读数可靠
        assertThat(failed.tablesAfterFinish).isZero();
    }

    /**
     * 软引用：内存不紧张时失败后一直取得到；把堆撑满一次后，没人取的那条被回收，取到空列表。
     */
    @Test
    void softReferenceSurvivesCalmAndIsReclaimedUnderPressure() throws Exception {
        Assumptions.assumeTrue(EVAL);
        fail();
        List<byte[]> churn = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            churn.add(new byte[16 * 1024 * 1024]);
            System.gc();
        }
        churn.clear();
        int calm = DaoManager.getLatestErrors().size();

        fail();
        int reclaimed;
        List<byte[]> chunks = new ArrayList<>();
        try {
            while (true) {
                chunks.add(new byte[32 * 1024 * 1024]);
            }
        } catch (OutOfMemoryError e) {
            chunks.clear();
        }
        reclaimed = DaoManager.getLatestErrors().size();
        System.out.println("EVAL soft reference: after modest allocation + System.gc -> " + calm
                + " entry; after filling the heap to OOM -> " + reclaimed + " entry");
        assertThat(calm).isEqualTo(1);
        assertThat(reclaimed).isZero();
    }

    /**
     * 上限（{@code LATEST_ERRORS_MAX}）的影响：每个线程连续失败“上限条数”且没人取、GC 之后的驻留内存，
     * 以及失败路径上每次的耗时（关掉日志输出，扣掉构造异常本身）。
     */
    @Test
    void memoryAndCostAtCap() throws Exception {
        Assumptions.assumeTrue(EVAL);
        Field capField = DaoManager.class.getDeclaredField("LATEST_ERRORS_MAX");
        capField.setAccessible(true);
        int cap = capField.getInt(null);
        int threads = 5000;

        long bytesPerEntry = retainedPerException();
        VirtualThreadSample failed = new VirtualThreadSample();
        runVirtualBatch(2, cap, threads, failed);
        //驻留量 = GC 之后还活着的条数 × 单条大小
        long retained = (long) failed.liveEntries * bytesPerEntry / threads;
        System.out.println("EVAL cap=" + cap + ", " + threads + " virtual threads each with " + cap
                + " dao failures and nobody calling getLatestErrors (one SQLException with stack trace retains " + bytesPerEntry + " bytes):");
        System.out.println("EVAL   after concurrent GC cycles: soft references alive " + failed.liveLists + "/" + threads + ", entries " + failed.liveEntries
                + " -> retained by LATEST_ERRORS ~" + retained + " bytes/thread ("
                + (failed.liveEntries == threads * cap ? "everything kept" : "partly reclaimed") + ") | ThreadLocal table length "
                + failed.length + " | LATEST_ERRORS entries = " + failed.ours);
        assertThat(failed.ours).isEqualTo(1);

        Logger logger = (Logger) LoggerFactory.getLogger(DaoManager.class);
        Level level = logger.getLevel();
        logger.setLevel(Level.OFF);
        DaoManager instance = instance();
        DaoManager.getLatestErrors();
        try {
            for (int i = 0; i < 20000; i++) {
                responseError(instance, exception());
            }
            DaoManager.getLatestErrors();
            int rounds = 300000;
            com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long tid = Thread.currentThread().threadId();
            long a0 = mx.getThreadAllocatedBytes(tid);
            long createOnly = timeCreate(rounds);
            long allocatedCreate = mx.getThreadAllocatedBytes(tid) - a0;
            DaoManager.getLatestErrors();
            long a1 = mx.getThreadAllocatedBytes(tid);
            long withResponse = timeResponse(instance, rounds);
            long allocatedResponse = mx.getThreadAllocatedBytes(tid) - a1;
            System.out.println("EVAL cap=" + cap + " cost per failure (logging off, stack traces filled): create exceptions only "
                    + (createOnly / rounds) + " ns | + responseError " + (withResponse / rounds) + " ns | overhead ~"
                    + ((withResponse - createOnly) / rounds) + " ns/failure | allocated per failure: exceptions " + (allocatedCreate / rounds)
                    + " bytes, + responseError " + (allocatedResponse / rounds) + " bytes (retained entry is the SQLException with its stack trace)");
        } finally {
            logger.setLevel(level);
            DaoManager.getLatestErrors();
        }
        assertThat(failed.ours).isEqualTo(1);
    }

    private static TransactionException exception() {
        return new TransactionException("e", new SQLException("boom", "42000", 1064));
    }

    private static long timeCreate(int rounds) {
        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            TransactionException exception = exception();
            if (exception == null) {
                throw new IllegalStateException();
            }
        }
        return System.nanoTime() - start;
    }

    private static long timeResponse(DaoManager instance, int rounds) throws Exception {
        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            responseError(instance, exception());
        }
        return System.nanoTime() - start;
    }

    /** 一批虚拟线程：各建一个实例，mode=0 什么都不做、1 只打 times 行错误日志、2 经 responseError 失败 times 次；都停在闩上，结束时释放。 */
    private void runVirtualBatch(int mode, int times, int count, VirtualThreadSample sample) throws Exception {
        CountDownLatch parked = new CountDownLatch(count);
        CountDownLatch release = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Thread virtual = Thread.ofVirtual().start(() -> {
                try {
                    DaoManager instance = instance();
                    TransactionException exception = new TransactionException("e",
                            new SQLException("Access denied for user 'root'@'10.0.0.10' (using password: YES)", "28000", 1045));
                    for (int n = 0; n < times; n++) {
                        if (mode == 1) {
                            LoggerFactory.getLogger(DaoManager.class).error(exception.getMessage(), exception);
                        } else if (mode == 2) {
                            responseError(instance, exception);
                        }
                    }
                    parked.countDown();
                    release.await();
                } catch (Throwable t) {
                    if (sample.failure == null) {
                        sample.failure = t;
                    }
                }
            });
            threads.add(virtual);
        }
        if (!parked.await(120, java.util.concurrent.TimeUnit.SECONDS)) {
            throw new IllegalStateException("virtual threads did not reach the latch: " + sample.failure, sample.failure);
        }
        //线程还停在闩上时看它自己的 ThreadLocal 表（线程结束后表会被清空）；数 LATEST_ERRORS 那格里软引用还活着（没被回收）的列表与条数
        sample.entries = entries(threads.get(threads.size() / 2));
        sample.length = tableLength(threads.get(threads.size() / 2));
        for (Thread virtual : threads) {
            sample.entriesMin = Math.min(sample.entriesMin, entries(virtual));
            sample.entriesMax = Math.max(sample.entriesMax, entries(virtual));
            sample.ours = Math.max(sample.ours, ours(virtual));
        }
        usedHeap();
        scan(sample, threads);
        release.countDown();
        for (Thread virtual : threads) {
            virtual.join();
            if (table(virtual) != null) {
                sample.tablesAfterFinish++;
            }
        }
    }

    /** 连续几次 GC 后的已用堆（字节）。并发 GC 下读数只作粗判。 */
    private static long usedHeap() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(300);
        }
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

    /** 线程的 ThreadLocal 表里已占的格数。 */
    private static int entries(Thread thread) throws Exception {
        Object table = table(thread);
        if (table == null) {
            return 0;
        }
        int count = 0;
        for (Object entry : (Object[]) table) {
            if (entry != null) {
                count++;
            }
        }
        return count;
    }

    /** 线程的 ThreadLocal 表里 key 是 {@code DaoManager.LATEST_ERRORS} 的格数。 */
    private static int ours(Thread thread) throws Exception {
        Object table = table(thread);
        if (table == null) {
            return 0;
        }
        Field keyField = DaoManager.class.getDeclaredField("LATEST_ERRORS");
        keyField.setAccessible(true);
        Object key = keyField.get(null);
        int count = 0;
        for (Object entry : (Object[]) table) {
            //格是弱引用，key 就是它的引用对象
            if (entry instanceof Reference<?> reference && reference.get() == key) {
                count++;
            }
        }
        return count;
    }

    /** 各线程停在闩上、量完堆之后，数 LATEST_ERRORS 里软引用还活着的列表与条数。 */
    private static void scan(VirtualThreadSample sample, List<Thread> threads) throws Exception {
        for (Thread virtual : threads) {
            int[] live = liveLists(virtual);
            sample.liveLists += live[0];
            sample.liveEntries += live[1];
        }
    }

    /** 线程的 LATEST_ERRORS 那格：软引用还活着（没被回收）返回 {1, 列表条数}，否则 {0, 0}。 */
    @SuppressWarnings("unchecked")
    private static int[] liveLists(Thread thread) throws Exception {
        Object table = table(thread);
        if (table == null) {
            return new int[]{0, 0};
        }
        Field keyField = DaoManager.class.getDeclaredField("LATEST_ERRORS");
        keyField.setAccessible(true);
        Object key = keyField.get(null);
        Field valueField = table.getClass().getComponentType().getDeclaredField("value");
        valueField.setAccessible(true);
        for (Object entry : (Object[]) table) {
            if (entry instanceof Reference<?> reference && reference.get() == key) {
                SoftReference<List<Throwable>> soft = (SoftReference<List<Throwable>>) valueField.get(entry);
                List<Throwable> list = soft == null ? null : soft.get();
                return list == null ? new int[]{0, 0} : new int[]{1, list.size()};
            }
        }
        return new int[]{0, 0};
    }

    /** 一个带堆栈的 SQLException 的真实驻留大小（字节）：强引用持有 20 万个，GC 稳定后量堆差。 */
    private static long retainedPerException() throws InterruptedException {
        List<Throwable> hold = new ArrayList<>();
        long before = settledHeap();
        //在虚拟线程里构造：栈的深浅和实际用法一致（栈帧越多异常越大）
        Thread worker = Thread.ofVirtual().start(() -> {
            for (int i = 0; i < 200000; i++) {
                hold.add(new SQLException("boom", "42000", 1064));
            }
        });
        worker.join();
        long after = settledHeap();
        long bytes = (after - before) / hold.size();
        hold.clear();
        return bytes;
    }

    /** 连续 GC 直到已用堆稳定（显式 GC 是并发周期，要等它跑完）。 */
    private static long settledHeap() throws InterruptedException {
        long previous = -1;
        for (int i = 0; i < 20; i++) {
            System.gc();
            Thread.sleep(500);
            long used = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            if (used > previous && used - previous < 1024 * 1024) {
                return used;
            }
            previous = used;
        }
        return previous;
    }

    private static int tableLength(Thread thread) throws Exception {
        Object table = table(thread);
        return table == null ? 0 : ((Object[]) table).length;
    }

    private static Object table(Thread thread) throws Exception {
        Field mapField = Thread.class.getDeclaredField("threadLocals");
        mapField.setAccessible(true);
        Object map = mapField.get(thread);
        if (map == null) {
            return null;
        }
        Field tableField = map.getClass().getDeclaredField("table");
        tableField.setAccessible(true);
        return tableField.get(map);
    }

    private static void fail() throws Exception {
        responseError(instance(), new TransactionException("e", new SQLException("boom")));
    }

    private static DaoManager instance() {
        try {
            Constructor<DaoManager> constructor = DaoManager.class.getDeclaredConstructor(DaoFactory.class);
            constructor.setAccessible(true);
            return constructor.newInstance((DaoFactory) null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void responseError(DaoManager instance, TransactionException ex) throws Exception {
        Method method = DaoManager.class.getDeclaredMethod("responseError", Object.class, TransactionException.class);
        method.setAccessible(true);
        method.invoke(instance, null, ex);
    }

    /** 一批虚拟线程停在闩上时的观测结果：ThreadLocal 表的格数范围、表长、LATEST_ERRORS 相关计数。 */
    private static final class VirtualThreadSample {
        int entries;
        int entriesMin = Integer.MAX_VALUE;
        int entriesMax;
        int length;
        /** 表里 key 为 LATEST_ERRORS 的格数（各线程里的最大值）。 */
        int ours;
        /** LATEST_ERRORS 那格里软引用还活着的列表个数、其中的总条数。 */
        int liveLists;
        int liveEntries;
        /** 全部线程结束后 ThreadLocal 表还在的线程数（线程结束时应清空）。 */
        int tablesAfterFinish;
        /** 线程体里抛出的第一个异常（有则说明评估本身写错了）。 */
        volatile Throwable failure;
    }

}
