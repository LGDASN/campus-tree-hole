package com.campus.treehole.ai;

/**
 * 暖心回复客户端抽象 —— 针对一条帖子生成 AI 回复文案。
 *
 * <p><b>职责边界（《开发流程文档.md》4.2）：业务 Service 只依赖本接口</b>，
 * 不许直接写 HTTP。具体厂商由 {@code impl/HttpAiReplyClient} 决定。
 *
 * <p><b>降级约定：</b>生成失败（超时/无额度/服务不可用）返回 {@code null}，
 * 由业务层（{@code AiReplyService}）兜底为预置模板，保证页面不空白。
 */
public interface AiReplyClient {

    /**
     * 生成一条暖心回复。
     *
     * @param content    帖子正文
     * @param emotionTag 发帖人自选的情绪标签（如 anxious/sad），用于让回复更贴合语境；可为 null
     * @return 回复文案；失败返回 {@code null}
     */
    String generateReply(String content, String emotionTag);
}
