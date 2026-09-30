package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 敏感词命中动作 —— 对应 {@code sensitive_word.action}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>⭐⭐ 四档动作的语义与接口返回（BR-010 / BR-016）</b>
 * —— 这是本项目最容易被写错的一处业务逻辑：
 *
 * <table border="1">
 *   <caption>命中动作 → 系统行为</caption>
 *   <tr><th>动作</th><th>帖子状态</th><th>接口返回</th><th>用户提示</th></tr>
 *   <tr><td>{@link #LOG}</td><td>published</td><td>{@code code=0}</td><td>无</td></tr>
 *   <tr><td>{@link #REPLACE}</td><td>published（命中处变 *）</td><td>{@code code=0}</td><td>无</td></tr>
 *   <tr><td>{@link #INTERCEPT}</td><td><b>pending</b></td><td><b>{@code code=0}</b></td>
 *       <td>"内容正在审核，通过后自动发布"</td></tr>
 *   <tr><td>{@link #REJECT}</td><td>不落库</td><td>{@code 10001}</td>
 *       <td>"内容包含违规信息，请修改后重试"</td></tr>
 * </table>
 *
 * <p><b>⚠️ {@link #INTERCEPT} 必须返回成功码 {@code code=0}</b> ——
 * 它的语义是"受理成功、等待审核"，不是失败。
 * 若返回错误码，用户会以为发帖失败而反复重试，产生大量重复待审内容。
 *
 * <p><b>多词命中时的取严重度规则</b>：{@code reject > intercept > replace > log}
 * （见 {@link #getSeverity()}），即一段文本同时命中多个词时，按最严重的动作处理。
 */
@Getter
public enum WordAction {

    /** 仅记录，正常发布（用于观察误伤率的"观察期"词条） */
    LOG("log", "仅记录", 1),

    /** 替换为 *，正常发布 */
    REPLACE("replace", "替换", 2),

    /** 拦截待审：内容进审核队列，状态置 pending */
    INTERCEPT("intercept", "拦截待审", 3),

    /** 直接拒绝：内容不落库，返回 10001 */
    REJECT("reject", "直接拒绝", 4);

    private final String code;
    private final String label;

    /** 严重度：多词命中时取最大值。数值越大越严重 */
    private final int severity;

    WordAction(String code, String label, int severity) {
        this.code = code;
        this.label = label;
        this.severity = severity;
    }

    /** 是否需要拦截（内容不进公开列表） */
    public boolean requiresInterception() {
        return this == INTERCEPT || this == REJECT;
    }

    /** 是否需要对文本做替换处理 */
    public boolean requiresReplacement() {
        return this == REPLACE;
    }

    /** 取两个动作中更严重的一个 —— 多词命中时使用 */
    public static WordAction moreSevere(WordAction a, WordAction b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.severity >= b.severity ? a : b;
    }

    public static WordAction fromCode(String code) {
        for (WordAction v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
