package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 当前用户信息 —— 对应 {@code GET /user/me}（《接口文档.md》3.1.4）。
 *
 * <p>用于个人中心与顶栏展示：基本资料 + 三类内容计数。
 *
 * <p><b>⭐ 本类最关键的约束：{@link #phone} 必须是脱敏值。</b>
 * 即使是"本人的信息"也脱敏（NFR-S-009）——
 * 脱敏口径统一在 {@code MaskUtil}，<b>前端不做二次处理</b>。
 * 这样只要搜索 `MaskUtil` 就能找到全部脱敏点，避免"某个页面忘了脱敏"这类分散风险。
 *
 * <p><b>⚠️ 本类绝不允许出现 {@code passwordHash}</b>：实体里有该字段，
 * 但绝不能出现在任何出参中。用独立 DTO 而不是直接返回 {@code User} 实体，
 * 就是为了从类型上杜绝这种疏漏。
 */
@Data
public class UserInfoResponse {

    /** 用户 ID */
    private Long userId;

    /** ⭐ 脱敏手机号（如 {@code 138****1234}），**绝不返回原文** */
    private String phone;

    /** 所属学校（决定内容可见范围） */
    private String school;

    /** 角色：user / auditor / admin（见 {@code UserRole}） */
    private String role;

    /** 账号状态：normal / muted / limited / banned（见 {@code UserStatus}） */
    private String status;

    /**
     * 禁言/封禁到期时间（未受限时为 null）。
     *
     * <p>前端据此展示"你将于 X 时间恢复发言" ——
     * 只给原因不给期限，用户会反复回来试，体验很差。
     */
    private LocalDateTime banUntil;

    /** 禁言/封禁原因（未受限时为 null） */
    private String banReason;

    // ==================== 三类计数（个人中心首屏） ====================

    /**
     * 我的树洞数量。
     *
     * <p><b>⭐ 统计口径</b>：必须经 {@code anonymous_identity} 中转
     * （{@code post} 表没有 {@code user_id}），且只统计 {@code post_id IS NOT NULL} 的身份 ——
     * 否则日抛身份（尚未绑定任何帖子）会被误算。
     */
    private Long postCount;

    /** 我的评论数量（评论必然绑定帖子，无需额外过滤） */
    private Long commentCount;

    /** 我的收藏数量（{@code like_record} 中 {@code type = 'favorite'} 的记录数） */
    private Long favoriteCount;

    /** ⭐ 我**收到**的赞总数（我所有帖子 like_count 之和）—— 个人主页"获赞" */
    private Long likeReceived;

    /** ⭐ 我**点出**的赞（like_record 中 type=like 的条数）—— 个人主页"点赞"Tab 的角标 */
    private Long likedCount;

    /** ⭐ 加入时间（个人主页显示"加入 X 天"） */
    private java.time.LocalDateTime joinedAt;

    // ==================== 通知偏好（供"隐私设置"页回显真实值） ====================

    /**
     * 是否接收点赞通知（默认 {@code true}）。
     *
     * <p><b>⭐ 为什么这三个开关放在 {@code /user/me} 里，而不是另开一个
     * {@code GET /user/privacy}</b>：设置页首屏本来就要调 {@code /user/me}
     * （展示资料与三类计数），再开一个接口只是多一次往返；而
     * {@code PUT /user/privacy} 保持"部分更新"语义不动 ——
     * <b>读走 {@code /user/me}、写走 {@code PUT /user/privacy}</b>，
     * 前端不必再维护"本地镜像"，也就不会出现"换设备 / 清缓存后开关显示错"的问题。
     */
    private Boolean likeNotify;

    /** 是否接收收藏通知（默认 {@code true}） */
    private Boolean favoriteNotify;

    /**
     * 是否接收评论通知（默认 {@code true}，可关闭）。
     *
     * <p>⚠️ 审核类通知<b>不在本响应里</b>：它恒为开启，且靠 {@code user} 表
     * "没有 audit_notify 列"从数据模型保证（{@code FR-NOTI-005}）——
     * 前端把该开关渲染为置灰恒开即可，不需要后端回传。
     */
    private Boolean commentNotify;
}
