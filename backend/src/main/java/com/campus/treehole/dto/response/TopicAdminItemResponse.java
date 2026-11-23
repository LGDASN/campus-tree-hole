package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端话题列表项 —— {@code GET /admin/topics}（3.11.x）。
 *
 * <p>与用户端的 {@link TopicItemResponse} 的区别：这里**带隐藏状态与删除校验信息**，
 * 因为管理员需要看到"这个话题现在能不能删、为什么不能删"。
 */
@Data
public class TopicAdminItemResponse {

    private Long id;

    private String code;

    private String name;

    /** 绑定的情绪标签（null = 纯展示话题） */
    private String emotionTag;

    /** 排序权重 */
    private Integer sortOrder;

    /** 是否在用户端展示 */
    private Boolean enabled;

    /**
     * ⭐ 该话题下的**全部**可见帖子数（不限时间窗）。
     *
     * <p>它是<b>删除校验的依据</b>：{@code > 0} 时不允许删除，只能隐藏。
     * 与榜单上的"最近 7 天"计数故意分开 —— 否则删除时会出现
     * "榜单显示 0 条，却因为有一条三个月前的帖子而删不掉"的费解情况。
     */
    private Long totalPosts;

    /** 最近 7 天的帖子数（榜单口径，纯展示用） */
    private Long recentPosts;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
