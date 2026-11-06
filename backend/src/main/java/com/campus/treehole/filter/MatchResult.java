package com.campus.treehole.filter;

/**
 * 一次敏感词命中的结果（{@code filter} 包只做文本匹配，不查库、不写库）。
 *
 * @param word      命中的**词条原文**（词库里的形式，不是文本里的变体形式）
 * @param start     命中在**归一化文本**中的起始下标（含）
 * @param end       命中在**归一化文本**中的结束下标（不含）
 * @param matchType 匹配方式：{@code exact} / {@code contains} / {@code regex}
 * @param category  分类（{@code abuse} / {@code porn} / …，见 {@code WordCategory}）
 * @param action    命中动作（{@code log} / {@code replace} / {@code intercept} / {@code reject}）
 */
public record MatchResult(
        String word,
        int start,
        int end,
        String matchType,
        String category,
        String action
) {

    /**
     * 命中长度。
     *
     * <p><b>⚠️ 这是"归一化文本"里的长度，不一定是原文里的长度</b>：
     * 归一化会去掉间隔符（{@code 傻*逼} → {@code 傻逼}），
     * 因此归一化后的命中长度为 2，而它在原文里覆盖 3 个字符。
     * 需要替换原文时不能用本值直接下标定位 —— 见 {@link TextNormalizer} 的映射说明。
     */
    public int length() {
        return end - start;
    }
}
