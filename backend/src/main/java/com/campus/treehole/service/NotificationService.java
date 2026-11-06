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
    /**
     * 标记单条通知已读 —— {@code PUT /notifications/{id}/read}（3.7.3）。
     *
     * <p><b>⭐⭐ 必须校验归属</b>：否则用户可以遍历 ID 把别人的通知标为已读 ——
     * 后果虽不严重，但属于越权，且是自动化安全测试的必测项（T-ANON-022）。
     *
     * <p><b>⭐ 幂等</b>：重复标记已读返回成功，不报错
     * （前端可能因为网络重试、或用户连点，报错只会让人困惑）。
     *
     * @param notificationId 通知 ID
     * @param userId         当前用户
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 通知不存在 · {@code 10003} 不属于当前用户
     */
    void markRead(Long notificationId, Long userId);

    /**
     * 全部标记已读 —— {@code PUT /notifications/read-all}（3.7.4）。
     *
     * <p><b>⭐⭐ 必须一条 UPDATE 完成</b>：
     * {@code UPDATE notification SET is_read=1, read_at=NOW(3) WHERE user_id=? AND is_read=0}。
     * <b>不要循环单条更新</b> —— 一个攒了 200 条未读的用户点一次"全部已读"
     * 就是 200 次数据库往返。
     *
     * @param userId 当前用户
     * @return 本次被标记为已读的条数
     */
    int markAllRead(Long userId);
}