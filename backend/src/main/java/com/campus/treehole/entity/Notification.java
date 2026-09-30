package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内通知 —— 对应表 {@code notification}（见《数据库设计.md》第二章第 12 节）。
 *
 * <p><b>⭐⭐ 写通知文案时的两条隐私约束</b>：
 * <ol>
 *   <li><b>{@link #content} 不得暴露对方身份</b> —— 写"有人回复了你的树洞"，
 *       而不是"今晚的橘猫回复了你"。连匿名昵称都不给最稳妥：
 *       昵称 + 时间序列仍可关联出"谁在什么时候活跃"。</li>
 *   <li><b>点赞必须聚合</b> —— 5 人点赞只发 1 条"5 人赞了你的树洞"。
 *       否则用户能通过通知的时间与数量推断活跃用户的在线规律。</li>
 * </ol>
 *
 * <p><b>⚠️ 标记已读必须校验归属</b>（{@code WHERE id=? AND user_id=?}）——
 * 只用 {@code id} 更新会造成横向越权：改一下 id 就能把别人的通知标成已读。
 */
@Data
@TableName("notification")
public class Notification {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收人 ID */
    private Long userId;

    /** 类型 —— 见 {@code NotificationType}（comment/reply/like/favorite/audit/report/system） */
    private String type;

    /** 标题 */
    private String title;

    /** 内容（<b>不含任何他人身份信息</b>） */
    private String content;

    /** 跳转目标类型：post / comment */
    private String targetType;

    /** 跳转目标 ID */
    private Long targetId;

    /** 是否已读 */
    private Boolean isRead;

    /** 已读时间 */
    private LocalDateTime readAt;

    private LocalDateTime createdAt;
}
