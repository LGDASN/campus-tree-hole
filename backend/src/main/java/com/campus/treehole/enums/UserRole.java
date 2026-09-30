package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 角色 —— 对应 {@code user.role}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。改动必须**先改文档、再改代码**。
 *
 * <p>权限关系（《接口文档.md》1.5 节三级鉴权注解）：
 * <ul>
 *   <li>{@link #USER} —— 仅能访问 {@code @RequireLogin} 标注的接口</li>
 *   <li>{@link #AUDITOR} —— 可访问 {@code @RequireAuditor} 与 {@code @RequireLogin} 接口</li>
 *   <li>{@link #ADMIN} —— 可访问全部；<b>管理员权限包含审核员权限</b></li>
 * </ul>
 */
@Getter
public enum UserRole {

    /** 普通用户（注册默认值） */
    USER("user", "普通用户"),

    /** 审核员：可处理审核队列，但看不到发帖人真实身份 */
    AUDITOR("auditor", "审核员"),

    /** 管理员：可管理词库、用户、参数与 AI 配置 */
    ADMIN("admin", "管理员");

    /** 存入数据库的字符串值（与前端 stores/dict.js 完全一致） */
    private final String code;

    /** 展示名 */
    private final String label;

    UserRole(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 是否审核员及以上（auditor 或 admin）—— 对应 {@code CurrentUser#isAuditor()} */
    public boolean isAuditorOrAbove() {
        return this == AUDITOR || this == ADMIN;
    }

    /** 按 code 解析；无法识别时返回 null（不抛异常，便于容错历史数据） */
    public static UserRole fromCode(String code) {
        for (UserRole v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
