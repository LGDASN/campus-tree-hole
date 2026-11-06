package com.campus.treehole.filter;

import com.campus.treehole.entity.SensitiveWord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⭐⭐ 词库上下文快照与热更新原子性的验证 ——
 * 《开发流程文档.md》5.3 硬性约束、阶段四任务 3。
 *
 * <p><b>本类要回答的核心问题</b>：文档要求
 * "<b>热更新必须『构建新实例 → 原子替换引用』，不许原地改</b>"。
 * 这句话光看代码是**验证不了的**（代码写得对不代表并发下真的原子）。
 * 因此本类用三类证据：
 * <ol>
 *   <li><b>结构证据</b>：快照真的不可变（列表改不动、字段全 final）</li>
 *   <li><b>语义证据</b>：{@link WordFilterContext#swap} 的返回值与异常契约</li>
 *   <li><b>⭐⭐ 并发证据</b>：一边高频检测、一边狂替换，
 *       断言"<b>永远拿不到自相矛盾的快照</b>" ——
 *       这是唯一能真正证明原子性的方式</li>
 * </ol>
 */
class WordFilterContextTest {

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private static SensitiveWord word(String text, String matchType, String action) {
        SensitiveWord w = new SensitiveWord();
        w.setWord(text);
        w.setMatchType(matchType == null ? "contains" : matchType);
        w.setCategory("abuse");
        w.setAction(action == null ? "log" : action);
        w.setEnabled(true);
        return w;
    }

    /** 构造一个"只含指定词条"的快照，版本号由调用方指定 */
    private static WordFilterContext contextOf(String version, List<SensitiveWord> words) {
        return AcAutomatonBuilder.build(words, version);
    }

    // ==================================================================================
    //  一、结构证据：快照真的不可变
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 快照不可变：构造后修改原列表不影响快照")
    void snapshotIsImmutableAgainstSourceListMutation() {
        List<SensitiveWord> source = new ArrayList<>();
        source.add(word("甲词", "contains", "log"));
        source.add(word("乙词", "contains", "log"));

        WordFilterContext ctx = contextOf("2:100", source);
        assertEquals(2, ctx.wordCount(), "初始应有 2 个词条");

        // ⭐ 构造之后往原列表里加东西 —— 快照不该变
        source.add(word("丙词", "contains", "reject"));

        assertEquals(2, ctx.wordCount(),
                "⭐⭐ 快照必须在构造时**拷贝**入参列表。若只是持有引用，"
                        + "调用方后续修改原列表就会**悄悄改变已发布的词库** —— "
                        + "而且这种改变绕过了版本号（版本号是构建时算的），"
                        + "表现为『检测行为变了但版本号没变』，热更新机制完全失效。"
                        + "实际仍应为 2，实际：" + ctx.wordCount());
        assertEquals(2, ctx.loadedWords().size(),
                "⭐ loadedWords 也必须是拷贝（否则管理端展示会跟着原列表变）");
    }

    @Test
    @DisplayName("⭐⭐ 快照不可变：loadedWords 与 regexEntries 都是不可修改视图")
    void snapshotCollectionsAreUnmodifiable() {
        WordFilterContext ctx = contextOf("3:200", List.of(
                word("甲词", "contains", "log"),
                word("乙词", "regex", "reject")));

        assertThrows(UnsupportedOperationException.class,
                () -> ctx.loadedWords().add(word("偷偷加的", "contains", "log")),
                "⭐⭐ loadedWords 必须是不可修改视图 —— 否则任何拿到它的人都能"
                        + "**原地改词库**，正是文档明令禁止的写法。");
        assertThrows(UnsupportedOperationException.class,
                () -> ctx.regexEntries().clear(),
                "⭐⭐ regexEntries 同理，必须是不可修改视图。");
    }

    @Test
    @DisplayName("⭐⭐ 快照自带词条列表 —— 与自动机同属一份数据（本次重构的核心）")
    void snapshotOwnsItsWordList() {
        List<SensitiveWord> words = List.of(
                word("甲词", "contains", "log"),
                word("乙词", "exact", "reject"),
                word("丙词", "regex", "intercept"));

        WordFilterContext ctx = contextOf("3:300", words);

        assertNotNull(ctx.loadedWords(), "loadedWords 不该为 null");
        assertEquals(3, ctx.loadedWords().size(),
                "⭐⭐ 快照必须自带词条列表 —— 这样『后台展示的词库』与"
                        + "『实际用于匹配的自动机』**必然来自同一个快照**，"
                        + "不可能出现『显示有某词但检测不生效』。实际：" + ctx.loadedWords().size());
        assertEquals(3, ctx.wordCount(), "自动机侧也应是 3 条（1 contains + 1 exact + 1 regex）");
    }

    @Test
    @DisplayName("⭐ 空快照：wordCount 为 0 且 isEmpty 为 true（不是「全部放行」的静默状态）")
    void emptySnapshot() {
        WordFilterContext ctx = WordFilterContext.empty();

        assertEquals(0, ctx.wordCount(), "空快照应有 0 个词条");
        assertTrue(ctx.isEmpty(),
                "⭐ isEmpty 让调用方能显著告警 —— 空词库会让**所有违规内容都发出去**，"
                        + "这必须是可观测的状态，而不是静默通过。");
        assertEquals("0:0", ctx.version(), "空快照的版本号应为 0:0");
    }

    // ==================================================================================
    //  二、语义证据：swap 的契约
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ swap 返回被替换的旧快照（可对比版本、可记日志）")
    void swapReturnsPreviousSnapshot() {
        WordFilterContext v1 = contextOf("1:100", List.of(word("甲词", "contains", "log")));
        WordFilterContext v2 = contextOf("2:200", List.of(word("乙词", "contains", "reject")));

        AtomicReference<WordFilterContext> holder = new AtomicReference<>(v1);

        WordFilterContext replaced = WordFilterContext.swap(holder, v2);

        assertSame(v1, replaced,
                "⭐⭐ swap 应返回**被替换掉的旧快照** —— 有了它才能记"
                        + "『词库已热更新：1:100 → 2:200』这样的日志，"
                        + "否则运维根本不知道热更新到底生没生效。");
        assertSame(v2, holder.get(), "持有者应已指向新快照");
    }

    @Test
    @DisplayName("⭐⭐⭐ 绝不允许把引用替换成 null（那会让全站检测 NPE）")
    void swapRejectsNullSnapshot() {
        AtomicReference<WordFilterContext> holder = new AtomicReference<>(
                contextOf("1:100", List.of(word("甲词", "contains", "log"))));

        assertThrows(IllegalArgumentException.class,
                () -> WordFilterContext.swap(holder, null),
                "⭐⭐⭐ 新快照不能为 null —— 若允许，下一次 check() 就会 NPE，"
                        + "而 NPE 发生在**发帖主链路上**，等于全站发不出内容。"
                        + "空词库必须用 WordFilterContext.empty() 表示，而不是 null。");

        assertThrows(IllegalArgumentException.class,
                () -> WordFilterContext.swap(null, WordFilterContext.empty()),
                "holder 为 null 同样应被拒绝（说明调用方漏了初始化）");

        // ⭐ 被拒绝后原引用必须保持不变（不能因为一次非法调用就把词库搞坏）
        assertNotNull(holder.get(), "⭐ 非法调用后原快照必须完好无损");
        assertEquals(1, holder.get().wordCount(), "⭐ 原快照的词条也未被影响");
    }

    @Test
    @DisplayName("⭐⭐ swap 是「整体切换」：新旧快照各自保持自洽")
    void oldAndNewSnapshotsStayConsistent() {
        WordFilterContext oldCtx = contextOf("1:100", List.of(
                word("旧词", "contains", "log")));
        WordFilterContext newCtx = contextOf("2:200", List.of(
                word("新词甲", "contains", "log"),
                word("新词乙", "exact", "reject")));

        AtomicReference<WordFilterContext> holder = new AtomicReference<>(oldCtx);
        WordFilterContext stale = WordFilterContext.swap(holder, newCtx);

        // ⭐ 已经拿到旧快照的线程，看到的必须仍然是"完整的旧词库"
        assertEquals(1, stale.wordCount(), "旧快照应仍是 1 条（不会被新快照污染）");
        assertEquals("1:100", stale.version(), "旧快照版本号不变");
        assertTrue(stale.containsAutomaton().match("这里有旧词").size() > 0,
                "⭐ 旧快照的自动机仍能命中旧词 —— 这保证『正在跑的那一轮检测』不受切换影响");

        // ⭐ 新快照独立自洽
        assertEquals(2, newCtx.wordCount(), "新快照应有 2 条");
        assertEquals("2:200", newCtx.version());
        assertTrue(newCtx.containsAutomaton().match("这里有旧词").isEmpty(),
                "⚠️ 新快照不含『旧词』，contains 自动机**不应命中** —— "
                        + "这证明它是基于新词条重新构建的全新自动机，"
                        + "而不是复用了旧结构（复用旧结构就等于文档禁止的『原地改』）。");
        assertFalse(newCtx.containsAutomaton().match("这里有新词甲").isEmpty(),
                "新快照应能命中新词");
    }

    // ==================================================================================
    //  三、⭐⭐ 并发证据：这是唯一能真正证明"原子替换"的方式
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 并发替换下，读线程永远拿不到自相矛盾的快照（原子性证明）")
    void concurrentSwapNeverExposesInconsistentSnapshot() throws Exception {
        // 两个版本，词条数与版本号都不同 —— 任何"半新半旧"的混合都会被检测出来
        List<SensitiveWord> wordsA = List.of(
                word("甲甲乙乙", "contains", "log"),
                word("丙丙丁丁", "contains", "log"),
                word("戊戊", "contains", "log"));
        List<SensitiveWord> wordsB = List.of(
                word("庚庚辛辛", "contains", "reject"));

        WordFilterContext vA = contextOf("3:1000", wordsA);
        WordFilterContext vB = contextOf("1:2000", wordsB);

        AtomicReference<WordFilterContext> holder = new AtomicReference<>(vA);

        final int readers = 6;
        final int rounds = 3000;
        AtomicBoolean stop = new AtomicBoolean(false);
        AtomicInteger reads = new AtomicInteger();
        List<Throwable> problems = java.util.Collections.synchronizedList(new ArrayList<>());

        ExecutorService pool = Executors.newFixedThreadPool(readers + 1);
        CountDownLatch start = new CountDownLatch(1);

        // ---- 读线程：反复高频"取快照并自检一致性" ----
        for (int i = 0; i < readers; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    while (!stop.get()) {
                        // ⭐ 只 get() 一次，取得同一份快照（这是 Service.check 的做法）
                        WordFilterContext ctx = holder.get();
                        int count = ctx.wordCount();
                        String version = ctx.version();
                        int loaded = ctx.loadedWords().size();

                        // ⭐⭐ 核心断言：版本号、词条数、loadedWords 三者必须彼此相符。
                        //    若"替换"不是原子的（比如分两个字段赋值），
                        //    这里就会出现「版本号是 B 但词条数是 A 的」这类组合。
                        if ("3:1000".equals(version)) {
                            if (count != 3 || loaded != 3) {
                                problems.add(new AssertionError(
                                        "版本 3:1000 应配 3 条词条，实际 wordCount=" + count
                                                + "、loadedWords=" + loaded
                                                + "（⚠️ 这就是『快照自相矛盾』，说明替换不是原子的）"));
                                return;
                            }
                        } else if ("1:2000".equals(version)) {
                            if (count != 1 || loaded != 1) {
                                problems.add(new AssertionError(
                                        "版本 1:2000 应配 1 条词条，实际 wordCount=" + count
                                                + "、loadedWords=" + loaded
                                                + "（⚠️ 同上）"));
                                return;
                            }
                        } else {
                            problems.add(new AssertionError("出现了未知版本号：" + version));
                            return;
                        }
                        reads.incrementAndGet();
                    }
                } catch (Throwable t) {
                    problems.add(t);
                }
            });
        }

        // ---- 写线程：狂替换 ----
        pool.submit(() -> {
            try {
                start.await();
                for (int i = 0; i < rounds; i++) {
                    // ⭐ 每次换的是"已构建好的完整快照"，绝不原地改
                    WordFilterContext target = (i % 2 == 0) ? vB : vA;
                    WordFilterContext.swap(holder, target);
                }
            } catch (Throwable t) {
                problems.add(t);
            } finally {
                stop.set(true);
            }
        });

        start.countDown();
        pool.shutdown();
        boolean finished = pool.awaitTermination(60, TimeUnit.SECONDS);

        assertTrue(finished, "并发测试应在 60 秒内完成");
        assertTrue(problems.isEmpty(),
                "⭐⭐⭐ 并发替换期间出现了自相矛盾的快照：" + problems);
        assertTrue(reads.get() > 0,
                "⭐ 读线程应有实际读取（否则这个测试什么都没验证）。实际读取次数：" + reads.get());

        System.out.println("[ctx] ✅ 并发原子性验证：" + rounds + " 次替换 / "
                + reads.get() + " 次读取，**从未**观察到半新半旧的快照");
    }

    @Test
    @DisplayName("⭐⭐ 热更新期间检测持续可用（旧快照服务完正在进行的检测）")
    void detectionKeepsWorkingDuringReload() {
        WordFilterContext oldCtx = contextOf("1:100", List.of(word("敏感词甲", "contains", "reject")));
        AtomicReference<WordFilterContext> holder = new AtomicReference<>(oldCtx);

        // ⭐ 模拟"检测进行到一半时发生了热更新"
        WordFilterContext inFlight = holder.get();           // 取快照
        String normalized = "这句话里有敏感词甲";               // 归一化
        List<MatchResult> before = inFlight.containsAutomaton().match(normalized);

        // 热更新（新词库不再含"敏感词甲"）
        WordFilterContext.swap(holder, contextOf("2:200", List.of(word("别的词", "contains", "log"))));

        // ⭐ 那一轮检测继续用旧快照完成 —— 结果必须与开始时一致
        List<MatchResult> after = inFlight.containsAutomaton().match(normalized);

        assertFalse(before.isEmpty(), "旧快照应命中『敏感词甲』");
        assertEquals(before.size(), after.size(),
                "⭐⭐ 热更新不该影响**已经开始的那一轮检测** —— "
                        + "它拿着旧快照跑完即可。若中途换库导致这一轮结果变化，"
                        + "就会出现『同一句话两次匹配结果不同』的不可解释行为。");
        assertTrue(holder.get().containsAutomaton().match(normalized).isEmpty(),
                "⭐ 而**新的**检测应使用新快照（不含该词，故不命中）");
    }

    // ==================================================================================
    //  四、严重度与版本号
    // ==================================================================================

    @Test
    @DisplayName("⭐ 严重度顺序：reject > intercept > replace > log > 未知")
    void severityOrder() {
        assertTrue(WordFilterContext.severityOf("reject") > WordFilterContext.severityOf("intercept"),
                "reject 必须比 intercept 严重（否则拒绝档会被拦截档盖掉）");
        assertTrue(WordFilterContext.severityOf("intercept") > WordFilterContext.severityOf("replace"),
                "intercept 必须比 replace 严重（否则该拦的内容会被悄悄改字放行）");
        assertTrue(WordFilterContext.severityOf("replace") > WordFilterContext.severityOf("log"),
                "replace 必须比 log 严重");
        assertEquals(0, WordFilterContext.severityOf("log"), "log 为最低严重度 0");
        assertEquals(0, WordFilterContext.severityOf("未知动作"),
                "⚠️ 未知动作按最低严重度处理 —— 宁可漏拦也不要因为枚举扩展而误拦全站内容");
        assertEquals(0, WordFilterContext.severityOf(null), "null 同样按最低处理（不抛 NPE）");
    }

    @Test
    @DisplayName("⭐ toString 不含词条原文（日志汇集处不该泄露词库）")
    void toStringDoesNotLeakWords() {
        String secretWord = "某个具体的敏感词原文";
        WordFilterContext ctx = contextOf("1:100", List.of(word(secretWord, "contains", "reject")));

        String text = ctx.toString();

        assertFalse(text.contains(secretWord),
                "⚠️ toString 不该含词条原文 —— 日志常被收集到别处（文件、监控平台），"
                        + "把敏感词原文打进去等于**把词库泄出去**，而词库正是需要保护的东西。"
                        + "实际：" + text);
        assertTrue(text.contains("1:100"), "但应含版本号，便于排查。实际：" + text);
    }

    @Test
    @DisplayName("⭐⭐ 跳过数被记录（非法正则静默失效必须可观测）")
    void skippedWordsAreCounted() {
        WordFilterContext ctx = contextOf("2:100", List.of(
                word("正常词", "contains", "log"),
                word("([未闭合的正则", "regex", "reject")));

        assertEquals(1, ctx.wordCount(), "只有 1 条应生效（非法正则被跳过）");
        assertEquals(1, ctx.skippedCount(),
                "⭐⭐ 被跳过的词条数必须记录 —— 跳过意味着『词库里有、但检测不生效』。"
                        + "若不暴露，一个非法正则会让它静默失效，管理员却以为它在生效，"
                        + "这是治理场景里最不该发生的事。实际：" + ctx.skippedCount());
    }

    @Test
    @DisplayName("⭐⭐ 两个版本的快照互不影响（不是同一个对象、不共享自动机）")
    void twoVersionsAreIndependent() {
        WordFilterContext a = contextOf("1:100", List.of(word("甲词", "contains", "log")));
        WordFilterContext b = contextOf("2:200", List.of(word("乙词", "contains", "log")));

        assertNotSame(a, b, "两个版本必须是不同对象");
        assertNotSame(a.containsAutomaton(), b.containsAutomaton(),
                "⭐⭐ 必须各自持有独立的自动机 —— 若共享，就意味着『构建新实例』时复用了旧结构，"
                        + "那就退化成文档禁止的『原地改』了。");
        assertEquals(1, a.wordCount());
        assertEquals(1, b.wordCount());
    }
}
