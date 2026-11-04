package com.campus.treehole.service;

import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.SensitiveWord;
import com.campus.treehole.filter.MatchResult;
import com.campus.treehole.mapper.SensitiveWordMapper;
import com.campus.treehole.service.impl.WordFilterServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ⭐⭐ 引擎服务 {@code WordFilterService.check(text)} 的行为验证 ——
 * 《开发流程文档.md》5.3 第 6 步「取最严重动作」、阶段四任务 4。
 *
 * <p><b>为什么用 Mock 的 Mapper 而不是 Spring + 真库</b>：
 * 本类要断言的是"<b>一段文本命中多条词条时，最终动作是哪一个</b>"。
 * 这需要一个<b>完全受控的词库</b> —— 真库里那 13 条种子词条会随机参与命中，
 * 让断言依赖"我造的词恰好比种子词更严重"。用 Mock 返回精确的词条集合，
 * 每条用例的语义才是封闭的、可独立理解的。
 *
 * <p>（`PostApiTest` / `CommentApiTest` 已经从<b>接口层</b>验证了四档语义
 * 在真库真库下的端到端效果；本类补的是<b>判定逻辑本身</b>的穷举矩阵。）
 */
class WordFilterSeverityTest {

    private SensitiveWordMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = mock(SensitiveWordMapper.class);
    }

    /** 用给定词条建一个引擎（走真实的 reload → 构建快照链路） */
    private WordFilterService engineWith(SensitiveWord... words) {
        when(mapper.selectList(any())).thenReturn(List.of(words));
        WordFilterServiceImpl impl = new WordFilterServiceImpl(mapper);
        impl.reload();
        return impl;
    }

    private static SensitiveWord word(String text, String matchType, String action) {
        SensitiveWord w = new SensitiveWord();
        w.setWord(text);
        w.setMatchType(matchType);
        w.setCategory("abuse");
        w.setAction(action);
        w.setEnabled(true);
        return w;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 取最严重动作：四档全序 + 顺序无关
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 同时命中多档时取最严重：reject 胜过其余三档")
    void mostSevereWinsRejectOverOthers() {
        WordFilterService engine = engineWith(
                word("甲甲", "contains", "log"),
                word("乙乙", "contains", "replace"),
                word("丙丙", "contains", "intercept"),
                word("丁丁", "contains", "reject"));

        // 四档全部出现在同一段文本里
        WordCheckResult r = engine.check("甲甲 乙乙 丙丙 丁丁");

        assertEquals("reject", r.getAction(),
                "⭐⭐⭐ 四档同时命中时必须取最严重的 reject —— "
                        + "否则用户只要把严重词混在轻微词中间就能降级处置。实际：" + r.getAction());
        assertEquals(4, r.getHitCount(), "四档都应被记录为命中（动作取最严重，但命中照实记录）");
    }

    @Test
    @DisplayName("⭐⭐⭐ 顺序无关：把最严重的词放在最后，结果依然是 reject")
    void orderDoesNotAffectSeverity() {
        WordFilterService engine = engineWith(
                word("甲甲", "contains", "log"),
                word("丁丁", "contains", "reject"));

        WordCheckResult severeFirst = engine.check("丁丁 然后 甲甲");
        WordCheckResult severeLast = engine.check("甲甲 然后 丁丁");

        assertEquals("reject", severeFirst.getAction(), "严重词在前应为 reject");
        assertEquals("reject", severeLast.getAction(),
                "⭐⭐⭐ 严重词在后**同样**必须是 reject —— "
                        + "若实现是'按第一个命中'处置，用户把严重词放到句尾就能降级，"
                        + "那是可直接利用的绕过手法。实际：" + severeLast.getAction());
    }

    @Test
    @DisplayName("⭐⭐ 逐对验证档位次序：intercept > replace、replace > log")
    void pairwiseSeverityOrder() {
        WordFilterService engine = engineWith(
                word("甲甲", "contains", "log"),
                word("乙乙", "contains", "replace"),
                word("丙丙", "contains", "intercept"));

        assertEquals("intercept", engine.check("乙乙 丙丙").getAction(),
                "intercept 应胜过 replace（该拦的内容不能只打码就放行）");
        assertEquals("replace", engine.check("甲甲 乙乙").getAction(),
                "replace 应胜过 log（该改字的不能只记录）");
        assertEquals("intercept", engine.check("甲甲 乙乙 丙丙").getAction(),
                "三档同现应取 intercept");
    }

    @Test
    @DisplayName("⭐ 单档命中的动作即本档")
    void singleTierActions() {
        WordFilterService engine = engineWith(
                word("甲甲", "contains", "log"),
                word("乙乙", "contains", "replace"),
                word("丙丙", "contains", "intercept"),
                word("丁丁", "contains", "reject"));

        assertEquals("log", engine.check("只有 甲甲").getAction());
        assertEquals("replace", engine.check("只有 乙乙").getAction());
        assertEquals("intercept", engine.check("只有 丙丙").getAction());
        assertEquals("reject", engine.check("只有 丁丁").getAction());
    }

    // ==================================================================================
    //  ⭐⭐ 无命中 vs log：两者必须可区分
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 无命中 → action 为 null 且 isClean 为 true")
    void noHitIsClean() {
        WordFilterService engine = engineWith(word("甲甲", "contains", "log"));

        WordCheckResult r = engine.check("这段文字很干净");

        assertNull(r.getAction(),
                "⭐ 无命中时 action 必须是 null（\"什么都没命中\"）");
        assertTrue(r.isClean(), "isClean 应为 true");
        assertEquals(0, r.getHitCount(), "命中数为 0");
        assertEquals("这段文字很干净", r.getText(), "正文原样返回");
    }

    @Test
    @DisplayName("⭐⭐⭐ log 级命中不是「干净」：action=log 且 isClean=false")
    void logHitIsNotClean() {
        WordFilterService engine = engineWith(word("甲甲", "contains", "log"));

        WordCheckResult r = engine.check("这里有甲甲");

        assertEquals("log", r.getAction(),
                "⭐ log 是明确命中，不能与无命中混为一谈");
        assertFalse(r.isClean(),
                "⭐⭐⭐ log 级命中时 isClean 必须为 false —— "
                        + "若把 log 也当成 clean，运营侧就完全看不到这类内容，"
                        + "而 log 档的意义正是「记录但不处置」。");
        assertEquals(1, r.getHitCount());
        assertEquals("这里有甲甲", r.getText(),
                "⭐ log 档不改写正文（只记录）");
    }

    @Test
    @DisplayName("⭐⭐⭐ 空动作的命中不能压过 log 级命中（导致误报干净）")
    void nullActionHitDoesNotMaskLogHit() {
        // ⚠️ 构造一个"动作缺失"的词条：真实库里 action 是 NOT NULL，
        //    但引擎必须对异常数据保持正确 —— 否则一条脏数据能让 log 级命中被报告成干净。
        //    词条动作设为 null，服务层应把它当作"没给意见"而不是"最低优先级动作"。
        WordFilterService engine = engineWith(
                word("脏数据词", "contains", null),
                word("甲甲", "contains", "log"));

        WordCheckResult r = engine.check("脏数据词 与 甲甲");

        assertEquals("log", r.getAction(),
                "⭐⭐⭐ 动作缺失的命中必须被**跳过**而不是当作候选动作 —— "
                        + "否则它先成为「最优」（严重度 0），随后 log 级命中因 0 > 0 不成立"
                        + "也无法取代它，最终返回 null，于是"
                        + "**一条明确的 log 级命中被报告成了干净内容**，运营完全看不到。"
                        + "实际：" + r.getAction());
        assertFalse(r.isClean(), "既然有 log 级命中，就不该是 clean");
    }

    // ==================================================================================
    //  ⭐⭐ replace 档的正文处置
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ replace 命中：正文命中处被替换为等长星号")
    void replaceScrubsText() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        WordCheckResult r = engine.check("有问题加微信联系我");

        assertEquals("replace", r.getAction());
        assertEquals("有问题***联系我", r.getText(),
                "⭐⭐ replace 档必须把命中区间替换为**等长**星号 —— "
                        + "等长是为了不打乱前端字数统计与选区位置。实际：" + r.getText());
        assertEquals("有问题加微信联系我".length(), r.getText().length(), "长度必须不变");
    }

    @Test
    @DisplayName("⭐⭐ replace 命中带间隔符：经下标映射还原到原文，不打错位置")
    void replaceHandlesSeparators() {
        WordFilterService engine = engineWith(word("加微信", "contains", "replace"));

        // 用户用间隔符规避：加*微*信
        WordCheckResult r = engine.check("请加*微*信我");

        assertEquals("replace", r.getAction(),
                "⭐⭐ 归一化会去掉间隔符，因此「加*微*信」仍应命中「加微信」");
        assertFalse(r.getText().contains("加"),
                "命中区间应被替换。实际：" + r.getText());
        assertEquals("请加*微*信我".length(), r.getText().length(),
                "⭐ 长度不变（说明替换覆盖了含间隔符的完整原区间）。实际：" + r.getText());
    }

    @Test
    @DisplayName("⭐⭐ intercept / reject 档**不改写**正文（审核员要看原文）")
    void interceptAndRejectKeepOriginalText() {
        WordFilterService engine = engineWith(
                word("丙丙", "contains", "intercept"),
                word("丁丁", "contains", "reject"));

        WordCheckResult intercept = engine.check("内容里有丙丙");
        WordCheckResult reject = engine.check("内容里有丁丁");

        assertEquals("内容里有丙丙", intercept.getText(),
                "⭐⭐ intercept 档不该打码 —— 审核员需要看到**原文**才能判断，"
                        + "给他看被打码的文本容易误判。实际：" + intercept.getText());
        assertEquals("内容里有丁丁", reject.getText(),
                "⭐ reject 档同理（内容根本不落库，改文本没有意义）");
    }

    // ==================================================================================
    //  ⭐ 归一化与 exact
    // ==================================================================================

    @Test
    @DisplayName("⭐ 全角与大小写变体也能命中（归一化生效）")
    void normalizationWorks() {
        WordFilterService engine = engineWith(word("abc", "contains", "log"));

        assertEquals("log", engine.check("这里有ＡＢＣ").getAction(),
                "⭐ 全角字母应被归一化为半角后命中");
        assertEquals("log", engine.check("这里有ABC").getAction(),
                "⭐ 大小写应被归一化后命中");
    }

    @Test
    @DisplayName("⭐⭐ exact 整段匹配：只有完全相等才命中，且带回分类与动作")
    void exactMatchSemantics() {
        WordFilterService engine = engineWith(word("广告", "exact", "intercept"));

        WordCheckResult equal = engine.check("广告");
        WordCheckResult contained = engine.check("这是广告");

        assertEquals("intercept", equal.getAction(),
                "⭐ 整段等于 exact 词条应命中");
        assertNull(contained.getAction(),
                "⭐⭐ exact 词条**包含但不相等**时不该命中 —— "
                        + "（用 contains 类型才能匹配子串）。实际：" + contained.getAction());

        // ⭐⭐ exact 命中必须带回 category（旧实现硬编码为 null）
        MatchResult exactHit = equal.getMatches().stream()
                .filter(m -> "exact".equals(m.matchType()))
                .findFirst().orElse(null);
        assertNotNull(exactHit, "应有 matchType=exact 的命中");
        assertEquals("abuse", exactHit.category(),
                "⭐⭐ exact 命中必须带回**词条自己的分类** —— "
                        + "旧实现为了拿动作重写了一遍命中对象，把 category 硬编码成 null，"
                        + "导致运营统计里 exact 类命中没有分类。实际：" + exactHit.category());
        assertEquals("intercept", exactHit.action(), "动作也应带回");
        assertEquals(0, exactHit.start(), "exact 命中的起点应为 0");
        assertEquals("广告".length(), exactHit.end(), "exact 命中的终点应为整段长度");
    }

    @Test
    @DisplayName("⭐ 正则词条命中并被计入")
    void regexWordMatches() {
        WordFilterService engine = engineWith(word("\\d{6,}", "regex", "reject"));

        WordCheckResult r = engine.check("我的号码 1234567 请记下");

        assertEquals("reject", r.getAction(), "⭐ 正则词条应命中一串连续数字");
        assertTrue(r.getMatches().stream().anyMatch(m -> "regex".equals(m.matchType())),
                "命中里应有 matchType=regex 的项");
    }

    @Test
    @DisplayName("⭐⭐ 非法正则会话不被加载，且不影响其它词条")
    void invalidRegexDoesNotBreakEngine() {
        WordFilterService engine = engineWith(
                word("甲甲", "contains", "log"),
                word("([未闭合", "regex", "reject"));

        WordCheckResult r = engine.check("这里有甲甲");

        assertEquals("log", r.getAction(),
                "⭐⭐ 一个非法正则**不能**让整个词库加载失败 —— "
                        + "那会让全站内容检测瘫痪。它只应被跳过。实际：" + r.getAction());
        assertEquals(1, engine.currentWordCount(), "只有 1 条词条生效");
    }

    // ==================================================================================
    //  ⭐ 边界输入
    // ==================================================================================

    @Test
    @DisplayName("⭐ null / 空串 / 纯间隔符 → 干净结果，不抛异常")
    void boundaryInputs() {
        WordFilterService engine = engineWith(word("甲甲", "contains", "reject"));

        assertTrue(engine.check(null).isClean(), "null 应返回干净结果（不抛 NPE）");
        assertTrue(engine.check("").isClean(), "空串应返回干净结果");
        assertTrue(engine.check("***").isClean(),
                "⭐⭐ 纯间隔符归一化后为空 —— 应视为干净，而不是当成命中空词条");
        assertNull(engine.check(null).getAction(), "null 输入时 action 为 null");
    }

    @Test
    @DisplayName("⭐ 空词库：任何内容都判为干净（这是可观测的降级状态）")
    void emptyWordListTreatsEverythingClean() {
        WordFilterService engine = engineWith();

        WordCheckResult r = engine.check("这里有甲甲和丁丁");

        assertTrue(r.isClean(), "空词库下所有内容都无命中");
        assertEquals(0, engine.currentWordCount(), "词条数为 0");
        assertEquals("0:0", engine.currentVersion(),
                "⭐ 空词库的版本号为 0:0 —— 让「词库没加载」这件事可被观测，"
                        + "而不是静默地放行一切");
    }
}
