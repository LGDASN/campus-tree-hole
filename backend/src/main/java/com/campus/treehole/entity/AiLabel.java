package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 内容识别结果 —— 对应表 {@code ai_label}（见《数据库设计.md》第二章第 10 节）。
 *
 * <p><b>⭐ 两个字段的设计意图（答辩可讲）</b>：
 *
 * <p><b>① {@link #emotionSource} 必须区分"用户手选"与"AI 推断"</b> ——
 * 否则无法回答"这个情绪标签是用户自己选的还是机器猜的"，直接关系到统计可信度。
 * 用户手选优先级更高：本人对自己情绪的标注比机器猜测可信。
 *
 * <p><b>② {@link #provider} 记录服务商与版本</b> ——
 * 用于回溯"某次误判是不是换了模型之后出现的"。
 * <b>没有版本记录的 AI 效果对比是没法做的</b>，这在写论文的性能/准确率章节时尤其重要。
 *
 * <p><b>⚠️ 识别结果仅供参考</b>：大模型会误判，最终处置以敏感词引擎 + 人工审核为准。
 * 管理端展示时必须标注"AI 仅供参考"，并提供 {@link #isFalsePositive} 标记入口。
 */
@Data
@TableName("ai_label")
public class AiLabel {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 目标类型：post 帖子 / comment 评论 */
    private String targetType;

    /** 目标 ID */
    private Long targetId;

    /** 服务商标识与版本，如 {@code deepseek/deepseek-flash}（由 AiProperties.providerTag() 生成） */
    private String provider;

    /** 综合风险分 0~1（≥ 阈值转人工审核） */
    private BigDecimal riskScore;

    /** 命中标签明细（数据库为 JSON 类型），如 {@code [{"label":"abuse","score":0.93}]} */
    private String labels;

    /** AI 推断的情绪标签（与用户手选区分） */
    private String emotionGuess;

    /** 情绪标签来源：user 用户手选 / ai AI 推断 */
    private String emotionSource;

    /** 管理端标记的误判（用于后续优化模型或调整 prompt） */
    private Boolean isFalsePositive;

    private LocalDateTime createdAt;
}
