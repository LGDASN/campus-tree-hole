package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 「我的举报」列表项 —— {@code GET /reports/mine}（3.6.3）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 本 DTO 的核心边界：{@link #handleResult} 只给"结论"，不给"处置细节"</h2>
 *
 * <p>FR-REPORT-004 明确要求：可以告诉举报人「已屏蔽该内容」，
 * <b>但不能告诉「该用户被封禁 7 天」</b> —— 后者属于<b>对第三方的处置信息</b>，举报人无权知晓。
 *
 * <p><b>为什么这条边界必须写清楚</b>：
 * 从实现角度看，"把处置细节一起返回"是最省事的（数据就在 {@code audit_task} 里），
 * <b>而它不会让任何测试失败</b>、也不会报错，只会在某天变成
 * 「举报人知道自己举报的人被封了多久」这种隐私事故。
 *
 * <p><b>更严重的是</b>：知道处置力度会让举报变成一种"报复工具" ——
 * 用户举报某人的目的从"让内容消失"变成"看他被罚得多重"。
 * 那正是举报机制被滥用、也是治理体系失去公信力的开始。
 *
 * <p><b>⚠️ 本 DTO 因此刻意不含以下字段</b>：
 * {@code assigneeId}（谁处理的）、审核员的处置理由、任何被举报方的身份或处罚信息。
 *
 * <h2>⭐ 举报进度对用户可见是必要的</h2>
 *
 * <p>若举报后没有任何反馈，用户会认为「举报没用」，下次就不举报了 ——
 * <b>治理机制的可信度取决于反馈闭环</b>。
 * 所以 {@link #status} 与 {@link #handleResult} 必须给，且要让人看得懂。
 */
@Data
public class ReportItemResponse {

    private Long reportId;

    /** {@code post} / {@code comment} */
    private String targetType;

    private Long targetId;

    /** 举报理由编码 */
    private String reasonCode;

    /** 举报理由名称（由后端翻译，前端不必维护映射） */
    private String reasonName;

    /**
     * 举报状态：{@code pending} / {@code processing} / {@code valid} / {@code invalid} / {@code duplicate}。
     *
     * <p><b>⭐ 为什么必须区分 valid / invalid / duplicate</b>：
     * 三者对举报人的反馈文案完全不同。若统一成"已处理"，
     * <b>用户会认为平台在和稀泥</b> —— 尤其"举报不成立"时，
     * 明确告诉用户「经核查该内容未违规」，比含糊的「已处理」更尊重人。
     */
    private String status;

    /** 状态名称（如「举报成立」），同样由后端翻译 */
    private String statusName;

    /**
     * 处理结论（如「已屏蔽该内容」）—— <b>只描述对「内容」的处理，不描述对「人」的处罚</b>。
     *
     * <p>见类注释：这是本接口最重要的边界。
     */
    private String handleResult;

    /** 处理时间（未处理时为 null） */
    private LocalDateTime handledAt;

    /** 举报提交时间 */
    private LocalDateTime createdAt;
}
