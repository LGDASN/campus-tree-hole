package com.campus.treehole.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新建话题 —— {@code POST /admin/topics}（3.11.x）。
 */
@Data
public class TopicCreateRequest {

    /** 编码：只允许小写字母/数字/下划线/连字符（接口与 URL 里用它，避免中文编码问题） */
    @NotBlank(message = "话题编码不能为空")
    @Pattern(regexp = "^[a-z0-9_-]{2,32}$", message = "话题编码只能是 2-32 位小写字母、数字、下划线或连字符")
    private String code;

    /** 展示名 */
    @NotBlank(message = "话题名称不能为空")
    @Size(max = 32, message = "话题名称不能超过 32 字")
    private String name;

    /**
     * 绑定的情绪标签（选填）。
     *
     * <p>传了 → 话题下 = 该标签的帖子（可被筛选，删除前会校验是否有帖子）；
     * 不传 → 纯展示话题（没有帖子，可随时删除）。
     */
    private String emotionTag;

    /** 排序权重（越大越靠前），默认 0 */
    @Min(value = 0, message = "排序权重不能为负")
    @Max(value = 9999, message = "排序权重不能超过 9999")
    private Integer sortOrder;

    /** 是否展示，默认 true */
    private Boolean enabled;
}
