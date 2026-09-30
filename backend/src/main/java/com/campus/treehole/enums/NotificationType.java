package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 通知类型 —— 对应 {@code notification.type}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>⭐⭐ 通知的两条隐私约束（写通知文案时必须遵守）</b>：
 * <ol>
 *   <li><b>不得暴露对方身份</b> —— 写"有人回复了你的树洞"，
 *       而不是"今晚的橘猫回复了你"。连匿名昵称都不给最稳妥，
 *       因为昵称 + 时间序列仍可关联出"谁在什么时候活跃"。</li>
 *   <li><b>点赞必须聚合</b> —— 5 人点赞只发 1 条"5 人赞了你的树洞"（{@link #LIKE}）。
 *       否则用户能通过通知的时间与数量推断出活跃用户的在线规律。</li>
 * </ol>
 *
 * <p><b>⚠️ {@link #AUDIT} 与 {@link #SYSTEM} 不可关闭</b>：
 * 审核结果通知是"处置必须告知"的合规要求（FR-AUDIT-006），
 * 用户设置里的通知偏好开关对这两类无效。
 */
@Getter
public enum NotificationType {

    /** 有人评论了我的帖子 */
    COMMENT("comment", "评论"),

    /** 有人回复了我的评论 */
    REPLY("reply", "回复"),

    /** ⭐ 点赞（必须聚合展示："N 人赞了你的树洞"） */
    LIKE("like", "点赞"),

    /** 收藏 */
    FAVORITE("favorite", "收藏"),

    /** ⭐ 审核结果（不可关闭 —— 处置必须告知） */
    AUDIT("audit", "审核结果"),

    /** 举报处理结果 */
    REPORT("report", "举报处理"),

    /** 系统公告 */
    SYSTEM("system", "系统通知");

    private final String code;
    private final String label;

    NotificationType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /**
     * 是否允许用户关闭 —— 审核结果不可关闭（合规要求）。
     *
     * <p>{@code UserService.updatePrivacy} 校验通知偏好时必须调本方法，
     * 传 {@code false} 也要按 {@code true} 处理。
     */
    public boolean isUserDisableable() {
        return this != AUDIT;
    }

    public static NotificationType fromCode(String code) {
        for (NotificationType v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
