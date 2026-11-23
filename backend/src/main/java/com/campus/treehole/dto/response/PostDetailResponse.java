package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 帖子详情 —— 对应 {@code GET /posts/{id}}（《接口文档.md》3.4.5）。
 *
 * <p><b>⭐⭐ 本 DTO 是所有出参里"字段最全"的一个，因此也是最需要警惕身份泄露的一个</b>
 *
 * <p>它比列表卡片（{@code FeedItemResponse}）多出 {@code status} / {@code isAuthor} /
 * {@code aiReply} 三块。任何一次"顺手加个字段"都可能把身份带出去。
 * 因此本 DTO <b>同样刻意不含</b> {@code userId} / {@code anonymousIdentityId} /
 * {@code phone} / {@code ip}（由 {@code NoIdentityLeakTest} 自动断言）。
 *
 * <p><b>⚠️ {@code isAuthor} 与 {@code anonymousIdentityId} 的区别（容易被混淆）</b>：
 * <ul>
 *   <li>{@code isAuthor} 是一个 <b>布尔值</b>，只回答"<b>你</b>是不是作者" ——
 *       它不透露"作者是谁"，对任何非作者而言它都是 {@code false}，
 *       拿不到任何可用于关联的信息</li>
 *   <li>{@code anonymousIdentityId} 是一个 <b>稳定主键</b> ——
 *       它能跨帖子把同一身份的内容串起来，是真正会打穿匿名性的字段。
 *       <b>因此 {@code isAuthor} 可以返回，{@code anonymousIdentityId} 绝不能。</b></li>
 * </ul>
 */
@Data
public class PostDetailResponse {

    private Long postId;

    /** 匿名昵称（该帖内的稳定昵称） */
    private String displayName;

    /** 头像种子（前端本地生成几何头像；服务端不存头像图片） */
    private String avatarSeed;

    /** ⭐ 标题（≤60 字）：详情页顶部展示 */
    private String title;

    /** 正文 */
    private String content;

    /** 图片列表（顺序即展示顺序） */
    private List<String> images;

    /** 情绪标签 */
    private String emotionTag;

    /**
     * IP 归属地，**只到省级**（如"江西"）。
     *
     * <p><b>⚠️ 绝不返回完整 IP</b>（E-02）。当前阶段为 {@code null}（未接入 IP 库）。
     */
    private String ipRegion;

    /**
     * 帖子状态：{@code published} / {@code pending} / {@code blocked} / {@code self_only}。
     *
     * <p><b>⭐⭐ 为什么详情要返回状态（而列表不需要）</b>：
     * 作者访问自己的 {@code blocked}（已屏蔽）或 {@code pending}（待审）帖子时，
     * 前端需要展示"该内容因 XX 已被限制展示"、"内容审核中"这类提示。
     * <b>不返回 404 是必要的 —— 用户需要知道"我的东西去哪了、为什么"。</b>
     */
    private String status;

    private Integer likeCount;

    private Integer commentCount;

    private Integer favoriteCount;

    /** 当前登录用户是否已点赞（未登录恒为 {@code false}） */
    private Boolean liked;

    /** 当前登录用户是否已收藏（未登录恒为 {@code false}） */
    private Boolean favorited;

    /**
     * ⭐ 当前访问者**是不是这条帖子的作者**。
     *
     * <p><b>用途</b>：前端据此决定是否显示"编辑 / 删除"入口，
     * 以及是否显示楼主可用的管理操作（FR-INT-006：楼主可删除自己帖子下的评论）。
     *
     * <p><b>⚠️ 服务端仍必须独立校验归属</b>：这个字段只是给前端做界面决策用的，
     * <b>不能作为权限依据</b> —— 客户端的数据永远不可信（NFR-S-004）。
     * 编辑 / 删除接口各自都会重新校验一次。
     *
     * <p><b>⭐ 未登录时恒为 {@code false}</b>。
     */
    private Boolean isAuthor;

    /** 定时销毁时间；{@code null} 表示永久保留 */
    private LocalDateTime destroyAt;

    private LocalDateTime createdAt;

    /**
     * 内嵌的 AI 暖心回复；无回复（或未过审）时为 {@code null}。
     *
     * <p><b>⭐⭐ 只要不为 {@code null}，{@link AiReplyVO#getIsAiGenerated()} 与
     * {@link AiReplyVO#getAiDisclosureText()} 就必然非空</b> ——
     * 前端渲染时**必须**展示标识文案（法定义务，
     * 《互联网信息服务深度合成管理规定》第 17 条）。
     *
     * <p><b>⭐ 为什么内嵌返回而不让前端再发一次请求</b>：
     * 详情页必然要展示 AI 回复，独立接口会多一次往返；
     * 更重要的是 —— <b>把标识和内容放在同一个响应里，"漏标"在接口层就能被发现</b>。
     */
    private AiReplyVO aiReply;
}
