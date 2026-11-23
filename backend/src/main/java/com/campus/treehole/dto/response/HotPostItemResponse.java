package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 首页右栏「热门帖子」列表项 —— {@code GET /posts/hot}（《接口文档.md》3.4.7）。
 *
 * <p><b>⭐ 热门的口径</b>：按互动量加权排序（点赞×3 + 评论×2 + 收藏×1），
 * 且只看**最近 7 天**的公开内容 —— 不加时间窗，"热门"会被几个月前的老帖永久占据，
 * 首页右栏就变成了"历史总榜"，对每天来逛的人没有意义。
 *
 * <p><b>⚠️ 字段刻意比首页卡片少</b>：右栏只有 300px 宽，塞图片/情绪标签/AI 回复
 * 会让它比正文还重。只给"能判断要不要点"的最小信息。
 */
@Data
public class HotPostItemResponse {

    /** 帖子 ID */
    private Long postId;

    /** 该帖内的匿名昵称（**不含任何真实身份**） */
    private String displayName;

    /** ⭐ 标题（≤60 字）：右栏热门区展示标题而不是摘要（摘要仅作标题缺失时的兜底） */
    private String title;

    /** 正文摘要（截断到 40 字） */
    private String contentSnippet;

    /** 点赞数（右栏用它做"热度"的可读提示） */
    private Integer likeCount;

    /** 评论数 */
    private Integer commentCount;
}
