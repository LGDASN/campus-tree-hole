package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 内容识别试跑结果 —— {@code POST /ai/test-audit}（管理端）。
 *
 * <p><b>⭐ 调阈值前先在这里试一条</b>：把一段真实风格的文本丢给当前配置的 AI，
 * 看它给出多少分、命中什么标签、会不会触发自动处置。
 * 这比"改完阈值等线上出问题"安全得多，也让"阈值"这个抽象数字变得可感知。
 *
 * <p><b>⚠️ {@code available=false} 表示 AI 不可用（降级）</b>，不是接口错误：
 * 未配 Key、超时、模型返回无法解析都会走到这里。页面应显示为"当前降级为敏感词过滤"，
 * 而不是报错弹窗。
 */
@Data
public class AiAuditTestResponse {

    /** AI 是否真的给出了识别结果（false = 降级） */
    private Boolean available;

    /** 说明：成功时为空，降级时说明原因 */
    private String message;

    /** 风险分 0~1 */
    private BigDecimal riskScore;

    /** 命中标签（abuse / ad / porn / self_harm / privacy / politics） */
    private List<String> labels;

    /** AI 推断的情绪（happy / anxious / sad / angry / calm / none） */
    private String emotion;

    /** 耗时（毫秒） */
    private Long latencyMs;

    /** 是否达到当前人工审核阈值 */
    private Boolean aboveAuditThreshold;

    /** 是否达到当前自动处置阈值（且自动处置开关开启） */
    private Boolean aboveAutoBlockThreshold;

    /** 当前服务商标识 */
    private String provider;
}
