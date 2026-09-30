package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 审核处置结果 —— 对应 {@code audit_task.result}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>四档处置的语义（《接口文档.md》3.8.3）</b>：
 * <table border="1">
 *   <caption>处置结果</caption>
 *   <tr><th>结果</th><th>对内容</th><th>对账号</th><th>适用场景</th></tr>
 *   <tr><td>{@link #PASS}</td><td>恢复正常展示</td><td>无</td>
 *       <td>误报（敏感词命中但人工判断无问题）</td></tr>
 *   <tr><td>{@link #LIMIT}</td><td>不进公开列表，仅作者可见</td><td>无</td>
 *       <td>擦边内容、轻度不当</td></tr>
 *   <tr><td>{@link #BLOCK}</td><td>屏蔽，作者仍可见</td><td>无</td>
 *       <td>明确违规内容</td></tr>
 *   <tr><td>{@link #BAN}</td><td>屏蔽</td><td><b>封禁账号</b></td>
 *       <td>严重违规或多次违规</td></tr>
 * </table>
 *
 * <p><b>⭐ 无论哪种处置，{@code reason} 都必填且要同步告知作者</b>（FR-AUDIT-006）——
 * 只处置不告知会让用户认为是随机封禁，反而激化矛盾。
 */
@Getter
public enum AuditResult {

    /** 通过：内容无问题，恢复正常展示 */
    PASS("pass", "通过"),

    /** 限流：内容不进公开列表，仅作者可见 */
    LIMIT("limit", "限流"),

    /** 屏蔽：内容对其他用户不可见 */
    BLOCK("block", "屏蔽"),

    /** 封号：屏蔽内容并封禁作者 */
    BAN("ban", "封号");

    private final String code;
    private final String label;

    AuditResult(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 是否需要屏蔽（即非通过）—— 用于统一决定内容状态流转 */
    public boolean requiresBlocking() {
        return this != PASS;
    }

    /** 是否涉及账号处罚 */
    public boolean affectsAccount() {
        return this == BAN;
    }

    public static AuditResult fromCode(String code) {
        for (AuditResult v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
