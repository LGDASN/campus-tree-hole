package com.campus.treehole.dto.response;

import lombok.Data;

import java.util.List;

/**
 * 词条匹配测试响应 —— 对应 {@code POST /words/test}（3.9.5）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 本接口的核心价值：把「不可见的检测过程」摊开给管理员</h2>
 *
 * <p>词库的效果取决于「归一化 + 自动机 + 拼音」三者协同，而这些步骤平时<b>完全不可见</b>。
 * 管理员改完词库只能"发一条真帖子试试"—— 既慢，又<b>看不到为什么</b>。
 *
 * <hr>
 *
 * <h2>⭐ 与《接口文档.md》3.9.5 的两处字段补充（都是为了让"为什么命中"可解释）</h2>
 *
 * <table border="1">
 *   <caption>补充字段</caption>
 *   <tr><th>字段</th><th>为什么必须有</th></tr>
 *   <tr>
 *     <td>{@link MatchItem#matchType}</td>
 *     <td>没有它，管理员分不清
 *         <b>字面命中</b>（{@code contains / exact / regex}）与
 *         <b>拼音变体命中</b>（{@code pinyin}）。而这两者的处置规则<b>完全不同</b>：
 *         拼音命中的动作被限制在人工复核以内（谐音只记 {@code log}）。
 *         若只看到"命中了、动作是 log"，管理员会以为<b>词条配错了</b>，
 *         实际是"拼音命中被降级了"</td>
 *   </tr>
 *   <tr>
 *     <td>{@link #wordVersion}</td>
 *     <td>回答「<b>这次测试用的是哪一版词库</b>」。管理员刚加完词就测试却没命中时，
 *         第一个要排除的就是"内存词库还没被替换"——
 *         直接看版本号即可，不必重启服务去猜</td>
 *   </tr>
 * </table>
 */
@Data
public class WordTestResponse {

    /**
     * **归一化后的文本** —— 本接口最有价值的一个字段。
     *
     * <p><b>⭐⭐ 为什么必须返回它</b>：变体归一化会把文本改写
     * （全角转半角、去间隔符、转小写、拼音化）。管理员<b>只有看到归一化后的文本，
     * 才能理解"为什么这个词被命中了"</b>。
     *
     * <p><b>典型场景</b>：管理员输入「傻*逼」却命中了词条「傻逼」，
     * 会觉得"我测的文本里明明没有这个词"。
     * 而 {@code normalizedText} 会显示「傻逼」——
     * 他立刻明白是<b>间隔符被去掉了</b>。
     *
     * <p><b>⚠️ 注意它可能与输入长度不同</b>：归一化会删除间隔符。
     * 因此 {@link MatchItem#start} / {@link MatchItem#end} 都是
     * <b>归一化文本</b>中的下标，<b>不是输入文本的下标</b>。
     */
    private String normalizedText;

    /** 是否命中任何词条 */
    private Boolean matched;

    /**
     * 最终动作：所有命中里最严重的那一档（{@code reject > intercept > replace > log}）。
     *
     * <p>{@code null} 表示<b>无命中</b> —— 与 {@code log} 不同：
     * {@code log} 是"命中了但只记录"，{@code null} 是"什么都没命中"。
     */
    private String finalAction;

    /**
     * 检测耗时（毫秒）。
     *
     * <p><b>⭐ 顺带测性能</b>：文档要求它让管理员直观看到检测耗时
     * （正常应在 50ms 内），同时也是性能对比实验（T-WORD-008）的现成入口。
     *
     * <p><b>⚠️ 可能为 {@code 0}</b>：表示耗时不足 1ms（本项目自动机在常规词库下
     * 确实是亚毫秒级）。<b>显示 0 是诚实的</b>，不该为了"好看"虚报成 1。
     */
    private Long costMs;

    /**
     * 本次测试使用的词库版本号（{@code 词条数:最大更新时间epochMilli}）。
     *
     * <p>见类注释：用于排除"内存词库还没替换"这一可能原因。
     */
    private String wordVersion;

    /** 全部命中（按命中在文本中的出现顺序；拼音命中排在最后且无位置） */
    private List<MatchItem> matches;

    /**
     * 单条命中。
     */
    @Data
    public static class MatchItem {

        /**
         * 命中的**词条原文**（词库里的形式）。
         *
         * <p>⚠️ 它不一定是文本里出现的样子 —— 文本里实际匹配到的片段见
         * {@link #matchedForm}。
         */
        private String word;

        /**
         * 匹配方式：{@code contains} / {@code exact} / {@code regex} / {@code pinyin}。
         *
         * <p>见类注释：字面命中与拼音变体命中的处置规则不同，必须能区分。
         */
        private String matchType;

        private String category;

        /** 该条命中自身的动作（未必等于 {@link #getFinalAction}） */
        private String action;

        /**
         * 命中在**归一化文本**中的起始下标（含）。拼音命中恒为 {@code -1}。
         *
         * <p><b>⚠️ 拼音命中为 {@code -1} 是刻意的</b>：
         * 拼音命中的位置在拼音串上，与原文下标无对应关系 ——
         * 给它一个"看起来能用"的位置会让调用方误以为可以据此定位/替换。
         */
        private Integer start;

        /** 命中在归一化文本中的结束下标（不含）。拼音命中恒为 {@code -1} */
        private Integer end;

        /**
         * 文本中**实际命中的片段**。
         *
         * <p><b>⭐⭐ 它与 {@link #word} 的区别正是归一化的价值所在</b>：
         * 词条「傻逼」+ 输入「傻*逼」→ {@code word = 傻逼}、
         * {@code matchedForm = 傻逼}（归一化后的形态），
         * 管理员据此立刻明白"间隔符被去掉了"。
         *
         * <p><b>⚠️ 拼音命中时它是该词条的紧凑拼音</b>（如 {@code jiaweixin}），
         * 说明"是以拼音形式命中的"；字面命中时才是文本片段。
         */
        private String matchedForm;
    }
}
