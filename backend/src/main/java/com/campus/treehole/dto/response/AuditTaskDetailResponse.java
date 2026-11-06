package com.campus.treehole.dto.response;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.util.List;

/**
 * 审核任务详情 —— {@code GET /audit/tasks/{id}}（3.8.2）。
 *
 * <p><b>⭐ 本类继承 {@link AuditPostVO}</b>：
 * 详情 = 「任务字段」 + 「内容字段」，而内容部分必须受
 * 「审核端零身份泄露」的同一道保护 ——
 * <b>继承让"详情页不可能绕开那道保护"成为结构事实</b>，
 * 而不是"记得在详情里也用 AuditPostVO"。
 *
 * <p>JSON 输出仍是<b>扁平</b>的（与《接口文档.md》3.8.2 的示例一致）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class AuditTaskDetailResponse extends AuditPostVO {

    private Long taskId;

    /** {@code word} / {@code report} / {@code ai} */
    private String source;

    private String priority;

    /** {@code pending} / {@code processing} / {@code done} */
    private String status;

    /** 处置结果（{@code done} 后才有值）：{@code pass} / {@code limit} / {@code block} / {@code ban} */
    private String result;

    /** 处置理由编码（{@code done} 后才有值） */
    private String reasonCode;

    /** 处置理由的名称（由后端翻译，前端不必维护映射） */
    private String reasonName;

    /** 处置理由的补充说明 */
    private String reasonDetail;

    /** AI 识别结果；无识别记录时为 {@code null} */
    private AiLabelVO aiLabel;

    /**
     * 该内容的**历史举报**列表。
     *
     * <p>⚠️ 每条都不含 {@code reporterId}（BR-030，见 {@link AuditReportVO}）。
     */
    private List<AuditReportVO> reports;
}
