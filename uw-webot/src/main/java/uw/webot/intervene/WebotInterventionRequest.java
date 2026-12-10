package uw.webot.intervene;

import uw.common.util.SystemClock;

import java.util.Date;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 一次人工介入请求：一段说明（卡在哪里、希望人做什么）加上发起时的页面截图。
 * 通道把它送出去，人答复时调用 {@link #answer}，等待的流程随即继续。
 *
 * @author axeon
 * @since 1.0.25
 */
public final class WebotInterventionRequest {

    /**
     * 请求 ID 发号器。
     */
    private static final AtomicLong SEQ = new AtomicLong();

    /**
     * 请求 ID。
     */
    private final String id = "webot-" + SEQ.incrementAndGet();

    /**
     * 实例标识。
     */
    private final String instanceKey;

    /**
     * 说明：卡在哪里、希望人做什么。
     */
    private final String reason;

    /**
     * 发起时间。
     */
    private final Date createTime = SystemClock.nowDate();

    /**
     * 发起请求时的截图，截不到为 null。
     */
    private final String evidence;

    /**
     * 答复，第一次 answer 生效。
     */
    private final CompletableFuture<String> answer = new CompletableFuture<>();

    WebotInterventionRequest(String instanceKey, String reason, String evidence) {
        this.instanceKey = instanceKey;
        this.reason = reason;
        this.evidence = evidence;
    }

    /**
     * 答复。只有第一次答复有效，之后的答复被忽略。
     *
     * @param content 答复内容
     */
    public void answer(String content) {
        answer.complete(content);
    }

    /**
     * 等人答复。
     *
     * @param timeoutMillis 最长等待时间（毫秒）
     * @return 答复内容
     * @throws Exception 超时或被中断
     */
    String await(long timeoutMillis) throws Exception {
        return answer.get(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * 请求 ID。
     *
     * @return 请求 ID
     */
    public String getId() {
        return id;
    }

    /**
     * 实例标识。
     *
     * @return 实例标识
     */
    public String getInstanceKey() {
        return instanceKey;
    }

    /**
     * 说明：卡在哪里、希望人做什么。
     *
     * @return 说明
     */
    public String getReason() {
        return reason;
    }

    /**
     * 发起时间。
     *
     * @return 发起时间
     */
    public Date getCreateTime() {
        return createTime;
    }

    /**
     * 发起请求时的截图。
     *
     * @return 截图文件路径，截不到为 null
     */
    public String getEvidence() {
        return evidence;
    }

    /**
     * 是否已答复。
     *
     * @return 是否已答复
     */
    public boolean isAnswered() {
        return answer.isDone();
    }

    /**
     * 答复内容。
     *
     * @return 答复内容，未答复为 null
     */
    public String getAnswer() {
        return answer.getNow(null);
    }

}
