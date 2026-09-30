package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 举报处理状态 —— 对应 {@code report.status}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p>流转：{@code pending → processing → valid / invalid / duplicate}
 *
 * <p><b>为什么要区分 valid / invalid / duplicate</b>：
 * <ul>
 *   <li>{@link #VALID} —— 举报成立，被举报内容已处置</li>
 *   <li>{@link #INVALID} —— 举报不成立，内容正常</li>
 *   <li>{@link #DUPLICATE} —— 重复举报（同一内容已被他人举报且已处理）</li>
 * </ul>
 * 三者对举报人的反馈文案不同。若无脑统一成"已处理"，用户会认为平台在和稀泥。
 */
@Getter
public enum ReportStatus {

    /** 待处理 */
    PENDING("pending", "待处理"),

    /** 处理中（审核员已领取） */
    PROCESSING("processing", "处理中"),

    /** 举报成立 */
    VALID("valid", "举报成立"),

    /** 举报不成立 */
    INVALID("invalid", "举报不成立"),

    /** 重复举报 */
    DUPLICATE("duplicate", "重复举报");

    private final String code;
    private final String label;

    ReportStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 是否已终结（终态不可再变更） */
    public boolean isTerminal() {
        return this == VALID || this == INVALID || this == DUPLICATE;
    }

    public static ReportStatus fromCode(String code) {
        for (ReportStatus v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
