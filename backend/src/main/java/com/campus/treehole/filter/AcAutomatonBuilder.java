package com.campus.treehole.filter;

import com.campus.treehole.entity.SensitiveWord;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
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
        // ⭐ 拼音变体：键 = 词条的紧凑拼音，值 = 词条原文（报告与去重用）
        List<AcAutomaton.WordEntry> pinyinEntries = new ArrayList<>();
        Map<String, String> pinyinKeyToWord = new HashMap<>();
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
                    default -> {
                        containsEntries.add(new AcAutomaton.WordEntry(
                                normalizedWord, w.getCategory(), w.getAction()));
                        // ⭐ 同时登记它的拼音形式（拼音变体检测，见 addPinyinEntry）
                        addPinyinEntry(normalizedWord, w, pinyinEntries, pinyinKeyToWord);
                    }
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
                skipped,
                new AcAutomaton(pinyinEntries),
                pinyinKeyToWord);

        log.info("敏感词上下文已构建：version={}, contains={}, exact={}, regex={}, 拼音={}, 跳过={}",
                version, containsEntries.size(), exactEntries.size(), regexEntries.size(),
                pinyinEntries.size(), skipped);

        if (skipped > 0) {
            // ⚠️ 跳过意味着"词库里有、但检测不生效" —— 治理场景里必须让运维看到
            log.warn("⚠️ 有 {} 条词条未被加载（空白词或非法正则），它们**不会参与检测**。"
                    + "请检查 sensitive_word 表", skipped);
        }
        return ctx;
    }

    /**
     * 把一条词条的**紧凑拼音形式**登记进拼音自动机（拼音变体检测）。
     *
     * <p><b>⭐⭐ 为什么必须在构建期做，而不是匹配时现算</b>
     *
     * <p>拼音转换是逐字的哈希查找，单条不算贵；但词库有上千条时，
     * <b>每次检测都把整库转一遍拼音</b>就等于把自动机的 O(文本长度) 优势全部还回去。
     * 构建期算一次、之后只查自动机 —— 与"失败指针预先构建"是同一个思路。
     *
     * <p><b>⭐ 哪些词条会被登记（三条准入规则，都是为了压制误伤）</b>
     * <ol>
     *   <li><b>必须含汉字</b>：{@code abc} 这类纯字母词条的"拼音"就是它自己，
     *       登记进拼音自动机后，只要文本里出现 {@code abc} 就会同时命中字面路径与拼音路径 ——
     *       <b>纯重复，没有意义</b></li>
     *   <li><b>拼音长度 ≥ 4</b>：单字词（如「狗」{@code gou}）的拼音太短，
     *       与正常英文单词、其它词的拼音片段碰撞概率高（{@code gou} / {@code go} + {@code u}）</li>
     *   <li><b>拼音与原文不同</b>：若词条本身就是拼音形态（{@code jiaweixin}），
     *       字面路径已经能匹配，无需再走拼音路径</li>
     * </ol>
     *
     * <p><b>⚠️ 字表覆盖有限（约 180 字）</b>：未收录的汉字在拼音串里保持原样，
     * 因此该词的拼音形式会"夹着汉字"，实际很难与文本的拼音串对上 ——
     * 表现为<b>该词的拼音变体检测失效</b>（不漏报、但漏检）。
     * 这是本项目<b>有意接受的范围</b>（《开发流程文档.md》5.3：拼音只做字表覆盖范围内的），
     * 扩大字表即可提升覆盖，不需要改逻辑。
     */
    private static void addPinyinEntry(String normalizedWord,
                                       SensitiveWord source,
                                       List<AcAutomaton.WordEntry> pinyinEntries,
                                       Map<String, String> pinyinKeyToWord) {
        // 规则 ①：**词条原文**必须含汉字。纯字母/符号词条（abc）的「拼音」就是它自己，
        //        登记进拼音自动机只会与字面路径重复命中。
        //        ⚠️ 判据必须看**原文**、不能看拼音串 —— 拼音串转换后天然不含汉字，
        //        用它判断会让所有词条都被跳过（本方法第一版就栽在这里：日志里「拼音=0」）。
        if (!containsChinese(normalizedWord)) {
            return;
        }

        String compactPinyin = PinyinConverter.toCompactPinyin(normalizedWord);

        // 规则 ②：拼音串里若仍残留汉字，说明字表没覆盖全 —— 这个键几乎不可能被匹配到，
        //        登记它只会白占内存。跳过（表现为该词的拼音变体漏检，而非误报）。
        if (containsChinese(compactPinyin)) {
            return;
        }
        // 规则 ③：太短的拼音碰撞概率高（单字词如「狗」→ gou）
        if (compactPinyin.length() < MIN_PINYIN_KEY_LENGTH) {
            return;
        }
        // 规则 ④：拼音与原文相同（词条本身就写成拼音）则无需拼音路径
        if (compactPinyin.equals(normalizedWord)) {
            return;
        }

        pinyinEntries.add(new AcAutomaton.WordEntry(
                compactPinyin, source.getCategory(), source.getAction()));
        pinyinKeyToWord.put(compactPinyin, normalizedWord);
    }

    /** 拼音键的最小长度（低于此值碰撞过多，见 addPinyinEntry 的规则②） */
    private static final int MIN_PINYIN_KEY_LENGTH = 4;

    /** 是否含汉字（用于判断拼音转换是否完全） */
    private static boolean containsChinese(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.UnicodeScript.of(s.charAt(i)) == Character.UnicodeScript.HAN) {
                return true;
            }
        }
        return false;
    }
}
