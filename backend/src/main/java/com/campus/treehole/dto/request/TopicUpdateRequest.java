package com.campus.treehole.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改话题 —— {@code PUT /admin/topics/{id}}（3.11.x）。
 *
 * <p><b>⚠️ 编码不可改</b>：它是话题的稳定标识（前端筛选、外链、统计都靠它），
 * 改编码等于换了一个话题。故本 DTO 没有 {@code code} 字段 —— 不是漏了。
 *
 * <p>所有字段均可选：{@code null} 表示不修改。
 */
@Data
public class TopicUpdateRequest {

    @Size(min = 1, max = 32, message = "话题名称需为 1-32 字")
    private String name;

    /** 绑定/解绑情绪标签（传空串表示解绑 → 变成纯展示话题） */
    private String emotionTag;

    @Min(value = 0, message = "排序权重不能为负")
    @Max(value = 9999, message = "排序权重不能超过 9999")
    private Integer sortOrder;

    private Boolean enabled;
}
