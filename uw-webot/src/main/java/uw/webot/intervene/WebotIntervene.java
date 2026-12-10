package uw.webot.intervene;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uw.webot.WebotSession;
import uw.webot.WebotTab;
import uw.webot.exception.WebotException;
import uw.webot.exception.WebotTimeoutException;

import java.time.Duration;
import java.util.List;

/**
 * 请人介入：把请求（说明加页签截图）发给所有通道，然后阻塞等待，直到有人调用 {@link WebotInterventionRequest#answer} 或超时。
 * 答复是一段文本，由调用方解释：请人手动处理页面时答复"好了"，请人提供验证码时答复验证码。
 * 从 {@code session.intervene()} 取。
 *
 * @author axeon
 * @since 1.0.25
 */
public final class WebotIntervene {

    /**
     * 日志。
     */
    private static final Logger log = LoggerFactory.getLogger(WebotIntervene.class);

    /**
     * 所属会话，请求里带它的实例标识。
     */
    private final WebotSession session;

    /**
     * 人工介入通道，请求发给每一个。
     */
    private final List<WebotInterventionChannel> channels;

    /**
     * 等待答复的时长。
     */
    private final Duration timeout;

    /**
     * @param session 所属会话
     * @param channels 人工介入通道
     * @param timeout  等待答复的时长
     */
    public WebotIntervene(WebotSession session, List<WebotInterventionChannel> channels, Duration timeout) {
        this.session = session;
        this.channels = channels;
        this.timeout = timeout;
    }

    /**
     * 请人介入并等待答复。
     *
     * @param tab    卡住的页签，请求里带它的截图
     * @param reason 说明：卡在哪里、希望人做什么
     * @return 答复文本
     * @throws WebotTimeoutException 超时无人答复
     * @throws WebotException        没有人工介入通道，或等待中被中断
     */
    public String ask(WebotTab tab, String reason) {
        if (channels.isEmpty()) {
            throw new WebotException("no WebotInterventionChannel registered for [" + session.getInstanceKey() + "]");
        }
        WebotInterventionRequest request = new WebotInterventionRequest(session.getInstanceKey(), reason,
                tab.captureEvidence("intervene"));
        for (WebotInterventionChannel channel : channels) {
            channel.send(request);
        }
        log.warn("Intervention requested [{}] for [{}]: {}", request.getId(), session.getInstanceKey(), reason);
        return session.waitingOn(() -> {
            try {
                return request.await(timeout.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new WebotException("interrupted waiting for intervention [" + request.getId() + "]", e);
            } catch (Exception e) {
                throw new WebotTimeoutException("intervention [" + request.getId() + "] for [" + session.getInstanceKey()
                        + "] not answered in " + timeout.toMillis() + "ms");
            }
        });
    }

}
