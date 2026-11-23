package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 首页信息流中的**帖子卡片** —— 对应 {@code GET /posts}（《接口文档.md》3.4.4）。
 *
 * <p><b>⭐⭐ 本 DTO 是最需要反复检查"有没有泄露身份"的地方</b>
 *
 * <p>它是全站被调用最频繁的响应，字段也最多。任何一次"顺手加个字段"
 * 都可能把身份信息带出去。因此本 DTO <b>刻意不含以下字段</b>：
 * <ul>
 *   <li>{@code userId} —— 内容表都不存它，出参更不该有</li>
 *   <li>{@code anonymousIdentityId} —— <b>这个尤其危险</b>：它是稳定主键，
 *       拿到后可以跨帖子关联"同一个身份发过哪些内容"，从而把匿名性打穿。
 *       前端只需要 {@code displayName} + {@code avatarSeed} 来渲染</li>
 *   <li>{@code phone} / {@code ip} —— 前者是账号标识，后者可定位到个人</li>
 * </ul>
 *
 * <p>《开发流程文档.md》要求本 DTO 由 {@code NoIdentityLeakTest} 自动断言 ——
 * <b>不靠人工记得检查，靠测试兜住。</b>
 */
@Data
public class FeedItemResponse {

    private Long postId;

    /**
     * 匿名昵称（该帖内的稳定昵称）。
     *
     * <p>同一个帖子内，同一身份永远是这个名字；不同帖子之间会重新随机。
     */
    private String displayName;

    /**
     * 头像种子 —— 前端据此**本地生成**几何头像。
     *
     * <p><b>⭐ 为什么服务端不存也不返回头像图片</b>：
     * ① 省掉一次静态资源请求；
     * ② <b>更重要的是头像不会成为身份标识</b> ——
     * 若头像是一张固定图片，它就成了跨帖可追踪的标识，
     * 与"跨贴重随机"的昵称机制自相矛盾。
     */
    private String avatarSeed;

    /** ⭐ 标题（≤60 字）：列表页展示它而不是正文片段 —— 标题是作者提炼的意图，信息密度更高 */
    private String title;

    /** 正文（已按 {@code replace} 档打码后的文本） */
    private String content;

    /** 图片列表（只回主图 URL；顺序即展示顺序） */
    private List<String> images;

    /** 情绪标签（{@code none} 表示未设置） */
    private String emotionTag;

    /**
     * IP 归属地，**只到省级**（如"江西"）。
     *
     * <p><b>⚠️ 绝不返回完整 IP</b>（E-02）。省一级既满足"展示归属地"的产品需求，
     * 又不构成定位风险。当前阶段该值为 {@code null}（未接入 IP 库）。
     */
    private String ipRegion;

    /** 点赞数（冗余计数，来自 {@code post.like_count}） */
    private Integer likeCount;

    /** 评论数（冗余计数，来自 {@code post.comment_count}） */
    private Integer commentCount;

    /** 收藏数（冗余计数，来自 {@code post.favorite_count}） */
    private Integer favoriteCount;

    /**
     * 当前登录用户是否已点赞。
     *
     * <p><b>⭐ 未登录时恒为 {@code false}</b>（没有"我"的概念）。
     *
     * <p><b>⭐⭐ 这个字段必须"批量查"</b>：若对列表中每条帖子单独查一次点赞状态，
     * 10 条帖子就是 10 次额外查询（N+1）。
     * 实现上一次性
     * {@code SELECT target_id FROM like_record WHERE user_id = ? AND target_id IN (...)}。
     */
    private Boolean liked;

    /** 当前登录用户是否已收藏。语义与 {@link #liked} 完全一致 */
    private Boolean favorited;

    /**
     * 定时销毁时间；{@code null} 表示永久保留。
     *
     * <p><b>⭐ 为什么列表里也要返回它</b>：用户应当明确知道"这条内容什么时候会消失"。
     * 前端可以据此展示"还有 3 小时"，这是 TTL 机制的体验补偿 ——
     * 否则用户某天突然发现帖子没了，会以为平台在偷偷删东西。
     */
    private LocalDateTime destroyAt;

    private LocalDateTime createdAt;
}
