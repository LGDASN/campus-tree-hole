package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端用户列表项 —— {@code GET /admin/users}（3.11.1）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 手机号在管理端<b>也</b>脱敏（{@code 138****0000}）</h2>
 *
 * <p>很多人会认为"管理员当然能看完整手机号"，本项目<b>刻意不这样做</b>：
 * <ol>
 *   <li>管理员是<b>学生团队成员</b>，不是平台正式员工，<b>没有理由知道其他同学的完整手机号</b></li>
 *   <li>若将来排查问题确需完整号码，应走<b>单独的、有审计的流程</b>
 *       （本项目未实现，但设计上留了这条边界）</li>
 *   <li>需要定位用户时用 {@link #userId} 即可 ——
 *       <b>手机号对中国用户是强身份标识，能不给就不给</b></li>
 * </ol>
 *
 * <h2>⚠️ 本 VO 用专用字段而不是直接返回 {@code User} 实体</h2>
 *
 * <p><b>直接返回实体是最容易泄露敏感字段的写法</b>：
 * {@code User} 里有 {@code passwordHash}、{@code lastLoginAt}、通知偏好等 ——
 * 一旦实体加字段，接口就会自动多返回一个（<b>而没有人会去检查</b>）。
 * 本 VO <b>连"无意义的哈希"都不返回</b>。
 */
@Data
public class UserListItemResponse {

    private Long userId;

    /**
     * **脱敏后**的手机号（如 {@code 138****0000}）。
     *
     * <p>⚠️ 字段名保留 {@code phone} 以便前端复用，但值<b>永远是脱敏形式</b>。
     */
    private String phone;

    private String school;

    /** {@code user} / {@code auditor} / {@code admin} */
    private String role;

    /** {@code normal} / {@code muted} / {@code limited} / {@code banned} */
    private String status;

    /** 解禁时间（仅 muted / banned 时有值） */
    private LocalDateTime banUntil;

    /** 处罚原因（用户可见的那句话，不含审核员内部备注） */
    private String banReason;

    /** 发帖数（聚合统计，用于判断活跃度） */
    private Long postCount;

    /**
     * 累计违规次数。
     *
     * <p><b>⭐ 与审核端一致：给聚合统计，不给内容细节</b> ——
     * 管理端判断"是否累犯"需要这个数字，但不需要看具体哪几条内容。
     */
    private Long violationCount;

    private LocalDateTime createdAt;
}
