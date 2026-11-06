package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

/**
 * 处置响应 —— {@code POST /audit/tasks/{id}/handle}（3.8.3）。
 *
 * <p><b>⭐ 为什么要返回 {@code postStatus}</b>：审核员点完"屏蔽"后，
 * 界面要立刻反映出"这条内容现在的状态"，而<b>不应让前端自己猜"屏蔽后是什么状态"</b>
 * （猜错了界面就会显示错误信息）。
 *
 * <p><b>⭐ {@code notified}</b> 告诉调用方"作者是否已收到通知"：
 * 通知写入失败不应让处置回滚（处置是终局动作，不能因为通知表故障而放弃），
 * 但<b>必须如实告诉审核员"没通知到"</b>，以便人工补通知。
 */
@Data
public class AuditHandleResponse implements OperationLogAspect.Snapshotable {

    private Long taskId;

    /** 处置后的内容状态（{@code published} / {@code limited} / {@code blocked} …） */
    private String postStatus;

    /** 是否已成功写入通知（写入失败为 {@code false}，但不影响处置结果） */
    private Boolean notified;

    /** 处置结果（回显，便于前端确认） */
    private String result;

    /**
     * 变更后快照 —— <b>只含变更标识，不含内容全文</b>。
     *
     * <p>{@code operation_log} 是长期留存表，
     * 把被处置内容全文抄进去等于让"已屏蔽"的内容在日志里永久可读 ——
     * 那会让屏蔽失去意义（FR-AUDIT-007 要求快照"只含变更字段"）。
     */
    @Override
    public String toSnapshotJson() {
        return "{\"taskId\":" + taskId
                + ",\"result\":" + quote(result)
                + ",\"postStatus\":" + quote(postStatus)
                + ",\"notified\":" + (notified != null && notified)
                + "}";
    }

    /** 目标 ID —— 让审计日志的 {@code target_id} 指向审核任务 */
    @Override
    public Long toTargetId() {
        return taskId;
    }

    private static String quote(String s) {
        return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
