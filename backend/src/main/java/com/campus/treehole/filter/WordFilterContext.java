package com.campus.treehole.filter;

import com.campus.treehole.entity.SensitiveWord;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * 敏感词库的**不可变内存快照** —— 热更新的原子替换单位（《开发流程文档.md》5.3、阶段四任务 3）。
 *
 * <hr>
 *
 * <h2>一、为什么必须是"不可变快照 + 原子替换引用"</h2>
 *
 * <p>检测是**同步、高频**的（每次发帖、评论、编辑都要跑）。若词库更新时原地修改
 * 正在被匹配线程读取的自动机，会出现"读到一半结构变了" ——
 * 表现为<b>随机漏匹配或死循环</b>，而且**只在更新的那一瞬间复现，几乎无法排查**。
 *
 * <p>正确做法：构建一个**全新的** {@code WordFilterContext}，
 * 再用一次引用赋值（{@code volatile} 写）替换掉旧的。
 * 正在用旧快照的线程把这一轮跑完即可，新旧互不干扰。
 *
 * <hr>
 *
 * <h2>二、⭐⭐ 本类为什么要自己持有词条列表（本轮重构的核心）</h2>
 *
 * <p><b>重构前的设计有缺陷</b>：调用方（Service）用两个<b>独立</b>的 {@code volatile}
 * 字段分别持有 {@code context} 与 {@code cachedWords}，并在 {@code reload()} 里这样替换：
 *
 * <pre>{@code
 * this.cachedWords = List.copyOf(words);   // ← volatile 写 ①
 * this.context = newContext;               // ← volatile 写 ②
 * }</pre>
 *
 * <p><b>这两个写不是原子的</b>。虽然每个 {@code volatile} 写自身是原子的，
 * 但<b>两次写之间存在一个窗口</b>：此刻读线程可能看到
 * <b>「新的词条列表 + 旧的自动机」</b>，也可能看到反过来。
 *
 * <p>这不只是理论问题 —— 它直接违背了文档那一句
 * "<b>热更新必须原子替换引用</b>"（注意是<b>单数</b>）的原意：
 * 需要被原子替换的是<b>「整个词库视图」</b>，而不是两个字段各自替换。
 *
 * <p><b>本类的修正</b>：把词条列表也纳入快照，使
 * {@code version} / {@code 自动机} / {@code 正则} / {@code 词条列表} / {@code 跳过数}
 * 在构造时一次成型，此后**永不改变**。
 * 调用方只需持有<b>一个</b> {@code AtomicReference<WordFilterContext>} ——
 * 一次替换即完成全部切换，<b>"词条与自动机不一致"在结构上不可能发生</b>。
 *
 * <hr>
 *
 * <h2>三、匹配结果的下标语义</h2>
 *
 * <p>{@link MatchResult} 返回的 {@code start}/{@code end} 是<b>归一化文本</b>中的下标，
 * <b>不是原文下标</b>（归一化会删掉间隔符，两者长度不同）。
 * 需要改写原文时必须经 {@link TextNormalizer.Normalized#toOriginalRange} 映射 ——
 * 这是 {@code replace} 处置能精确还原原文区间的前提。
 *
 * <p><b>⚠️ 本类完全不可变</b>：所有字段 {@code final}，列表在构造时拷贝为不可变视图。
 * 匹配方法不做任何写入（命中计数由 Service 侧另行统计，不在这里做 ——
 * 若在这里改计数，就等于往"不可变快照"里塞了可变状态，原子替换的语义立刻被破坏）。
 */
public final class WordFilterContext {

    /**
     * 一个正则词条（**在构建期就已预编译**）。
     *
     * <p><b>⭐ 为什么必须预编译</b>：{@code Pattern.compile} 的开销不小，
     * 若匹配时才对每条正则编译，一次检测要编译几十上百次。
     * 更重要的是：<b>编译期的语法错误必须在加载时暴露</b>，
     * 而不是等到某个用户恰好触发那次匹配时才抛 {@code PatternSyntaxException}。
     *
     * @param id       词条 ID（用于命中统计）
     * @param pattern  预编译的正则
     * @param source   正则原文（用于回传命中信息与日志）
     * @param category 分类
     * @param action   命中动作
     */
    public record RegexEntry(Long id, Pattern pattern, String source,
                             String category, String action) {
    }

    /** 词库版本号（{@code 词条数:最大更新时间epochMilli}），用于热更新比对 */
    private final String version;

    /** {@code contains} 词条的自动机（命中即视为匹配，最常见的类型） */
    private final AcAutomaton containsAutomaton;

    /**
     * {@code exact} 词条的自动机。
     *
     * <p><b>⚠️ 必须与 {@code contains} 分成两个自动机</b>：
     * 两者的语义不同 —— {@code contains} 是"文本包含该词"，
     * {@code exact} 是"整段文本就等于该词"。
     * 若混在一个自动机里，"整句等于"这个判断就没有依据了。
     */
    private final AcAutomaton exactAutomaton;

    /** 正则词条（无法用自动机表达，如用正则匹配一长串数字） */
    private final List<RegexEntry> regexEntries;

    /**
     * 本快照构建时所用的**词条原文列表**（不可变视图）。
     *
     * <p><b>⭐ 它与自动机同属一个快照</b>（见类注释第二节）：
     * 管理端"当前生效词库"的展示必须与"实际用于匹配的自动机"是同一份数据，
     * 否则会出现"后台显示有某词、但检测不生效"（或反之）的排查噩梦。
     */
    private final List<SensitiveWord> loadedWords;

    /**
     * 构建时被跳过的词条数（空白词、非法正则等）。
     *
     * <p><b>⭐ 为什么要把这个数字放进快照</b>：跳过意味着"词库里有、但检测不生效"。
     * 若不暴露，一个非法正则会让某条规则<b>静默失效</b>，
     * 管理员却以为它在生效 —— 这是治理场景里最不该发生的事。
     * 加载日志会打印它，测试也会断言它。
     */
    private final int skippedCount;

    public WordFilterContext(String version,
                             AcAutomaton containsAutomaton,
                             AcAutomaton exactAutomaton,
                             List<RegexEntry> regexEntries) {
        this(version, containsAutomaton, exactAutomaton, regexEntries, List.of(), 0);
    }

    public WordFilterContext(String version,
                             AcAutomaton containsAutomaton,
                             AcAutomaton exactAutomaton,
                             List<RegexEntry> regexEntries,
                             List<SensitiveWord> loadedWords,
                             int skippedCount) {
        this.version = version;
        this.containsAutomaton = containsAutomaton;
        this.exactAutomaton = exactAutomaton;
        // ⭐ 拷贝为不可变视图：调用方之后修改原列表不会影响本快照
        this.regexEntries = regexEntries == null ? List.of() : List.copyOf(regexEntries);
        this.loadedWords = loadedWords == null ? List.of() : List.copyOf(loadedWords);
        this.skippedCount = skippedCount;
    }

    /**
     * 构造一个**空快照**（词库为空或加载失败时的兜底）。
     *
     * <p><b>⚠️ 空快照不是"全部放行"而是"无法检测"</b>：
     * 所有内容都会返回"无命中"，表现为<b>违规内容全部能发出去</b>。
     * 因此调用方必须在拿到空快照时<b>显著告警</b>（见 {@link #isEmpty()}）。
     */
    public static WordFilterContext empty() {
        return new WordFilterContext("0:0", new AcAutomaton(List.of()),
                new AcAutomaton(List.of()), List.of(), List.of(), 0);
    }

    /**
     * ⭐⭐ **热更新的唯一入口**：把构建好的新快照**原子替换**掉旧引用。
     *
     * <p>这是文档"<b>构建新实例 → 原子替换引用</b>"的直接落地 ——
     * 把这一步收敛成一个方法，是为了让"原子性"不依赖调用方记得写对。
     *
     * <p><b>⭐ 为什么用 {@code AtomicReference} 而不是 {@code volatile} 字段</b>：
     * <ul>
     *   <li>{@code volatile} 字段的写只能发生在<b>声明它的类里</b>。
     *       若调用方为了替换引用而持有多个 {@code volatile} 字段，
     *       就回到了"两次写不原子"的老问题上</li>
     *   <li>{@code AtomicReference} 把"一个引用"的语义<b>封进对象</b>，
     *       调用方拿到的是"一个可原子替换的整体" ——
     *       <b>没有第二个字段可以与它不一致</b></li>
     *   <li>它还提供 {@code getAndSet}，能"替换并返回旧值"，
     *       便于对比版本、记日志</li>
     * </ul>
     *
     * @param holder     引用持有者（不可为 {@code null}）
     * @param newContext 已构建完成的新快照（不可为 {@code null}）
     * @return 被替换掉的旧快照（可用于对比版本、记日志）
     * @throws IllegalArgumentException 参数为 {@code null} 时抛出
     *         （<b>绝不允许把引用替换成 {@code null}</b> —— 那会让所有检测抛 NPE）
     */
    public static WordFilterContext swap(AtomicReference<WordFilterContext> holder,
                                        WordFilterContext newContext) {
        if (holder == null) {
            throw new IllegalArgumentException("holder 不能为 null（需由持有方初始化）");
        }
        if (newContext == null) {
            // ⚠️ 绝不把引用替换成 null：那会让下一次 check() 直接 NPE，
            //    而 NPE 发生在发帖主链路上 = 全站发不出内容。
            throw new IllegalArgumentException("新快照不能为 null（空词库请用 empty()）");
        }
        // ⭐ 一次原子操作：读线程要么看到完整旧快照，要么看到完整新快照，没有中间态
        return holder.getAndSet(newContext);
    }

    public String version() {
        return version;
    }

    public AcAutomaton containsAutomaton() {
        return containsAutomaton;
    }

    public AcAutomaton exactAutomaton() {
        return exactAutomaton;
    }

    public List<RegexEntry> regexEntries() {
        return regexEntries;
    }

    /** 本快照构建时使用的词条列表（不可变，供管理端展示与测试） */
    public List<SensitiveWord> loadedWords() {
        return loadedWords;
    }

    /** 构建时被跳过的词条数（空白词、非法正则等） */
    public int skippedCount() {
        return skippedCount;
    }

    /** 生效词条总数（用于日志与测试） */
    public int wordCount() {
        return containsAutomaton.size() + exactAutomaton.size() + regexEntries.size();
    }

    /**
     * 该版本是否为空词库。
     *
     * <p><b>⚠️ 空词库不是"全部放行"而是"无法检测"</b>：
     * 若因故加载到空词库，检测会全部返回"无命中"，
     * 表现为<b>所有违规内容都能发出去</b>。因此 Service 侧在启动时对空词库告警。
     */
    public boolean isEmpty() {
        return wordCount() == 0;
    }

    /** 自动机节点总数（测试与性能分析用） */
    public int nodeCount() {
        return containsAutomaton.nodeCount() + exactAutomaton.nodeCount();
    }

    /**
     * 按动作严重度降序排序的比较器。
     *
     * <p>供 Service 复用同一套比较逻辑，<b>避免"在哪取最严重动作"这件事出现两套实现</b>。
     */
    public static Comparator<MatchResult> bySeverityDesc() {
        return Comparator.comparingInt((MatchResult r) -> severityOf(r.action())).reversed();
    }

    /**
     * 动作严重度（数值越大越严重）。
     *
     * <p><b>⚠️ 这个顺序是业务约定，不依赖枚举声明顺序</b>：
     * {@code reject > intercept > replace > log}（《开发流程文档.md》5.3 第 6 步）。
     * 未知动作按最低严重度处理，避免因为枚举扩展而误拦。
     */
    public static int severityOf(String action) {
        if (action == null) {
            return 0;
        }
        return switch (action) {
            case "reject" -> 3;
            case "intercept" -> 2;
            case "replace" -> 1;
            case "log" -> 0;
            default -> 0;
        };
    }

    /**
     * 只用于日志与断言的简要描述。
     *
     * <p><b>⚠️ 不含词条原文</b>：日志可能被收集到别处，
     * 把敏感词原文打进去等于把词库泄出去 —— 而那正是需要保护的东西。
     */
    @Override
    public String toString() {
        return "WordFilterContext{version=" + version
                + ", contains=" + containsAutomaton.size()
                + ", exact=" + exactAutomaton.size()
                + ", regex=" + regexEntries.size()
                + ", skipped=" + skippedCount + "}";
    }
}
