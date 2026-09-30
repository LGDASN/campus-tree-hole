package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 账号状态 —— 对应 {@code user.status}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p>状态流转（管理端处置，见《接口文档.md》3.11.2）：
 * <pre>
 *   normal ──禁言──▶ muted ────到期/解禁──▶ normal
 *   normal ──限流──▶ limited ──到期/解禁──▶ normal
 *   normal ──封禁──▶ banned ───解禁──────▶ normal
 * </pre>
 *
 * <p><b>⚠️ 这里是"登录态快照"问题的关键</b>：{@code CurrentUser} 只携带 role，不带 status。
 * 用户在登录后被禁言，token 未过期的 7 天内仍能通过鉴权，
 * 因此<b>涉及权限判断的写操作（发帖/评论/举报）必须在 Service 层重新查库校验 status</b>
 * （见《接口文档.md》3.4.1 的 10007 判定）。
 */
@Getter
public enum UserStatus {

    /** 正常 */
    NORMAL("normal", "正常"),

    /** 禁言：不能发帖/评论，但仍可浏览与点赞 */
    MUTED("muted", "禁言"),

    /** 限流：内容不进公开列表，仅自己可见 */
    LIMITED("limited", "限流"),

    /** 封禁：无法登录 */
    BANNED("banned", "封禁");

    private final String code;
    private final String label;

    UserStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 是否处于受限状态（限流或封禁）—— 用于列表过滤链的第 ② 层 */
    public boolean isRestricted() {
        return this == LIMITED || this == BANNED;
    }

    public static UserStatus fromCode(String code) {
        for (UserStatus v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
