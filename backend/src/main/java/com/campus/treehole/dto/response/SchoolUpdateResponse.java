package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 学校改名 / 删除的结果 —— {@code PUT|DELETE /admin/schools/{id}}。
 *
 * <p>实现 {@link OperationLogAspect.Snapshotable} 让审计切面能直接拿到
 * 变更后的快照与目标 ID（{@code @PathVariable} 已能取到 ID，这里再提供一次是为了
 * "返回值自描述"的一致性；改名/删除都可能紧接着被排查）。
 *
 * <p><b>⚠️ 快照只含 id / name / enabled</b>，不含任何用户信息。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SchoolUpdateResponse implements OperationLogAspect.Snapshotable {

    private Long id;

    private String name;

    private Boolean enabled;

    @Override
    public String toSnapshotJson() {
        return "{\"id\":" + id + ",\"name\":\"" + escape(name)
                + "\",\"enabled\":" + enabled + "}";
    }

    @Override
    public Long toTargetId() {
        return id;
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
