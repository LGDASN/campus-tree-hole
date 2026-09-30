package com.campus.treehole.ai;

import java.util.List;

/**
 * AI 内容识别结果 —— {@link ContentAuditClient} 的返回值。
 *
 * <p>对应 {@code ai_label} 表的核心字段（risk_score / labels / emotion_guess）。
 * 用 record 表达"一次识别的不可变快照"。
 *
 * @param riskScore 综合风险分 0~1（≥ 阈值则转人工审核）
 * @param labels    命中的违规类别（abuse/ad/porn/self_harm/privacy/politics），无命中为空列表
 * @param emotion   AI 推断的发帖人情绪（happy/anxious/sad/angry/calm/none）
 */
public record AiAuditResult(double riskScore, List<String> labels, String emotion) {
}
