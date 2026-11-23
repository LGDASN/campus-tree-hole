package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;

/**
 * AI 运行统计 —— {@code GET /ai/config/stats}（管理端）。
 *
 * <p><b>⭐ 为什么配置页要配统计</b>：阈值调高调低不能只凭感觉。
 * 这里直接读 {@code ai_label} / {@code ai_reply} 的真实数据，
 * 让管理员看到"当前阈值拦下了多少条、误判标记占比多少"，
 * <b>把配置调整从"拍脑袋"变成"有依据"</b>。
 *
 * <p>所有数字都来自数据库聚合，不是前端写死的演示值。
 */
@Data
public class AiConfigStatsResponse {

    /** 识别记录总数（{@code ai_label} 行数） */
    private Long totalLabels;

    /** 今日新增识别记录数 */
    private Long todayLabels;

    /** 风险分 ≥ 当前人工审核阈值的记录数（当前策略下会转人工的量） */
    private Long aboveAuditThreshold;

    /**
     * 被标记为误判的记录数。
     *
     * <p>误判标记是审核员对"这一次识别结果"的否定，是优化 prompt / 换模型的依据。
     */
    private Long falsePositiveCount;

    /**
     * 误判率（0~1，保留 4 位小数）。
     *
     * <p>分母是识别记录总数；没有记录时为 0，而不是 null ——
     * 前端拿到 null 会显示空白，0 至少表示"目前没有数据"。
     */
    private BigDecimal falsePositiveRate;

    /** 平均风险分（0~1，保留 4 位小数；无记录时为 0） */
    private BigDecimal avgRiskScore;

    /** AI 暖心回复总数（{@code ai_reply} 行数） */
    private Long totalReplies;

    /** 今日生成的暖心回复数 */
    private Long todayReplies;

    /** 今日回复额度使用率（0~1；日限额为 0 表示不限，此时返回 null） */
    private BigDecimal todayReplyQuotaUsage;
}
