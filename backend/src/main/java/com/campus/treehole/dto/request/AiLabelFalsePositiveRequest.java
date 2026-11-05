package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 标记 / 取消标记 AI 误判 —— {@code PUT /ai/labels/{id}/false-positive}（3.10.2）。
 *
 * <p><b>⭐ 为什么必须是"布尔开关"而不是只支持"标记"</b>：
 * 审核员会标错（手滑、看错内容），<b>没有取消通道的错误标记会永久污染误判率统计</b> ——
 * 而误判率正是这个功能要回答的核心指标。
 *
 * <p><b>⚠️ 用 {@code Boolean} 而不是 {@code boolean}</b>：
 * 基本类型在未传字段时会得到 {@code false}，
 * <b>把"没传"误当成"取消标记"</b> —— 一次字段名写错就会把别人的标记悄悄清掉。
 * 因此这里必须区分"没传"（拒绝）与"传了 false"（取消）。
 */
@Data
public class AiLabelFalsePositiveRequest {

    /**
     * {@code true} 标记为误判；{@code false} 取消标记。
     *
     * <p><b>⚠️ 必填</b>：缺省时必须报 {@code 10001}，见类注释。
     */
    @NotNull(message = "请指定 falsePositive（true 标记误判 / false 取消标记）")
    private Boolean falsePositive;
}
