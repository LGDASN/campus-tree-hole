package com.campus.treehole.ai;

/**
 * 内容识别客户端抽象 —— 对一段文本做 AI 风险识别。
 *
 * <p><b>职责边界（《开发流程文档.md》4.2）：业务 Service 不许直接写 HTTP 调用</b>，
 * 只能依赖本接口；具体调用哪个厂商由 {@code impl/HttpContentAuditClient} 实现决定，
 * 便于替换与降级。
 *
 * <p><b>当前实现：DeepSeek 用 prompt 做风险分类</b>（不是专用内容安全 API），
 * 因此识别能力弱于阿里云内容安全 / 腾讯天御，定位是敏感词引擎之外的「辅助增强」。
 *
 * <p><b>降级约定：</b>调用失败（超时/无额度/服务不可用）返回 {@code null}，
 * 调用方应理解为"AI 识别不可用"，降级为纯敏感词结果，不得阻断发帖主链路。
 */
public interface ContentAuditClient {

    /**
     * 对文本做风险识别。
     *
     * @param text 待检文本（帖子正文 / 评论内容）
     * @return 识别结果；调用失败返回 {@code null}（表示降级，不参与判断）
     */
    AiAuditResult audit(String text);
}
