package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Notification;

/**
 * 站内通知 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 标记已读必须带 {@code user_id} 条件（防横向越权）</b>：
 * <pre>{@code
 * int rows = notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
 *         .eq(Notification::getId, id)
 *         .eq(Notification::getUserId, currentUserId)     // ⭐ 不能漏
 *         .set(Notification::getIsRead, true)
 *         .set(Notification::getReadAt, LocalDateTime.now()));
 * if (rows == 0) {
 *     throw new BizException(ErrorCode.NOT_FOUND);        // 不是自己的通知
 * }
 * }</pre>
 * 只用 {@code id} 更新会让攻击者改一下 id 就把别人的通知标成已读。
 * <b>这是最典型的横向越权漏洞</b>，安全自查清单（阶段六）必查项。
 *
 * <p><b>⭐ "全部已读"用一条 UPDATE，不许循环单条</b>：
 * <pre>{@code
 * notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
 *         .eq(Notification::getUserId, currentUserId)
 *         .eq(Notification::getIsRead, false)
 *         .set(Notification::getIsRead, true)
 *         .set(Notification::getReadAt, LocalDateTime.now()));
 * }</pre>
 * 循环处理 100 条未读就是 100 次数据库往返。
 *
 * <p><b>⚠️ 写入通知时的文案约束</b>：内容不得暴露对方身份，
 * 点赞类通知必须聚合（"5 人赞了你的树洞"而非 5 条独立通知）。
 */
public interface NotificationMapper extends BaseMapper<Notification> {
}
