package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

/**
 * AI 配置修改结果 —— {@code PUT /ai/config}（3.10.4）的响应负载。
 *
 * <hr>
 *
 * <h2>⚠️ 一处与文档不同、需要说明的取舍</h2>
 *
 * <p>《接口文档.md》3.10.4 写的响应是 {@code data: null}。本实现返回
 * {@code {before, after}} 两个对象，原因：
 *
 * <p><b>文档同时要求「本接口必须记入操作日志（{@code EDIT_AI_CONFIG}，含前后快照）」</b>，
 * 而本项目的操作日志<b>只允许由 {@code @LogOperation} 切面写入</b>
 * （禁止手工 insert，见《项目结构文档.md》跨模块约定第 3 条）。
 * 切面拿快照的唯一途径是<b>方法的返回值</b>（{@code Snapshotable}）。
 *
 * <p>因此要满足"前后快照"，返回值就必须同时携带 before 与 after ——
 * 这两件事在文档里是有张力的，本实现选择<b>满足审计要求</b>，
 * 并把 {@code data} 从 {@code null} 改成这个对象。
 *
 * <p>顺带的好处：前端改完配置可以<b>直接用返回值刷新界面</b>，不必再发一次 GET。
 *
 * <h2>⭐ 快照里不会有任何密钥</h2>
 *
 * <p>两个 {@link AiConfigResponse} 都不含 {@code apiKey}（只有 {@code apiKeyConfigured}），
 * 因此审计日志中<b>也不会出现密钥</b> —— {@code operation_log} 是长期留存表。
 */
@Data
public class AiConfigUpdateResponse implements OperationLogAspect.Snapshotable {

    /** 修改前的配置 */
    private AiConfigResponse before;

    /** 修改后的配置（也是本次响应的主体） */
    private AiConfigResponse after;

    /**
     * 审计快照：{@code {"before":{...},"after":{...}}}。
     *
     * <p><b>⭐ 只含会变的字段</b>（开关/阈值/超时/限额/服务商/模板），
     * 不含密钥、不含任何用户数据。
     */
    @Override
    public String toSnapshotJson() {
        return "{\"before\":" + toJson(before) + ",\"after\":" + toJson(after) + "}";
    }

    /**
     * 全局配置没有业务主键。
     *
     * <p><b>⚠️ 用 {@code 0} 作为哨兵值</b>：{@code operation_log.target_id} 允许为 NULL，
     * 但切面要求能拿到一个目标标识才肯写日志。
     * {@code ai_config} 是<b>全局唯一</b>的一份配置，{@code 0} 表示"全局"。
     * 这一点在《接口文档.md》1.3 与操作日志说明里都有对应表述。
     */
    @Override
    public Long toTargetId() {
        return 0L;
    }

    /** 手工拼 JSON（避免在 DTO 里引入 ObjectMapper，也避免把 null 写成 "null" 字符串） */
    private static String toJson(AiConfigResponse c) {
        if (c == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"auditEnabled\":").append(c.getAuditEnabled()).append(',');
        sb.append("\"auditThreshold\":").append(c.getAuditThreshold()).append(',');
        sb.append("\"auditTimeoutMs\":").append(c.getAuditTimeoutMs()).append(',');
        sb.append("\"autoBlockEnabled\":").append(c.getAutoBlockEnabled()).append(',');
        sb.append("\"autoBlockThreshold\":").append(c.getAutoBlockThreshold()).append(',');
        sb.append("\"replyEnabled\":").append(c.getReplyEnabled()).append(',');
        sb.append("\"replyTimeoutMs\":").append(c.getReplyTimeoutMs()).append(',');
        sb.append("\"replyDailyLimit\":").append(c.getReplyDailyLimit()).append(',');
        sb.append("\"provider\":").append(quote(c.getProvider())).append(',');
        sb.append("\"fallbackTemplateCount\":")
                .append(c.getFallbackTemplates() == null ? 0 : c.getFallbackTemplates().size());
        return sb.append('}').toString();
    }

    private static String quote(String s) {
        return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
