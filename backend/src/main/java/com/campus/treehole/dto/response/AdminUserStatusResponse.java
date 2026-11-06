package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 修改账号状态的结果 —— {@code PUT /admin/users/{id}/status}（3.11.2）。
 *
 * <p>实现 {@link OperationLogAspect.Snapshotable} 以便审计切面取**前后快照** ——
 * 账号处置是<b>影响最大的写操作之一</b>（用户可能立刻无法发言），必须可追溯。
 *
 * <p><b>⭐ 快照里只有状态，没有原因与用户资料</b>：{@code operation_log} 是长期留存表，
 * 把处置原因全文抄进去没有额外价值（原因本来就在 {@code user.ban_reason} 里），
 * 反而会让日志体量无谓膨胀。
 */
@Data
public class AdminUserStatusResponse implements OperationLogAspect.Snapshotable {

    private Long userId;

    /** 变更后的状态 */
    private String status;

    /** 变更后的解禁时间（{@code normal} / {@code limited} / 永久封禁时为 null） */
    private LocalDateTime banUntil;

    /** 变更前的状态（供审计快照用） */
    private String previousStatus;

    /** 变更前的解禁时间（供审计快照用） */
    private LocalDateTime previousBanUntil;

    @Override
    public String toSnapshotJson() {
        return "{\"before\":{\"status\":" + quote(previousStatus)
                + ",\"banUntil\":" + quote(previousBanUntil == null ? null : previousBanUntil.toString()) + "}"
                + ",\"after\":{\"status\":" + quote(status)
                + ",\"banUntil\":" + quote(banUntil == null ? null : banUntil.toString()) + "}}";
    }

    /** 审计日志的 target 是用户，target_id 就是 userId */
    @Override
    public Long toTargetId() {
        return userId;
    }

    private static String quote(String s) {
        return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
