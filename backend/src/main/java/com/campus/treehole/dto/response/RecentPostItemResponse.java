package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * "常逛的帖子"列表项 —— {@code GET /user/recent-posts}（《接口文档.md》3.1.10）。
 *
 * <p><b>⭐ 只有{@code 我}能看这份数据</b>：它描述的是"我看过什么"，
 * 比帖子本身更敏感。因此本 DTO <b>不含 {@code userId}</b>，也不做"谁看过我的帖子"的反向查询。
 *
 * <p><b>⚠️ 为什么不复用 {@link FeedItemResponse}（首页卡片）</b>：
 * 侧栏只需要"标题摘要 + 去了几次 + 什么时候去的"，
 * 返回点赞/收藏/图片/AI 回复等字段纯属浪费；而且
 * <b>把首页 DTO 塞进"侧栏小部件"会让两个页面耦合</b> ——
 * 将来首页加字段，侧栏也会莫名其妙多出请求体积。
 */
@Data
public class RecentPostItemResponse {

    /** 帖子 ID（点击跳转用） */
    private Long postId;

    /** 该帖内的匿名昵称（与详情页一致，**不含任何真实身份**） */
    private String displayName;

    /** ⭐ 标题（≤60 字）：侧栏"常逛的帖子"展示标题 */
    private String title;

    /** 正文摘要（截断到 40 字） */
    private String contentSnippet;

    /** 累计浏览次数 —— 前端可显示"去过 3 次" */
    private Integer viewCount;

    /** 最近一次浏览时间 */
    private LocalDateTime lastViewedAt;
}
