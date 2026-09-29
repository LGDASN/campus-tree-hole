package com.campus.treehole.security;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前登录用户的上下文快照 —— 由 {@link JwtAuthFilter} 从 token 解析后构建，存入 {@link UserContext}。
 *
 * <p><b>只放鉴权必需的最小字段</b>：userId + role + school。
 * 刻意不放 phone（敏感字段）与 passwordHash —— 登录态在内存中流转，放得越少泄露面越小。
 *
 * <p><b>⚠️ 本对象是"登录当时的快照"</b>：如果用户在登录后被禁言/封禁，
 * 在 token 未过期的 7 天内，这里的 role 仍是旧值。
 * 因此<b>涉及权限判断的写操作，必须在 Service 层重新查库校验账号状态</b>，
 * 不能只信 token 里的快照（见《接口文档.md》3.4.1 的 10007 判定）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CurrentUser {

    /** 用户 ID（对应 user.id） */
    private Long userId;

    /** 角色：user / auditor / admin（与 UserRole 枚举 code 一致） */
    private String role;

    /** 所属学校（内容围墙依据；放进 token 可避免每次发帖都查库取学校） */
    private String school;

    /** 是否管理员 */
    public boolean isAdmin() {
        return "admin".equals(role);
    }

    /** 是否审核员及以上（auditor 或 admin） */
    public boolean isAuditor() {
        return "auditor".equals(role) || "admin".equals(role);
    }
}
