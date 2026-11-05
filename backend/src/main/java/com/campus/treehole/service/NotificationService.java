package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.NotificationResponse;

/**
 * 通知服务（《接口文档.md》3.7）。
 *
 * <p><b>当前实现范围</b>：通知列表（3.7.1）、未读数量（3.7.2）。
 * 标记已读（3.7.3 / 3.7.4）与通知聚合（任务 11）后续补充。
 *
 * <hr>
 *
 * <h2>⭐⭐ 本模块的隐私约束比其它模块更微妙</h2>
 *
 * <p>通知的天然形态就是"谁对谁做了什么"，因此它<b>最容易泄露身份</b>。
 * 本服务的输出遵守两条：
 * <ol>
 *   <li><b>不含任何对方身份信息</b>（连匿名昵称都不给）</li>
 *   <li><b>点赞/收藏必须聚合</b> —— 否则用户能通过通知的时间与数量推断活跃规律</li>
 * </ol>
 */
public interface NotificationService {

    /**
     * 通知列表 —— {@code GET /notifications}（3.7.1）。
     *
     * @param userId 当前用户（来自登录态）
     * @param type   类型筛选（可空，取值见 {@code NotificationType}）
     * @param cursor 游标（上一页最后一条 {@code notificationId}）
     * @param size   每页条数，默认 10、最大 50
     * @return 游标分页的通知列表（按时间倒序）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 类型非法 / {@code size}、{@code cursor} 非法
     */
    CursorResult<NotificationResponse> listNotifications(Long userId, String type, Long cursor, Integer size);

    /**
     * 未读通知总数 —— {@code GET /notifications/unread-count}（3.7.2）。
     *
     * <p><b>⭐ 为什么单独一个轻量接口</b>：铃铛角标会在<b>每次路由切换</b>时刷新，
     * 若复用列表接口会带来不必要的负载。本方法只做一次 {@code COUNT(*)}，
     * 走 {@code idx_user_read_created} 索引，代价极低。
     *
     * @param userId 当前用户
     * @return 未读数
     */
    long countUnread(Long userId);
    // ==================================================================================
    //  写入侧（通知聚合）—— 阶段五任务 11
    // ==================================================================================

    /**
     * 有人点赞了某条帖子。
     *
     * <p><b>⭐⭐⭐ 必须聚合</b>（《接口文档.md》3.7.1）：5 人点赞只发 1 条
     * 「5 人赞了你的树洞」，<b>不发 5 条</b>。
     *
     * <p><b>为什么这对匿名产品是隐私问题而不是体验问题</b>：
     * 若每条点赞都发一条通知，用户就能通过<b>通知的时间与数量</b>
     * 推断出活跃用户的在线规律 —— 例如"每天晚上 11 点有人刷一遍我的帖子"。
     * <b>这是匿名产品特有的风险：内容匿名了，行为节奏却泄露了。</b>
     *
     * <p><b>⚠️ 不给自己发通知</b>：自己点赞自己的帖子是允许的（数据层不禁止），
     * 但给自己发"有人赞了你"是荒唐的。
     *
     * @param postId  被点赞的帖子
     * @param likerId 点赞者（仅用于判重与排除自己，<b>绝不写入通知内容</b>）
     */
    void notifyLike(Long postId, Long likerId);

    /**
     * 有人收藏了某条帖子（同样聚合）。
     *
     * @param postId     被收藏的帖子
     * @param favoriterId 收藏者
     */
    void notifyFavorite(Long postId, Long favoriterId);

    /**
     * 有人评论了帖子 / 回复了评论。
     *
     * <p><b>⭐ 评论不做聚合</b>：每条评论都是独立事件，
     * 用户需要知道"有新的回复"（否则会漏掉对话）。点赞不同 ——
     * 点赞是"无声的认同"，聚合成一条已经足够。
     *
     * <p><b>⚠️ 文案不含任何身份</b>：写「有人回复了你的树洞」，
     * <b>不是</b>「今晚的橘猫回复了你」。
     *
     * @param postId          帖子 ID
     * @param commentId       新评论 ID
     * @param parentCommentId 父评论 ID（为 null 表示直接评论帖子）
     * @param commenterId     评论者（用于排除"自己回复自己"）
     */
    void notifyComment(Long postId, Long commentId, Long parentCommentId, Long commenterId);
}