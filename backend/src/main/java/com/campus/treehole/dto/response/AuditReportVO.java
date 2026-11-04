package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 审核详情里的一条**历史举报** —— {@code GET /audit/tasks/{id}}（3.8.2）的 {@code reports}。
 *
 * <p><b>⭐⭐⭐ 本类比 {@code AuditPostVO} 更严格：连 {@code reporterId} 都不返回</b>
 * （文档 3.8.2）。
 *
 * <p>审核员判断"举报是否成立"只需要看<b>理由与证据</b>，
 * <b>不需要知道是谁举报的</b>。这是「举报人身份永久不可见」（BR-030）
 * 在管理端的落地。
 *
 * <p><b>⚠️ 为什么这条比"不给 userId"更值得强调</b>：
 * 举报是用户行使监督权的行为，<b>一旦举报人可被识别，举报量会立刻崩塌</b>
 * —— 而治理闭环完全依赖举报这个入口。
 */
@Data
public class AuditReportVO {

    private Long reportId;

    /** 理由编码（见 {@code AuditReason}） */
    private String reasonCode;

    /** 理由中文名（由后端翻译，避免前端各自维护一份映射） */
    private String reasonName;

    /** 举报人的补充说明 */
    private String reasonDetail;

    /** 证据截图 URL 列表 */
    private List<String> evidenceUrls;

    private LocalDateTime createdAt;
}
