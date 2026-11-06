package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 敏感词列表项 —— 对应 {@code GET /words}（3.9.1）。
 *
 * <p><b>⭐⭐ 本 DTO 不含任何身份字段</b>（由 {@code NoIdentityLeakTest} 自动断言）：
 * 词库是<b>全局治理配置</b>，与"谁写过什么"无关。
 *
 * <p><b>⭐ 为什么要暴露 {@code hitCount}</b>（文档 3.9.1 的说法）：
 * 它是<b>词库优化的核心依据</b>——
 * <ul>
 *   <li><b>长期零命中</b>的词可能是废词（写错字、规则过时），该清理</li>
 *   <li><b>高命中</b>的词需要检查是否误伤（尤其 {@code intercept} / {@code reject} 档）</li>
 * </ul>
 * 若不暴露这个数字，词库维护只能靠猜。
 */
@Data
public class WordResponse {

    private Long wordId;

    private String word;

    /** {@code exact} / {@code contains} / {@code regex} */
    private String matchType;

    private String category;

    private String action;

    private Boolean enabled;

    /**
     * 历史命中次数。
     *
     * <p><b>⚠️ 它是"自词条创建以来"的累计值</b>，不是本次词库版本内的增量 ——
     * 删除词条会连同计数一起消失，重建同名词条会从 0 开始。
     */
    private Long hitCount;

    /** 备注（为什么加这个词）—— 半年后靠它才知道该不该改 */
    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
