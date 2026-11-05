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
}
