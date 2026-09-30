package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评论 —— 对应表 {@code comment}（见《数据库设计.md》第二章第 5 节）。
 *
 * <p><b>⭐ 层级约束：最多二级</b>
 * <ul>
 *   <li>{@link #parentId} 为 NULL → 一级评论</li>
 *   <li>{@link #parentId} 指向一级评论 → 二级回复</li>
 *   <li><b>禁止指向二级评论</b> —— 否则会退化成无限嵌套。
 *       服务层必须校验"父评论的 parentId 必须为 NULL"，不能只信前端传参</li>
 * </ul>
 *
 * <p><b>⭐ 匿名身份复用</b>：{@link #anonymousIdentityId} 必须复用该帖子下的身份
 * （即"同一帖内同一用户昵称稳定"），不能每条评论重新随机 ——
 * 否则同一人在一个帖子下每说一句话就换个昵称，对话根本无法进行。
 *
 * <p><b>⚠️ 回复某人时 {@code @} 的是匿名昵称，绝不是真实姓名</b>（BR-071 点名挂人约束）。
 */
@Data
@TableName("comment")
public class Comment {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 帖子 ID（逻辑外键 → post.id） */
    private Long postId;

    /** 父评论 ID（NULL=一级评论；二级评论指向一级评论 ID，<b>不可指向二级</b>） */
    private Long parentId;

    /** ⭐ 评论者匿名身份 ID（复用该贴的匿名身份，与楼主身份互不相同） */
    private Long anonymousIdentityId;

    /** 评论内容（≤1000 字） */
    private String content;

    /** 状态 —— 见 {@code PostStatus}（与 post.status 复用同一套取值） */
    private String status;

    private LocalDateTime createdAt;

    /** 软删除时间（NULL=未删除） */
    @TableLogic(value = "null", delval = "NOW()")
    private LocalDateTime deletedAt;
}
