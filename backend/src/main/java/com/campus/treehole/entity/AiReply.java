package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 暖心回复实体 —— 对应表 {@code ai_reply}（schema.sql 第 11 张表）。
 *
 * <p><b>⭐ 两个强制标识字段（法定义务，不可省略）：</b>
 * <ul>
 *   <li>{@code isAiGenerated} 恒为 1 —— 标识本内容由 AI 生成，服务层禁止改写为 0</li>
 *   <li>{@code aiDisclosureText} 不可为空 —— 展示用标识文案，任何渲染此内容的接口必须返回</li>
 * </ul>
 *
 * <p>{@code reviewStatus} 默认 pending：AI 回复本身也须过审，通过后才对外展示。
 */
@Data
@TableName("ai_reply")
public class AiReply {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 帖子 ID（逻辑外键 → post.id；uk_post 保证一帖最多一条 AI 回复） */
    private Long postId;

    /** AI 生成的回复内容 */
    private String content;

    /** 服务商标识与版本（如 deepseek/deepseek-flash） */
    private String provider;

    /** ⭐ 恒为 1：标识由 AI 生成 */
    private Boolean isAiGenerated;

    /** ⭐ 展示用标识文案，不可为空 */
    private String aiDisclosureText;

    /** 审核状态：pending 待审 / passed 通过 / rejected 拒绝 */
    private String reviewStatus;

    /** 用户反馈：helpful 有帮助 / useless 无帮助 */
    private String userFeedback;

    /** 创建时间（数据库默认 CURRENT_TIMESTAMP(3)） */
    private LocalDateTime createdAt;
}
