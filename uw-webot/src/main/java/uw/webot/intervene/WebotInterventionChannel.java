package uw.webot.intervene;

/**
 * 人工介入通知通道扩展点：把"需要人来看一眼"的请求发出去。调用方自行实现并注册为 Spring Bean 即可接入
 * （发 IM、发工单等）。答复通过 {@link WebotInterventionRequest#answer} 回填。
 *
 * @author axeon
 * @since 1.0.0
 */
public interface WebotInterventionChannel {

    /**
     * 发送一次请求。实现只负责送达，不等答复。
     *
     * @param request 请求
     */
    void send(WebotInterventionRequest request);

}
