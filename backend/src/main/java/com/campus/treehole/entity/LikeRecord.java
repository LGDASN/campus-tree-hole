package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 点赞与收藏记录 —— 对应表 {@code like_record}（见《数据库设计.md》第二章第 6 节）。
 *
 * <p><b>⭐⭐ 本实体最容易写错的一点：{@link #userId} 必须是真实用户 ID，
 * 绝不能换成 {@code anonymousIdentityId}。</b>
 *
 * <p>原因：若按匿名身份去重，用户只要重新发一个帖子拿到新的匿名身份，
 * 就能对同一条内容重复点赞 —— <b>热度排序立刻失真，而这是刷赞最省力的路径</b>。
 * 去重靠唯一索引 {@code uk_user_target_type(user_id, target_type, target_id, type)}。
 *
 * <p><b>顺带说明一个答辩可讲的点</b>：用 {@code userId} 去重证明了
 * "匿名不等于无追踪"—— 前台看不到谁点的赞，但系统知道，且能防刷。
 * 匿名保护的是<b>公开可见性</b>，不是"平台也不知道你是谁"。
 *
 * <p><b>⚠️ 计数维护</b>：{@code post.like_count} 等冗余计数必须用数据库原子自增
 * （{@code UPDATE post SET like_count = like_count + 1}），
 * 不许"先查出来 +1 再写回"（并发下会丢计数）。
 */
@Data
@TableName("like_record")
public class LikeRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** ⭐ 真实用户 ID —— 去重键必须是它，不是匿名身份（BR-024） */
    private Long userId;

    /** 目标类型：post 帖子 / comment 评论 */
    private String targetType;

    /** 目标 ID */
    private Long targetId;

    /** 类型：like 点赞 / favorite 收藏 */
    private String type;

    private LocalDateTime createdAt;
}
