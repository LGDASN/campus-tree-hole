package com.campus.treehole.filter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⭐⭐ AC 自动机验证 —— 本项目最需要测试兜住的一块（《开发流程文档.md》5.3）。
 *
 * <p><b>⭐⭐ 为什么这个测试类是"必须有"而不是"最好有"</b>：
 * <b>失败指针写错不会抛异常，只会静默漏匹配。</b>
 * 表现为"某些词在特定上下文里检不出来"——
 * 测试若不专门构造那种上下文就会全绿；上线后才发现漏检。
 * <b>这是最危险的一类 bug：它让所有测试通过，却让机制失效。</b>
 *
 * <p>因此本类做三件事：
 * <ol>
 *   <li><b>直接断言失败指针的指向</b>（{@code failTargetOf}）——
 *       不只验证"有没有命中"，而是验证"指针指向了正确的最长真后缀"</li>
 *   <li><b>暴力对照</b>：用朴素 {@code String.indexOf} 枚举所有出现位置，
 *       与自动机的命中集合<b>逐项比对</b>。这是最强的正确性证据 ——
 *       它不依赖"我想到了哪些用例"，而是穷举验证</li>
 *   <li>边界：空词库、单字词、互为后缀、重复词条、长文本</li>
 * </ol>
 */
class AcAutomatonTest {

    private static AcAutomaton.WordEntry e(String word) {
        return new AcAutomaton.WordEntry(word, "other", "log");
    }

    /** 把命中结果转成"词条@位置"集合，便于与暴力版本比对 */
    private static Set<String> hitSet(List<MatchResult> hits) {
        Set<String> s = new HashSet<>();
        for (MatchResult h : hits) {
            s.add(h.word() + "@" + h.start());
        }
        return s;
    }

    /**
     * 朴素暴力：枚举每个词条在文本中所有出现位置。
     *
     * <p>这是 AC 自动机的**对照组**，也是本测试最强的正确性证据 ——
     * 它逻辑简单到几乎不可能写错，因此可以与自动机的输出逐项比对。
     */
    private static Set<String> bruteForce(String text, List<String> words) {
        Set<String> s = new HashSet<>();
        for (String w : words) {
            if (w.isEmpty()) {
                continue;
            }
            int idx = text.indexOf(w);
            while (idx >= 0) {
                s.add(w + "@" + idx);
                idx = text.indexOf(w, idx + 1);
            }
        }
        return s;
    }

    // ==================================================================================
    //  ⭐⭐ 失败指针的正确性（本类最重要的用例）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 失败指针指向最长真后缀（逐个人工核对）")
    void failPointerPointsToLongestProperSuffix() {
        // 经典教学用例：{a, ab, bab, bc, bca, c, caa}
        //
        // ⚠️⚠️ 本用例是**刻意保留的教训**：最初我按直觉写了 4 条断言，
        //      结果错了 2 条 —— 都是我漏看了"某个真后缀其实在 Trie 里"：
        //        · 「ab」→ 我写了根，实际是「b」（因为 bab/bc/bca 都以 b 开头）
        //        · 「bca」→ 我写了「a」，实际是「ca」（因为词条 caa 以 ca 开头）
        //      而同一份实现通过了 100 轮随机暴力对照。
        //      **结论：手工推导失败指针极易出错，正确性必须靠穷举验证（见下一个用例）。**
        //      本用例保留下来是为了把这两处"人类直觉的陷阱"钉在代码里。
        AcAutomaton ac = new AcAutomaton(List.of(
                e("a"), e("ab"), e("bab"), e("bc"), e("bca"), e("c"), e("caa")));

        // 「ab」的最长真后缀「b」虽是词条前缀（bab/bc/bca 都以 b 开头）→ 指向「b」
        assertEquals("b", ac.failTargetOf("ab"),
                "「ab」的失败指针应指向「b」（它在 Trie 中，是 bab/bc/bca 的前缀）");

        // 「bab」的真后缀「ab」在 Trie 中 → 指向「ab」
        assertEquals("ab", ac.failTargetOf("bab"),
                "⭐「bab」的最长真后缀「ab」在 Trie 中 → 失败指针必须指向它。"
                        + "若指向根，则文本「bab」里的「ab」会被漏掉");

        // 「bca」的真后缀「ca」在 Trie 中（词条 caa 以 ca 开头）→ 指向「ca」
        assertEquals("ca", ac.failTargetOf("bca"),
                "⭐「bca」的最长真后缀「ca」在 Trie 中（caa 的前缀）→ 失败指针必须指向「ca」，"
                        + "而不是更短的「a」");

        // 「caa」的真后缀「aa」不在 Trie，「a」在 → 指向「a」
        assertEquals("a", ac.failTargetOf("caa"),
                "「caa」的失败指针应指向「a」（「aa」不在 Trie）");

        // 根的直接子节点的失败指针必须指向根
        assertEquals("", ac.failTargetOf("a"), "根的直接子节点失败指针应指向根");
        assertEquals("", ac.failTargetOf("b"), "根的直接子节点失败指针应指向根");
        assertEquals("", ac.failTargetOf("c"), "根的直接子节点失败指针应指向根");

        System.out.println("[ac] ✅ 失败指针核对通过（ab→'b'、bab→'ab'、bca→'ca'、caa→'a'）");
    }

    @Test
    @DisplayName("⭐⭐ 失败指针系统性验证：对每个 Trie 节点用暴力法算出正确答案并比对")
    void failPointersVerifiedExhaustively() {
        // ⭐⭐ 这是本类最有说服力的用例。
        //    手工推导失败指针错得离谱（见上一个用例的注释），因此改为：
        //      对 Trie 中的**每一个**节点（即每一个词条前缀），
        //      用最简单的暴力法算出它的"最长真后缀且是某词条前缀"，
        //      再与自动机实际设置的失败指针比对。
        //    暴力法逻辑简单到不可能写错，因此这个比对是穷举且可信的。
        List<String> words = List.of("a", "ab", "bab", "bc", "bca", "c", "caa");
        AcAutomaton ac = new AcAutomaton(words.stream().map(AcAutomatonTest::e).toList());

        // 枚举所有"词条前缀"（Trie 中的每个节点都对应一个前缀）
        Set<String> prefixes = new HashSet<>();
        for (String w : words) {
            for (int i = 1; i <= w.length(); i++) {
                prefixes.add(w.substring(0, i));
            }
        }

        int checked = 0;
        for (String prefix : prefixes) {
            // 暴力求该前缀的"最长真后缀且它也是某个词条前缀"
            String expected = "";
            for (int cut = 1; cut < prefix.length(); cut++) {
                String suffix = prefix.substring(cut);
                if (prefixes.contains(suffix)) {
                    expected = suffix;
                    break;   // 从最长开始找，第一个命中的就是最长的
                }
            }
            String actual = ac.failTargetOf(prefix);
            assertEquals(expected, actual,
                    "⭐ 前缀「" + prefix + "」的失败指针不符：暴力法算出应为「" + expected
                            + "」，实际为「" + actual + "」");
            checked++;
        }

        assertEquals(prefixes.size(), checked, "应逐个检查所有前缀节点");
        assertTrue(checked >= 10, "本词库应至少有 10 个前缀节点，实际 " + checked);

        System.out.println("[ac] ✅ 失败指针系统性验证通过：穷举 " + checked
                + " 个前缀节点，全部与暴力法一致");
    }

    @Test
    @DisplayName("⭐⭐ 失败指针保证「文本中段的词」也能命中（最容易漏的场景）")
    void failPointerEnablesMidTextMatch() {
        // she / he / his / hers 是 AC 自动机的经典用例
        AcAutomaton ac = new AcAutomaton(List.of(e("she"), e("he"), e("his"), e("hers")));

        Set<String> hits = hitSet(ac.match("ushers"));

        assertTrue(hits.contains("she@1"),
                "⭐「ushers」中的「she」必须命中 —— 它跨越了「ush」与「ers」的边界，"
                        + "只有失败指针正确时才能检出。实际命中：" + hits);
        assertTrue(hits.contains("he@2"),
                "⭐「ushers」中的「he」必须命中（它是「she」的后缀，靠 outputs 合并）。"
                        + "实际命中：" + hits);

        System.out.println("[ac] ✅ 中段词命中：ushers → " + hits);
    }

    @Test
    @DisplayName("⭐⭐ 后缀词条必须被检出（outputs 合并的核心作用）")
    void suffixWordsAreMerged() {
        // "她" 是 "她妈" 的后缀。走到 "她妈" 的终点节点时，
        // 若不合并 fail 节点的 outputs，就会漏掉 "她"
        AcAutomaton ac = new AcAutomaton(List.of(e("她"), e("她妈")));

        Set<String> hits = hitSet(ac.match("她妈"));
        assertTrue(hits.contains("她妈@0"), "应命中「她妈」，实际：" + hits);
        assertTrue(hits.contains("她@0"),
                "⭐⭐ 应同时命中「她」—— 它是「她妈」的后缀。"
                        + "这条要是失败，说明失败指针的 outputs 没有合并："
                        + "现实中表现为『加了长词之后，短词就检不出来了』。实际：" + hits);

        AcAutomaton ac2 = new AcAutomaton(List.of(e("妈"), e("妈妈")));
        Set<String> hits2 = hitSet(ac2.match("妈妈"));
        assertTrue(hits2.contains("妈妈@0"), "应命中「妈妈」，实际：" + hits2);
        assertTrue(hits2.contains("妈@0") && hits2.contains("妈@1"),
                "⭐「妈妈」中应命中两处「妈」（位置 0 与 1），实际：" + hits2);

        System.out.println("[ac] ✅ 后缀词条检出：她妈 → " + hits + "；妈妈 → " + hits2);
    }

    @Test
    @DisplayName("⭐⭐ 失败指针链：多层后缀都要能检出")
    void multiLevelSuffixChain() {
        // a / ba / cba / dcba —— 层层互为后缀
        AcAutomaton ac = new AcAutomaton(List.of(e("a"), e("ba"), e("cba"), e("dcba")));

        Set<String> hits = hitSet(ac.match("dcba"));

        assertTrue(hits.contains("dcba@0"), "应命中「dcba」，实际：" + hits);
        assertTrue(hits.contains("cba@1"), "应命中「cba」（dcba 的后缀），实际：" + hits);
        assertTrue(hits.contains("ba@2"), "应命中「ba」，实际：" + hits);
        assertTrue(hits.contains("a@3"), "应命中「a」，实际：" + hits);

        System.out.println("[ac] ✅ 多层后缀链全部检出：dcba → " + hits);
    }

    // ==================================================================================
    //  ⭐⭐ 暴力对照（穷举验证，不依赖"我想到了哪些用例"）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 与朴素暴力枚举逐项比对（多种文本 × 词库组合）")
    void matchesBruteForceOnManyCombinations() {
        List<String> words = List.of("傻子", "废物", "加微信", "微信", "信", "abc", "ab", "bc", "c");
        AcAutomaton ac = new AcAutomaton(words.stream().map(AcAutomatonTest::e).toList());

        String[] texts = {
                "傻子真是个废物",
                "加微信abc",
                "微信微信微信",
                "abcabc",
                "ab",
                "c",
                "完全没有命中内容",
                "傻",          // 只有前缀，不应命中
                "傻x子",       // 被隔开，原始文本上不应命中"傻子"
                "abcab",       // 重叠匹配
                "aaaaaaaaaa",
                "信信信信信",
        };

        for (String text : texts) {
            Set<String> actual = hitSet(ac.match(text));
            Set<String> expected = bruteForce(text, words);
            assertEquals(expected, actual,
                    "⭐ 与暴力枚举不一致！text=[" + text + "]\n"
                            + "  自动机=" + actual + "\n  暴力法=" + expected);
        }

        System.out.println("[ac] ✅ 暴力对照通过：" + texts.length + " 段文本 × " + words.size()
                + " 词条，命中集合完全一致");
    }

    @Test
    @DisplayName("⭐⭐ 随机文本 × 随机词库 暴力对照（100 轮，固定种子）")
    void matchesBruteForceOnRandomData() {
        // 用固定种子保证可复现 —— 随机失败最难排查，必须能重跑出同一条用例
        java.util.Random rnd = new java.util.Random(20261009L);
        String alphabet = "abcdef";

        for (int round = 0; round < 100; round++) {
            List<String> words = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                int len = 1 + rnd.nextInt(4);
                StringBuilder w = new StringBuilder();
                for (int j = 0; j < len; j++) {
                    w.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
                }
                words.add(w.toString());
            }
            int textLen = 30 + rnd.nextInt(50);
            StringBuilder t = new StringBuilder();
            for (int i = 0; i < textLen; i++) {
                t.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
            }
            String text = t.toString();

            AcAutomaton ac = new AcAutomaton(words.stream().map(AcAutomatonTest::e).toList());
            Set<String> actual = hitSet(ac.match(text));
            Set<String> expected = bruteForce(text, words);

            assertEquals(expected, actual,
                    "⭐ 第 " + round + " 轮随机对照失败（seed=20261009）\n"
                            + "  词库=" + words + "\n  文本=" + text + "\n"
                            + "  自动机=" + actual + "\n  暴力法=" + expected);
        }

        System.out.println("[ac] ✅ 随机对照通过：100 轮（20 词条 × 随机文本），固定种子可复现");
    }

    // ==================================================================================
    //  边界
    // ==================================================================================

    @Test
    @DisplayName("空词库：不命中任何内容，且不抛异常")
    void emptyWordList() {
        AcAutomaton ac = new AcAutomaton(List.of());

        assertEquals(0, ac.size());
        assertTrue(ac.match("随便什么内容都不该命中").isEmpty(), "空词库不应有任何命中");
        assertFalse(ac.matchExact("任何内容"), "空词库的 exact 匹配也应返回 false");
        assertTrue(ac.match(null).isEmpty(), "null 输入不应抛异常");
        assertTrue(ac.match("").isEmpty(), "空串输入不应抛异常");

        System.out.println("[ac] ✅ 空词库：无命中、不抛异常（null/空串输入亦安全）");
    }

    @Test
    @DisplayName("单字词条：逐字命中")
    void singleCharWords() {
        AcAutomaton ac = new AcAutomaton(List.of(e("a"), e("b")));

        Set<String> hits = hitSet(ac.match("aab"));
        assertEquals(Set.of("a@0", "a@1", "b@2"), hits,
                "「aab」应命中两处 a 与一处 b，实际：" + hits);

        System.out.println("[ac] ✅ 单字词条：aab → " + hits);
    }

    @Test
    @DisplayName("同词不同分类：各报一条（供调用方取最严重动作）")
    void duplicateWordsWithDifferentCategories() {
        // ⚠️ 这是**预期行为而非重复上报**：词库表有 uk_word_category 唯一约束，
        //    因此同一个词可以在不同分类下共存（abuse 的"废物"与 other 的"废物"）。
        //    两条都应报出来，处置时取最严重者；若在此去重，就会丢掉更严重的那个。
        AcAutomaton ac = new AcAutomaton(List.of(
                new AcAutomaton.WordEntry("废物", "abuse", "intercept"),
                new AcAutomaton.WordEntry("废物", "other", "log")));

        List<MatchResult> hits = ac.match("废物");
        assertEquals(2, hits.size(),
                "同词不同分类应各报一条（处置时取最严重者），实际 " + hits.size() + " 条");
        assertTrue(hits.stream().anyMatch(h -> "intercept".equals(h.action())),
                "应包含 intercept 档的那条");
        assertTrue(hits.stream().anyMatch(h -> "log".equals(h.action())),
                "应包含 log 档的那条");

        System.out.println("[ac] ✅ 同词不同分类各报一条（供调用方取最严重动作）");
    }

    @Test
    @DisplayName("Trie 前缀共享：节点数反映共享程度")
    void trieSharesPrefixes() {
        // "abc"/"abd"/"abe" 共享前缀 "ab"，节点数应为 1(根) + a + b + c + d + e = 6
        AcAutomaton ac = new AcAutomaton(List.of(e("abc"), e("abd"), e("abe")));
        assertEquals(6, ac.nodeCount(),
                "三个共享前缀「ab」的词条应有 6 个节点（根 + a + b + c + d + e）—— "
                        + "若为 10 说明前缀没共享，Trie 构建有问题");

        // 互不共享前缀：3 个长度 3 的词 → 1 + 3×3 = 10
        AcAutomaton ac2 = new AcAutomaton(List.of(e("abc"), e("def"), e("ghi")));
        assertEquals(10, ac2.nodeCount(), "互不共享前缀时应为 10 个节点");

        System.out.println("[ac] ✅ Trie 前缀共享：abc/abd/abe → 6 节点（共享生效）");
    }

    @Test
    @DisplayName("长文本：命中位置精确（不因长度而漂移）")
    void longTextPositionsAreCorrect() {
        String filler = "这是一段很长的正常内容用来把目标词推到文本深处。";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            sb.append(filler);
        }
        int targetPos = sb.length();
        sb.append("废物");
        sb.append(filler);

        AcAutomaton ac = new AcAutomaton(List.of(e("废物")));
        List<MatchResult> hits = ac.match(sb.toString());

        assertEquals(1, hits.size(), "应恰好命中一处");
        assertEquals(targetPos, hits.get(0).start(),
                "⭐ 命中位置应精确等于目标词在长文本中的下标（" + targetPos
                        + "）—— 位置漂移会让 replace 替换到错误的地方");

        System.out.println("[ac] ✅ 长文本（" + sb.length() + " 字）命中位置精确：" + targetPos);
    }

    @Test
    @DisplayName("exact 匹配：只有整段相等才算命中")
    void exactMatchSemantics() {
        AcAutomaton ac = new AcAutomaton(List.of(e("广告"), e("这里没有广告")));

        assertTrue(ac.matchExact("广告"), "整段等于「广告」应命中");
        assertTrue(ac.matchExact("这里没有广告"), "整段等于长词条应命中");
        assertFalse(ac.matchExact("这是广告"), "包含但不等 → exact 不应命中");
        assertFalse(ac.matchExact("广告和别的"), "包含且在前面 → exact 不应命中");
        assertFalse(ac.matchExact(""), "空串不应命中");
        assertFalse(ac.matchExact(null), "null 不应命中");

        System.out.println("[ac] ✅ exact 语义正确：整段相等才算命中");
    }

    @Test
    @DisplayName("性能特征：词库从 100 涨到 10000，单次检测耗时基本不变")
    void performanceIsIndependentOfWordListSize() {
        String text = "这是一段两千字左右的测试文本".repeat(100);

        long t100 = timeOnce(text, buildWords(100), 200);
        long t10000 = timeOnce(text, buildWords(10000), 200);

        System.out.println("[ac] 词库 100 条 → 200 次耗时 " + t100 + " ms");
        System.out.println("[ac] 词库 10000 条 → 200 次耗时 " + t10000 + " ms");

        // ⚠️ 不断言"必须更快"—— JIT 与 GC 会让小样本抖动。
        //    这里断言的是"没有随词库规模线性膨胀"：100 倍词库不应带来 10 倍以上耗时。
        assertTrue(t10000 < Math.max(t100 * 10, 50),
                "⭐ 词库涨 100 倍，耗时不应涨 10 倍以上 —— "
                        + "否则说明复杂度与词库规模相关，AC 自动机的意义就没了。"
                        + "实测：100 条=" + t100 + "ms, 10000 条=" + t10000 + "ms");

        System.out.println("[ac] ✅ 耗时与词库规模基本无关（100→10000 条，增幅 < 10 倍）");
    }

    private long timeOnce(String text, List<AcAutomaton.WordEntry> words, int rounds) {
        AcAutomaton ac = new AcAutomaton(words);
        // 预热（让 JIT 编译热点路径），否则第一次的编译开销会污染结果
        for (int i = 0; i < 50; i++) {
            ac.match(text);
        }
        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            ac.match(text);
        }
        return (System.nanoTime() - start) / 1_000_000;
    }

    /** 造 n 个互不相同的短词条（字母组合，长度 4 内可区分） */
    private List<AcAutomaton.WordEntry> buildWords(int n) {
        List<AcAutomaton.WordEntry> list = new ArrayList<>(n);
        char[] alphabet = "abcdefghijklmnopqrstuvwxyz".toCharArray();
        for (int i = 0; i < n; i++) {
            int x = i;
            StringBuilder w = new StringBuilder();
            for (int j = 0; j < 4; j++) {
                w.append(alphabet[x % alphabet.length]);
                x /= alphabet.length;
            }
            list.add(e(w.toString()));
        }
        return list;
    }

    @Test
    @DisplayName("命中结果携带分类/动作/位置（供调用方决定处置）")
    void hitsCarryCategoryAndAction() {
        AcAutomaton ac = new AcAutomaton(List.of(
                new AcAutomaton.WordEntry("废物", "abuse", "intercept"),
                new AcAutomaton.WordEntry("加微信", "ad", "replace")));

        List<MatchResult> hits = ac.match("你这个废物，加微信聊");

        assertEquals(2, hits.size(), "应命中两处，实际：" + hits);
        MatchResult first = hits.stream().filter(h -> "废物".equals(h.word())).findFirst().orElse(null);
        assertNotNull(first);
        assertEquals("abuse", first.category());
        assertEquals("intercept", first.action());
        assertEquals(3, first.start(), "「废物」在「你这个」之后，下标应为 3");
        assertEquals(5, first.end());
        assertEquals(2, first.length(), "命中长度应为 2");

        System.out.println("[ac] ✅ 命中携带分类/动作/位置：废物@3-5 abuse/intercept");
    }
}
