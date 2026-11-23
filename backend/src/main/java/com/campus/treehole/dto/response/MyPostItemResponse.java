package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 我的树洞 —— 列表项（《接口文档.md》3.1.6）。
 *
 * <p><b>⭐ 与 {@code FeedItemResponse}（首页卡片，3.4.4）的关系</b>：
 * 两者字段高度重合但<b>关注点不同</b>，因此刻意做成两个类：
 * <ul>
 *   <li>首页卡片要 `liked` / `favorited`（当前用户对别人的帖子做过什么）</li>
 *   <li>我的树洞要 {@link #status} / {@link #destroyAt}（我自己内容的状态与销毁倒计时）</li>
 * </ul>
 * 硬合成一个类会塞进一堆"某些场景恒为 null"的字段，
 * 而且将来首页加字段时会不由自主地也加到"我的树洞"上。
 * <b>字段重合不代表语义相同。</b>
 */
@Data
public class MyPostItemResponse {

    /** 帖子 ID（也是游标分页的 {@code nextCursor} 取值来源） */
    private Long postId;

    /**
     * ⭐ 匿名昵称（如"今晚的橘猫"）。
     *
     * <p><b>即使是"我自己的"列表，展示的也是匿名昵称</b>，保持全站呈现口径一致 ——
     * 这样能减少"某处不小心漏了 userId"的机会（《接口文档.md》3.1.6 设计思路）。
     */
    private String displayName;

    /** ⭐ 标题（≤60 字）：我的树洞列表展示 */
    private String title;

    /** 正文（列表用，前端按需截断展示；不做服务端截断，避免详情与列表文案不一致） */
    private String content;

    /** 情绪标签（见 {@code EmotionTag}） */
    private String emotionTag;

    /**
     * ⭐ 帖子状态（见 {@code PostStatus}）—— <b>本接口与首页列表最重要的差异字段</b>。
     *
     * <p>首页只返回 {@code published} 的帖子；本接口会返回 {@code pending}（审核中）与
     * {@code blocked}（已屏蔽）等**非公开状态** ——
     * 否则用户会认为"我的帖子凭空消失了"，反而引发申诉与投诉。
     * 前端对 {@code blocked} 需配合通知里的处置理由一起展示。
     */
    private String status;

    /** 图片数量（列表页只需数量决定是否渲染九宫格占位，不必返回每张图的 URL） */
    private Integer imageCount;

    private Integer likeCount;

    private Integer commentCount;

    private Integer favoriteCount;

    /**
     * 定时销毁时间（未设 TTL 时为 null）。
     *
     * <p>前端据此展示"还有 X 小时销毁"—— <b>让用户对自己内容的生命周期有预期</b>，
     * 而不是某天突然发现帖子没了。
     */
    private LocalDateTime destroyAt;

    private LocalDateTime createdAt;
}
