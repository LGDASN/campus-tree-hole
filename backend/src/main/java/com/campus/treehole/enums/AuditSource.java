package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 审核任务来源 —— 对应 {@code audit_task.source}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>⭐ 三个来源的合并规则（《数据库设计.md》第二章第 8 节）</b>：
 * 唯一索引 {@code uk_target_source(target_type, target_id, source)} 保证
 * "同一内容 + 同一来源"只有一个任务。
 *
 * <p>因此 5 个人举报同一帖子时，<b>不会产生 5 个任务</b> ——
 * 靠的是插入时唯一索引冲突，而不是"先 SELECT 查有没有、没有就 INSERT"
 * （后者在并发下必然产生重复任务）。
 */
@Getter
public enum AuditSource {

    /** 敏感词命中（同步，发帖时立即产生） */
    WORD("word", "敏感词命中"),

    /** 用户举报（异步累积，达阈值升级优先级） */
    REPORT("report", "用户举报"),

    /** AI 识别（异步，风险分 ≥ 阈值时产生） */
    AI("ai", "AI识别");

    private final String code;
    private final String label;

    AuditSource(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static AuditSource fromCode(String code) {
        for (AuditSource v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
