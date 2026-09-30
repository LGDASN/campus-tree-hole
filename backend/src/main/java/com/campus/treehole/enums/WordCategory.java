package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 敏感词分类 —— 对应 {@code sensitive_word.category}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>与 {@link ReportReason} 的关系</b>：两者分类名高度重合但<b>不是同一个枚举</b> ——
 * 词库分类用于"机器命中后归类统计"，举报理由用于"用户选择 + 决定优先级"。
 * 例如用户举报理由有 {@code bullying}（霸凌）与 {@code rumor}（谣言），
 * 但词库里没有对应分类（这两类靠语义判断，不是关键词能覆盖的）。
 * <b>不要把两者合并</b>，否则词库管理端会出现无意义的分类选项。
 *
 * <p><b>⚠️ {@link #POLITICS}</b>：真实涉政词库不入 git 仓库，
 * 由运营在管理端维护（见 {@code seed.sql} 的说明）。代码里只保留分类定义。
 */
@Getter
public enum WordCategory {

    /** 涉政 */
    POLITICS("politics", "涉政"),

    /** 色情 */
    PORN("porn", "色情"),

    /** 辱骂 */
    ABUSE("abuse", "辱骂"),

    /** 广告 */
    AD("ad", "广告"),

    /** 隐私 */
    PRIVACY("privacy", "隐私"),

    /** 自伤 —— ⭐命中后走危机干预流程，不对内容做限制 */
    SELF_HARM("self_harm", "自伤"),

    /** 其他 */
    OTHER("other", "其他");

    private final String code;
    private final String label;

    WordCategory(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /**
     * 是否为合规红线分类（涉政 / 色情）。
     *
     * <p>这类词条在管理端编辑时需要更谨慎（误删会导致合规风险），
     * 前端可据此加二次确认。
     */
    public boolean isComplianceRedline() {
        return this == POLITICS || this == PORN;
    }

    public static WordCategory fromCode(String code) {
        for (WordCategory v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
