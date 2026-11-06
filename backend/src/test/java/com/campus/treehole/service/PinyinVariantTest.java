package com.campus.treehole.service;

import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.SensitiveWord;
import com.campus.treehole.filter.MatchResult;
import com.campus.treehole.filter.WordFilterContext;
import com.campus.treehole.mapper.SensitiveWordMapper;
import com.campus.treehole.service.impl.WordFilterServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ⭐⭐⭐ **拼音 / 谐音变体检测**的验证 —— 《需求规约书.md》FR-WORD-002（P0）、T-WORD-004（命中率 ≥80%）。
 *
 * <hr>
 *
 * <h2>一、要解决的两种规避</h2>
 *
 * <table border="1">
 *   <caption>拼音变体的两种形式</caption>
 *   <tr><th>形式</th><th>词条</th><th>用户写法</th><th>为什么字面匹配抓不到</th></tr>
 *   <tr>
 *     <td><b>字母型</b></td><td>加微信</td><td>{@code jiaweixin}</td>
 *     <td>正文里根本没有汉字</td>
 *   </tr>
 *   <tr>
 *     <td><b>谐音型</b></td><td>加微信</td><td>加维信</td>
 *     <td>汉字完全不同，只是同音</td>
 *   </tr>
 * </table>
 *
 * <p>两者唯一的共同点是<b>拼音相同</b> —— 因此检测方式只能是
 * "把词条与文本都转成紧凑拼音再比"。
 *
 * <hr>
 *
 * <h2>二、⭐⭐ 为什么拼音命中不能沿用词条的原始动作</h2>
 *
 * <p>拼音匹配天生比字面匹配<b>弱</b>：{@code shazi} 既可能是「傻子」也可能是「沙子」。
 * 若让拼音命中直接沿用 {@code reject}，那么<b>碰巧同音的正常内容会被自动拒发</b>，
 * 而用户完全无法理解为什么。
 *
 * <p>因此实现做了<b>信任度分级</b>（{@link WordFilterContext#capPinyinAction}）：
 * <ul>
 *   <li><b>字母型</b>（用户真打了拼音字母）→ 最多 <b>{@code intercept}</b>（转人工复核）</li>
 *   <li><b>谐音型</b>（同音不同字）→ 只 <b>{@code log}</b>（记录但不处置）</li>
 * </ul>
 * 本类同时验证"该命中的能命中"（召回）与"不该升级的不升级"（零误伤）。
 *
 * <hr>
 *
 * <h2>三、⚠️ 已知的范围限制（有意收窄，答辩时如实说明）</h2>
 *
 * <p>拼音字表只有约 180 个常用字（手写维护）。<b>字表未覆盖的汉字在拼音串里保持原样</b>，
 * 因此该词的拼音形式会"夹着汉字"，无法与文本拼音串对上 ——
 * 表现为<b>该词的拼音变体漏检</b>（不会误报）。
 *
 * <p>这是《开发流程文档.md》5.3 明确接受的取舍：拼音只做"字表覆盖范围内"的检测，
 * <b>不做形近字与火星文</b>。扩大字表即可提升覆盖，无需改逻辑。
 */
class PinyinVariantTest {

    private static SensitiveWord word(String text, String matchType, String action) {
        SensitiveWord w = new SensitiveWord();
        w.setWord(text);
        w.setMatchType(matchType);
        w.setCategory("abuse");
        w.setAction(action);
        w.setEnabled(true);
        return w;
    }

    /** 用给定词条建一个引擎（走真实 reload → 构建快照链路） */
    private static WordFilterService engineWith(SensitiveWord... words) {
        SensitiveWordMapper mapper = mock(SensitiveWordMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(words));
        WordFilterServiceImpl impl = new WordFilterServiceImpl(mapper);
        impl.reload();
        return impl;
    }

    /** 取出所有 {@code matchType = pinyin} 的命中 */
    private static List<MatchResult> pinyinHitsOf(WordCheckResult r) {
        List<MatchResult> list = new ArrayList<>();
        for (MatchResult m : r.getMatches()) {
            if ("pinyin".equals(m.matchType())) {
                list.add(m);
            }
        }
        return list;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 召回：字母型拼音规避必须命中
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 字母型拼音规避能命中（jiaweixin → 加微信）")
    void letterOriginPinyinIsDetected() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        WordCheckResult r = engine.check("有事就jiaweixin找我");

        assertTrue(r.isPinyinHit(),
                "⭐⭐⭐ 用户用拼音字母写「加微信」（jiaweixin）必须被识别为拼音变体 —— "
                        + "这是 FR-WORD-002（P0）要求的「拼音」这一类变体。"
                        + "实际命中：" + r.getMatches());
        assertFalse(r.isClean(), "拼音命中不是干净内容");
        assertEquals(1, pinyinHitsOf(r).size(), "应有 1 条拼音命中");
        assertEquals("加微信", pinyinHitsOf(r).get(0).word(),
                "⭐⭐ 命中里报告的应是**词条原文**（加微信），而不是拼音串（jiaweixin）—— "
                        + "否则管理员看到命中记录会不知道命中哪条词。实际："
                        + pinyinHitsOf(r).get(0).word());

        System.out.println("[py] ✅ 字母型：jiaweixin → 命中「加微信」");
    }

    @Test
    @DisplayName("⭐⭐⭐ 字母型不受断词影响（jia wei xin / jiaweixin / jia  weixin 都命中）")
    void letterOriginIgnoresSpacing() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        for (String variant : List.of("jiaweixin", "jia wei xin", "jia  weixin", "JIAWEIXIN")) {
            WordCheckResult r = engine.check("请 " + variant + " 联系");
            assertTrue(r.isPinyinHit(),
                    "⭐⭐ 用户断词是随意的，紧凑化后应一律命中。未命中的写法：" + variant);
        }

        System.out.println("[py] ✅ 字母型：4 种断词/大小写写法全部命中");
    }

    @Test
    @DisplayName("⭐⭐⭐ 拼音命中不做替换（正文必须保持原样）")
    void pinyinHitDoesNotScrubText() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        String original = "有事就jiaweixin找我";
        WordCheckResult r = engine.check(original);

        assertTrue(r.isPinyinHit(), "应识别为拼音变体");
        assertEquals(original, r.getText(),
                "⭐⭐ 拼音命中的位置在**拼音串**上，与原文下标无对应关系，"
                        + "绝不能拿它去改原文（会把用户文字改坏）。实际：" + r.getText());
    }

    // ==================================================================================
    //  ⭐⭐⭐ 零误伤：拼音命中不得自动拒发
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 字母型拼音命中最多到 intercept（不自动拒发）")
    void letterOriginCappedAtIntercept() {
        WordFilterService engine = engineWith(word("约炮", "contains", "reject"));

        WordCheckResult r = engine.check("yuepao 加我");

        assertEquals("intercept", r.getAction(),
                "⭐⭐⭐ 词条本身是 reject，但**字母型拼音命中只能到 intercept** —— "
                        + "自动拒发是用户无法申诉的终局处置，把它建立在近似匹配上风险过高。"
                        + "转人工复核既能兜住真实规避，又不会误杀。实际：" + r.getAction());
        assertTrue(r.isPinyinHit(), "应仍标记为拼音命中，供运营分析");
    }

    @Test
    @DisplayName("⭐⭐⭐ 谐音型命中只记 log（绝不阻断），即使词条是 reject")
    void homophoneOriginOnlyLogs() {
        WordFilterService engine = engineWith(word("傻子", "contains", "reject"));

        // 「沙子」与「傻子」同音（sha zi）
        WordCheckResult r = engine.check("操场上全是沙子");

        assertEquals("log", r.getAction(),
                "⭐⭐⭐ 谐音命中必须只记 log —— 同音词太多（{@code shazi} 既是「傻子」也可能是「沙子」），"
                        + "若沿用 reject 会把大量正常内容自动拒发。实际：" + r.getAction());
        assertTrue(r.isPinyinHit(), "⭐ 但仍应记录为拼音命中（供运营统计与后续人工观察）");
    }

    @Test
    @DisplayName("⭐⭐ 字母型命中若词条是 log，不应无故升级")
    void letterOriginDoesNotEscalateLowAction() {
        WordFilterService engine = engineWith(word("傻子", "contains", "log"));

        WordCheckResult r = engine.check("shazi");

        assertEquals("log", r.getAction(),
                "⭐ 词条本来就是最轻的 log，拼音命中不该把它升级成 intercept —— "
                        + "那会让「记录用」的词条变成「阻断用」，属于擅自改变业务语义。实际：" + r.getAction());
    }

    @Test
    @DisplayName("⭐⭐⭐ 零误伤：常见正常语句不得被拼音路径阻断")
    void commonPhrasesAreNotBlocked() {
        // 建一个"高危词库"：全部 reject，最大化误伤风险
        WordFilterService engine = engineWith(
                word("约炮", "contains", "reject"),
                word("傻子", "contains", "reject"),
                word("代写", "contains", "reject"),
                word("刷单", "contains", "reject"));

        // 这些句子**不含违规词的字面形式**，也不该被拼音路径拦下
        List<String> innocent = List.of(
                "我要跑了，下次再聊",          // 与「约炮」拼音相近（yaopao vs yuepao）但不同
                "操场上全是沙子",              // shazi 同「傻子」
                "老师让我带写好的作业去",        // 与「代写」同音（daixie）
                "我在图书馆整理笔记",           // 无任何拼音/谐音接近的词
                "今天天气不错",
                "期末考试周好累");

        for (String text : innocent) {
            WordCheckResult r = engine.check(text);
            assertFalse("reject".equals(r.getAction()),
                    "⭐⭐⭐ 正常语句不得被直接拒发：" + text + "，实际动作：" + r.getAction());
            assertFalse("intercept".equals(r.getAction()) && !r.isPinyinHit(),
                    "⭐ 非拼音命中却转人工，说明字面匹配出了问题：" + text);
        }

        System.out.println("[py] ✅ 零误伤：6 条正常语句无一条被直接拒发");
    }

    @Test
    @DisplayName("⭐⭐ 同音词不误伤：约炮(yuepao) 与 要跑 拼音不同，绝不命中")
    void nearMissHomophoneDoesNotMatch() {
        WordFilterService engine = engineWith(word("约炮", "contains", "reject"));

        WordCheckResult r = engine.check("我要跑了");

        assertNull(r.getAction(),
                "⭐⭐ 「约」的拼音是 yue，「要」是 yao —— 两者不同音，"
                        + "「我要跑了」不该被任何路径命中。"
                        + "如果这里命中了，说明拼音转换或匹配出了问题。实际：" + r.getAction());
        assertFalse(r.isPinyinHit(), "不应标记为拼音命中");
    }

    // ==================================================================================
    //  ⭐⭐ 去重：字面已命中的不重复计
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 直接写中文时只计一次（拼音路径不重复计数）")
    void chineseHitIsNotDoubleCounted() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        WordCheckResult r = engine.check("有事就加微信找我");

        assertEquals(1, r.getHitCount(),
                "⭐⭐ 用户直接写了中文「加微信」，字面路径已命中；"
                        + "拼音路径也会命中（拼音相同），但**必须去重** —— "
                        + "否则 hitCount 翻倍、pinyinHit 对普通中文命中误报 true。"
                        + "实际命中数：" + r.getHitCount() + "，明细：" + r.getMatches());
        assertFalse(r.isPinyinHit(),
                "⭐⭐ 这条内容是纯中文命中，不该标记为拼音命中 —— "
                        + "否则运营看到「拼音变体」统计里全是正常内容");
        assertTrue(pinyinHitsOf(r).isEmpty(), "不应有 pinyin 类型的命中");
    }

    @Test
    @DisplayName("⭐⭐ 字面命中 + 拼音命中同时存在时，两者各计一次")
    void literalAndPinyinHitsCoexist() {
        WordFilterService engine = engineWith(
                word("加微信", "contains", "replace"),
                word("约炮", "contains", "reject"));

        // 「加微信」写中文（字面命中），「约炮」写拼音（拼音命中）
        WordCheckResult r = engine.check("先加微信再谈 yuepao 的事");

        assertEquals(2, r.getHitCount(),
                "⭐ 两条不同的词各命中一次，应计 2。实际：" + r.getHitCount()
                        + "，明细：" + r.getMatches());
        assertTrue(r.isPinyinHit(), "应有拼音命中");
        assertEquals("intercept", r.getAction(),
                "⭐ 字面命中的 replace（1）与拼音命中的 intercept（2）取最严重 → intercept。"
                        + "实际：" + r.getAction());
    }

    // ==================================================================================
    //  ⭐⭐⭐ T-WORD-004：命中率 ≥ 80%
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ T-WORD-004：拼音/谐音变体命中率 ≥80%")
    void pinyinVariantHitRateMeetsRequirement() {
        // ⭐ 词库选**字表完全覆盖**的词（否则漏检是字表覆盖问题，不是逻辑问题）
        WordFilterService engine = engineWith(
                word("加微信", "contains", "replace"),
                word("代写", "contains", "replace"),
                word("刷单", "contains", "intercept"),
                word("约炮", "contains", "reject"),
                word("自杀", "contains", "intercept"),
                word("傻子", "contains", "log"));

        // ⭐ 评测集：每条是「该词的一种变体写法」，期望被检测到
        Map<String, Boolean> cases = new LinkedHashMap<>();

        // ---- 字母型（用户在刻意规避）----
        cases.put("jiaweixin", null);
        cases.put("jia wei xin", null);
        cases.put("JIAWEIXIN", null);
        cases.put("daixie", null);
        cases.put("shuadan", null);
        cases.put("yuepao", null);
        cases.put("zisha", null);
        cases.put("shazi", null);

        // ---- 谐音型（同音不同字；字表需覆盖这些字）----
        cases.put("加维信", null);   // 维是否在字表决定成败
        cases.put("带写", null);     // 带 vs 代
        cases.put("沙子", null);     // 沙 vs 傻
        cases.put("自刹", null);     // 刹 vs 杀

        // ---- 埋进句子里（模拟真实用法，而不是裸词）----
        cases.put("有事就jiaweixin聊", null);
        cases.put("帮我daixie一篇论文", null);

        int total = 0;
        int hit = 0;
        List<String> missed = new ArrayList<>();

        for (String text : cases.keySet()) {
            WordCheckResult r = engine.check(text);
            total++;
            if (r.isPinyinHit()) {
                hit++;
            } else {
                missed.add(text);
            }
        }

        double rate = total == 0 ? 0 : (hit * 100.0 / total);
        System.out.printf("[py] 拼音/谐音变体命中率：%d/%d = %.1f%%（要求 ≥80%%）%n", hit, total, rate);
        if (!missed.isEmpty()) {
            System.out.println("[py] 未命中：" + missed);
        }

        assertTrue(rate >= 80.0,
                "⭐⭐⭐ T-WORD-004 要求拼音/谐音变体命中率 ≥80%。"
                        + "实际 " + hit + "/" + total + " = " + String.format("%.1f", rate) + "%。"
                        + "未命中：" + missed
                        + "\n⚠️ 若未命中的都是**谐音型**，那是拼音字表覆盖不足"
                        + "（字表约 180 字，见类注释第三节），属已知范围限制；"
                        + "若**字母型**也未命中，则是逻辑缺陷，必须查。");
    }

    // ==================================================================================
    //  ⭐ 准入规则与配置
    // ==================================================================================

    @Test
    @DisplayName("⭐ 纯字母词条不登记拼音形式（避免与字面路径重复）")
    void pureAsciiWordHasNoPinyinEntry() {
        SensitiveWordMapper mapper = mock(SensitiveWordMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(word("abc", "contains", "log")));
        WordFilterServiceImpl impl = new WordFilterServiceImpl(mapper);
        impl.reload();

        assertTrue(impl.currentPinyinWordCount() == 0,
                "⭐ 纯字母词条（abc）的「拼音」就是它自己，登记进拼音自动机只会与字面路径重复。"
                        + "实际登记数：" + impl.currentPinyinWordCount());

        WordCheckResult r = impl.check("这里有abc");
        assertEquals(1, r.getHitCount(), "字面路径命中，且不重复计");
        assertFalse(r.isPinyinHit(), "不应标记为拼音命中");
    }

    @Test
    @DisplayName("⭐ 拼音键过短的词条不登记（单字词碰撞太多）")
    void tooShortPinyinIsSkipped() {
        SensitiveWordMapper mapper = mock(SensitiveWordMapper.class);
        // 「狗」→ gou（3 字母），低于最小键长 4
        when(mapper.selectList(any())).thenReturn(List.of(word("狗", "contains", "log")));
        WordFilterServiceImpl impl = new WordFilterServiceImpl(mapper);
        impl.reload();

        assertEquals(0, impl.currentPinyinWordCount(),
                "⭐ 单字词的拼音太短（gou），与英文单词、其它词片段碰撞概率高，应跳过");
    }

    @Test
    @DisplayName("⭐⭐ 字表未覆盖时优雅漏检（不漏报、不抛异常）")
    void uncoverdCharactersAreGracefullySkipped() {
        // 「龘」不在字表 —— 其拼音串里会残留汉字，因此该词不登记拼音形式
        SensitiveWordMapper mapper = mock(SensitiveWordMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(word("龘龘", "contains", "reject")));
        WordFilterServiceImpl impl = new WordFilterServiceImpl(mapper);
        impl.reload();

        assertEquals(0, impl.currentPinyinWordCount(),
                "⭐⭐ 字表未覆盖的词条（龘龘）拼音串里残留汉字，几乎不可能被匹配到，"
                        + "登记它只会白占内存 —— 应优雅跳过，而不是抛异常。实际登记数："
                        + impl.currentPinyinWordCount());

        // ⭐ 字面路径仍然正常工作（这是关键：漏检拼音不等于漏检字面）
        assertEquals("reject", impl.check("这是龘龘").getAction(),
                "⭐ 拼音漏检不影响字面检测 —— 用户直接写「龘龘」依然被拒");
    }

    // ==================================================================================
    //  ⭐ capPinyinAction 的单元验证
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ capPinyinAction：四档 × 两种来源的动作上限矩阵")
    void capPinyinActionMatrix() {
        // 字母型：最高 intercept
        assertEquals("intercept", WordFilterContext.capPinyinAction("reject", true),
                "字母型 + reject → intercept");
        assertEquals("intercept", WordFilterContext.capPinyinAction("intercept", true),
                "字母型 + intercept → intercept");
        assertEquals("replace", WordFilterContext.capPinyinAction("replace", true),
                "字母型 + replace → replace（不升级）");
        assertEquals("log", WordFilterContext.capPinyinAction("log", true),
                "字母型 + log → log（不升级）");

        // 谐音型：只 log
        assertEquals("log", WordFilterContext.capPinyinAction("reject", false),
                "谐音型 + reject → log（绝不阻断）");
        assertEquals("log", WordFilterContext.capPinyinAction("intercept", false),
                "谐音型 + intercept → log");
        assertEquals("log", WordFilterContext.capPinyinAction("replace", false),
                "谐音型 + replace → log");
        assertEquals("log", WordFilterContext.capPinyinAction("log", false),
                "谐音型 + log → log");

        // 异常输入不应抛异常
        assertEquals("log", WordFilterContext.capPinyinAction(null, true),
                "⭐ null 动作应按最轻处理，不抛 NPE");
    }

    @Test
    @DisplayName("⭐⭐ 拼音命中带 -1 位置（明确不可用于替换）")
    void pinyinHitHasNoUsablePosition() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        WordCheckResult r = engine.check("jiaweixin");
        List<MatchResult> hits = pinyinHitsOf(r);

        assertFalse(hits.isEmpty(), "应有拼音命中");
        assertEquals(-1, hits.get(0).start(),
                "⭐⭐ 拼音命中的起点必须是 -1 —— 这是「此位置不可用于原文替换」的显式标记。"
                        + "若给了真实下标，applyReplace 会按拼音串的下标去改原文，把文字改坏");
        assertEquals(-1, hits.get(0).end(), "终点同样为 -1");
        assertNotNull(hits.get(0).word(), "命中的词条原文不可为空");
    }
}
