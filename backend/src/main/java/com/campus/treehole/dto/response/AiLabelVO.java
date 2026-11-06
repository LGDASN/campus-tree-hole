package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * AI 识别结果 —— {@code GET /audit/tasks/{id}}（3.8.2）的 {@code aiLabel} 字段。
 *
 * <p><b>⭐ 它是参考而非结论</b>（文档 3.8.2）：
 * AI 风险分低（如 0.32）但用户举报理由为 {@code bullying} 时，
 * <b>应以人工判断为准</b>。
 *
 * <p>界面需要明确"AI 识别结果仅供参考"，避免审核员盲信机器分 ——
 * 所以接口把 <b>分数与命中标签一起返回</b>，
 * 让审核员能看到"AI 为什么给这个分"，而不是只看到一个数字。
 */
@Data
public class AiLabelVO {

    /** 综合风险分 0~1 */
    private BigDecimal riskScore;

    /** 命中标签明细（如 abuse:0.93），让审核员理解分数来源 */
    private List<LabelItem> labels;

    /**
     * 是否已被人工标记为**误判**。
     *
     * <p>用于后续优化模型；同时也提醒审核员"这条 AI 结论此前被否定过"。
     */
    private Boolean isFalsePositive;

    /** 单个标签及其分数 */
    @Data
    public static class LabelItem {

        private String label;

        private BigDecimal score;
    }
}
