package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户账号 —— 对应表 {@code user}（见《数据库设计.md》第二章第 1 节）。
 *
 * <p><b>⭐ 隐私约束（写任何查询与 DTO 时都要记住）</b>：
 * <ul>
 *   <li>{@link #phone} —— <b>任何用户端接口都不得返回原文</b>，管理端也要脱敏（{@code MaskUtil.maskPhone}）。
 *       手机号是"匿名被戳破"的最短路径：一旦泄露，配合校园社交圈几乎必然锁定真人。</li>
 *   <li>{@link #passwordHash} —— 只进不出，绝不出现在任何响应 DTO 中。</li>
 * </ul>
 *
 * <p><b>⚠️ 本实体不得用于审核相关接口</b>：审核端出参必须是
 * {@code AuditPostVO}（只含 anonymousIdentityId 与 displayName），
 * 审核相关 Mapper 禁止 JOIN 本表 —— 否则审核员就能看到发帖人真实身份，
 * 匿名隔离设计失效（答辩会现场抓包验证，见 T-ANON-015）。
 */
@Data
@TableName("user")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** ⭐ 手机号（唯一，登录账号；接口返回时必须脱敏） */
    private String phone;

    /** ⭐ BCrypt 密码哈希（只进不出，绝不返回） */
    private String passwordHash;

    /** 所属学校（内容围墙依据，注册时选择） */
    private String school;

    /** 角色：user / auditor / admin —— 见 {@code UserRole} */
    private String role;

    /** 账号状态：normal / muted / limited / banned —— 见 {@code UserStatus} */
    private String status;

    /** 禁言或封禁到期时间（NULL=未禁；到期由定时任务解除） */
    private LocalDateTime banUntil;

    /** 禁言/封禁原因（告知用户） */
    private String banReason;

    /** 最后登录时间 */
    private LocalDateTime lastLoginAt;

    // ==================== 通知偏好（FR-NOTI-005，接口 3.1.9） ====================

    /**
     * 是否接收点赞通知（{@code 0} 否 / {@code 1} 是）。
     *
     * <p><b>⚠️ 用 {@code Integer} 而不是 {@code Boolean}</b>：数据库是 {@code TINYINT(1)}，
     * 而 {@code Boolean} 在字段为 {@code NULL} 时会被映射成 {@code null} 引发拆箱 NPE。
     * 本表这三列都是 {@code NOT NULL DEFAULT 1}，理论上不会为 NULL，
     * 但用 {@code Integer} 能让"万一为 NULL"时安全降级而不是崩溃。
     */
    private Integer likeNotify;

    /** 是否接收收藏通知（{@code 0} 否 / {@code 1} 是） */
    private Integer favoriteNotify;

    /** 是否接收评论通知（{@code 0} 否 / {@code 1} 是）—— 本项目允许关闭 */
    private Integer commentNotify;

    // ⚠️ 刻意没有 auditNotify 字段：审核类通知恒为开启（FR-NOTI-005），
    //    不落库。见 schema.sql 中 user 表这三列的注释。

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
