package com.campus.treehole.filter;

import com.campus.treehole.entity.SensitiveWord;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 从词库构建 {@link WordFilterContext}（《开发流程文档.md》5.3 第 1–3 步）。
 *
 * <p><b>⭐ 按 {@code match_type} 分流，三条路各走各的</b>：
 *
 * <table border="1">
 *   <caption>匹配方式分流</caption>
 *   <tr><th>match_type</th><th>走向</th><th>为什么</th></tr>
 *   <tr><td>{@code contains}</td><td>AC 自动机（子串匹配）</td>
 *       <td>绝大多数词条是这一类，靠 AC 自动机获得 O(n) 性能</td></tr>
 *   <tr><td>{@code exact}</td><td><b>另一个</b> AC 自动机</td>
 *       <td>语义是"整段文本恰好等于词条"。<b>与 contains 混在同一个自动机里就分不清了</b> ——
 *           同一个词可能在一种场景是 exact、另一种场景是 contains</td></tr>
 *   <tr><td>{@code regex}</td><td>预编译的 {@link Pattern} 列表</td>
 *       <td>正则无法用自动机表达（需要回溯），只能单独匹配</td></tr>
 * </table>
 *
 * <p><b>⭐⭐ 非法正则必须在这里被挡住，而不是放它进上下文</b>：
 * 一个非法正则会抛 {@link PatternSyntaxException}。
 * 若"加载词库"时不捕获，<b>整个词库加载会失败 → 全站检测瘫痪</b>。
 * 本类的做法是<b>跳过并告警</b>，让其余词条照常工作；
 * 同时接口层（3.9.2）在写入前就 {@code Pattern.compile()} 试编译。
 * <b>两道防线共同保证"一个坏词条不能拖垮全站"。</b>
 */
@Slf4j
public final class AcAutomatonBuilder {

    private AcAutomatonBuilder() {
    }

    /**
     * 构建上下文快照。
     *
     * @param words   已启用的词条（{@code enabled = 1}）
     * @param version 词库版本号，用于热更新比对
     */
    public static WordFilterContext build(List<SensitiveWord> words, String version) {
        List<AcAutomaton.WordEntry> containsEntries = new ArrayList<>();
        List<AcAutomaton.WordEntry> exactEntries = new ArrayList<>();
        List<WordFilterContext.RegexEntry> regexEntries = new ArrayList<>();
        int skipped = 0;

        if (words != null) {
            for (SensitiveWord w : words) {
                if (w == null || w.getWord() == null || w.getWord().isBlank()) {
                    skipped++;
                    continue;
                }

                // ⭐ 词条也要归一化后再入自动机：
                //    用户文本会归一化，若词条不归一化，两边就永远对不上 ——
                //    词库里的「加微信」将无法命中用户写的「加 微 信」
                TextNormalizer.Normalized n = TextNormalizer.normalize(w.getWord());
                String normalizedWord = n.normalized();
                if (normalizedWord.isEmpty()) {
                    skipped++;
                    continue;
                }

                String type = w.getMatchType() == null ? "contains" : w.getMatchType().trim();
                switch (type) {
                    case "exact" -> exactEntries.add(new AcAutomaton.WordEntry(
                            normalizedWord, w.getCategory(), w.getAction()));
                    case "regex" -> {
                        // ⭐ 预编译 + 容错：坏正则只跳过自己，不影响其余词条
                        try {
                            regexEntries.add(new WordFilterContext.RegexEntry(
                                    w.getId(),
                                    Pattern.compile(w.getWord(), Pattern.CASE_INSENSITIVE),
                                    w.getWord(), w.getCategory(), w.getAction()));
                        } catch (PatternSyntaxException e) {
                            skipped++;
                            log.error("⭐ 词库中存在非法正则，已跳过该词条（不影响其余词条）："
                                            + "id={}, word={}, 原因={}",
                                    w.getId(), w.getWord(), e.getDescription());
                        }
                    }
                    default -> containsEntries.add(new AcAutomaton.WordEntry(
                            normalizedWord, w.getCategory(), w.getAction()));
                }
            }
        }

        // ⭐⭐ 词条列表与跳过数**一并放进快照**（阶段四任务 3 的核心约束）：
        //    "当前生效词库"的展示必须与实际用于匹配的自动机是**同一份数据**，
        //    否则会出现"后台显示有某词、但检测不生效"的排查噩梦。
        //    它们与自动机同属一个不可变快照，因此**结构上不可能不一致**。
        WordFilterContext ctx = new WordFilterContext(
                version,
                new AcAutomaton(containsEntries),
                new AcAutomaton(exactEntries),
                regexEntries,
                words,
                skipped);

        log.info("敏感词上下文已构建：version={}, contains={}, exact={}, regex={}, 跳过={}",
                version, containsEntries.size(), exactEntries.size(), regexEntries.size(), skipped);

        if (skipped > 0) {
            // ⚠️ 跳过意味着"词库里有、但检测不生效" —— 治理场景里必须让运维看到
            log.warn("⚠️ 有 {} 条词条未被加载（空白词或非法正则），它们**不会参与检测**。"
                    + "请检查 sensitive_word 表", skipped);
        }
        return ctx;
    }
}
