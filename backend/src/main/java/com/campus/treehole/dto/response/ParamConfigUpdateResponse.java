package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

/**
 * 修改系统参数的结果 —— {@code PUT /admin/params}（3.11.5）。
 *
 * <p><b>⚠️ 与文档的一处偏差</b>：文档写响应 {@code data: null}，本实现返回
 * {@code {before, after}}。原因与 {@code PUT /ai/config} 相同 ——
 * 文档同时要求"必须记入操作日志（{@code EDIT_PARAM}，含前后快照）"，
 * 而本项目的操作日志<b>只允许由切面写入</b>，切面只能从<b>返回值</b>取快照。
 *
 * <p><b>⭐ 为什么要前后快照</b>：限流阈值改动直接影响全站体验 ——
 * <b>如果误改成"每小时 1 帖"，全站用户立刻无法发帖</b>。
 * 事后必须能回答"改之前是多少、什么时候改的、谁改的"。
 */
@Data
public class ParamConfigUpdateResponse implements OperationLogAspect.Snapshotable {

    private ParamConfigResponse before;

    private ParamConfigResponse after;

    @Override
    public String toSnapshotJson() {
        return "{\"before\":" + toJson(before) + ",\"after\":" + toJson(after) + "}";
    }

    /** 全站参数没有业务主键，用 0 作哨兵（同 {@code ai_config}） */
    @Override
    public Long toTargetId() {
        return 0L;
    }

    private static String toJson(ParamConfigResponse c) {
        if (c == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"ttlOptions\":").append(c.getTtlOptions()).append(',');
        sb.append("\"defaultTtl\":").append(c.getDefaultTtl()).append(',');
        sb.append("\"postPerHour\":").append(c.getPostRateLimit().getPerHour()).append(',');
        sb.append("\"postPerDay\":").append(c.getPostRateLimit().getPerDay()).append(',');
        sb.append("\"commentPerHour\":").append(c.getCommentRateLimit().getPerHour()).append(',');
        sb.append("\"reportPerHour\":").append(c.getReportRateLimit().getPerHour()).append(',');
        sb.append("\"searchPerMinute\":").append(c.getSearchRateLimit().getPerMinute()).append(',');
        sb.append("\"uploadPerHour\":").append(c.getUploadRateLimit().getPerHour()).append(',');
        sb.append("\"regeneratePerMinute\":").append(c.getRegenerateLimit().getPerMinute()).append(',');
        sb.append("\"aiAuditThreshold\":").append(c.getAiAuditThreshold());
        return sb.append('}').toString();
    }
}