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
     * **拼音变体**自动机 —— 存放词条的**紧凑拼音形式**（{@code 加微信 → jiaweixin}）。
     *
     * <p><b>⭐⭐ 为什么必须有独立的一个自动机（这是拼音检测能工作的前提）</b>
     *
     * <p>拼音规避有<b>两种</b>表现形式，而它们在"中文词库"里都匹配不到：
     * <table border="1">
     *   <caption>两种拼音规避</caption>
     *   <tr><th>形式</th><th>用户写的</th><th>对中文词条「加微信」</th></tr>
     *   <tr><td><b>字母型</b></td><td>{@code jiaweixin}</td><td>❌ 完全匹配不到</td></tr>
     *   <tr><td><b>汉字谐音型</b></td><td>{@code 加维信}（同音不同字）</td><td>❌ 完全不同字</td></tr>
     * </table>
     *
     * <p>唯一的共同点是<b>拼音相同</b>。因此：
     * <ol>
     *   <li>把<b>词条</b>转成紧凑拼音放进这个自动机</li>
     *   <li>把<b>待检文本</b>也转成紧凑拼音</li>
     *   <li>两者匹配 —— 上述两种形式都能命中</li>
     * </ol>
     *
     * <p><b>⚠️ 上一版实现的错误</b>：拿"文本的拼音"去扫<b>中文词库</b>。
     * 那条路径只可能命中"未被转换的汉字原文"，因此
     * <b>永远检测不到任何拼音规避</b>，只产生重复计数。
     */
    private final AcAutomaton pinyinAutomaton;

    /**
     * 紧凑拼音 → 词条原文 的映射。
     *
     * <p><b>⭐ 为什么需要它</b>：{@link #pinyinAutomaton} 的键是拼音串
     * （{@code jiaweixin}），但报告与去重需要<b>词条原文</b>（{@code 加微信}）。
     * 有了这个映射，命中后能还原出"到底命中了哪条词"。
     *
     * <p><b>⭐⭐ 它还承担去重职责</b>：若用户直接写了中文「加微信」，
     * 中文路径已经命中过；拼音路径也会命中（拼音相同）。
     * 必须靠这个映射把拼音命中还原成原文，才能识别出"这是同一条词、不该重复计数"。
     */
    private final java.util.Map<String, String> pinyinKeyToWord;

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
        this(version, containsAutomaton, exactAutomaton, regexEntries, loadedWords, skippedCount,
                new AcAutomaton(List.of()), java.util.Map.of());
    }

    public WordFilterContext(String version,
                             AcAutomaton containsAutomaton,
                             AcAutomaton exactAutomaton,
                             List<RegexEntry> regexEntries,
                             List<SensitiveWord> loadedWords,
                             int skippedCount,
                             AcAutomaton pinyinAutomaton,
                             java.util.Map<String, String> pinyinKeyToWord) {
        this.version = version;
        this.containsAutomaton = containsAutomaton;
        this.exactAutomaton = exactAutomaton;
        // ⭐ 拷贝为不可变视图：调用方之后修改原列表不会影响本快照
        this.regexEntries = regexEntries == null ? List.of() : List.copyOf(regexEntries);
        this.loadedWords = loadedWords == null ? List.of() : List.copyOf(loadedWords);
        this.skippedCount = skippedCount;
        this.pinyinAutomaton = pinyinAutomaton == null ? new AcAutomaton(List.of()) : pinyinAutomaton;
        this.pinyinKeyToWord = pinyinKeyToWord == null
                ? java.util.Map.of()
                : java.util.Map.copyOf(pinyinKeyToWord);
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

    /** 拼音变体自动机（键为词条的紧凑拼音） */
    public AcAutomaton pinyinAutomaton() {
        return pinyinAutomaton;
    }

    /** 紧凑拼音 → 词条原文（报告与去重用） */
    public java.util.Map<String, String> pinyinKeyToWord() {
        return pinyinKeyToWord;
    }

    /** 参与拼音变体检测的词条数 */
    public int pinyinWordCount() {
        return pinyinAutomaton.size();
    }

    /**
     * ⭐⭐⭐ **拼音命中的处置上限** —— 拼音检测的"信任度分级"。
     *
     * <p>拼音匹配天生比字面匹配<b>弱</b>：同一串拼音可能对应多个同音词
     * （{@code xian} 既是「先」也是「西安」；{@code shazi} 既是「傻子」也可能是「沙子」）。
     * 因此<b>不能</b>让拼音命中直接沿用词条的原始动作 ——
     * 那会让"碰巧同音"的正常内容被自动拒发或打码，而用户<b>完全无法理解为什么</b>。
     *
     * <p>本方法按<b>命中来源的置信度</b>给出上限：
     *
     * <table border="1">
     *   <caption>来源 → 处置上限</caption>
     *   <tr><th>来源</th><th>例子</th><th>置信度</th><th>上限</th></tr>
     *   <tr>
     *     <td><b>字母型</b>（用户真的打了拼音字母）</td>
     *     <td>「jiaweixin」</td>
     *     <td>高 —— 汉语里不会自然出现这串字母</td>
     *     <td>{@code intercept}（转人工复核）</td>
     *   </tr>
     *   <tr>
     *     <td><b>汉字谐音型</b>（同音不同字）</td>
     *     <td>「加维信」</td>
     *     <td>中 —— 可能与正常同音词混淆</td>
     *     <td>{@code log}（只记录，不处置）</td>
     *   </tr>
     * </table>
     *
     * <p><b>⭐ 为什么字母型也只到 {@code intercept}、而不是沿用 {@code reject}</b>：
     * 拼音匹配存在假阳性（例如某条词的拼音恰好等于一个英文单词）。
     * <b>自动拒发是用户无法申诉的终局处置</b>，把它建立在近似匹配之上风险过高；
     * 转人工复核既能兜住真实规避，又不会误杀。
     *
     * <p><b>⭐ 为什么两种来源都不做 {@code replace}</b>：拼音命中的位置在
     * <b>拼音串</b>上，与原文下标无对应关系（{@code 加*微*信} 的原文长度与
     * {@code jiaweixin} 完全不同）。强行替换只会把用户文字改坏。
     *
     * @param wordAction   词条原本的动作
     * @param letterOrigin 是否是"用户直接写了拼音字母"（置信度更高）
     * @return 处置后的动作（严重度不超过给定上限）
     */
    public static String capPinyinAction(String wordAction, boolean letterOrigin) {
        int wordSeverity = severityOf(wordAction);
        if (!letterOrigin) {
            // 汉字谐音：只记录。即使词条是 reject 也不阻断 —— 同音误伤代价太大
            return "log";
        }
        // 字母型：最高到 intercept；本来就是 log 的保持 log（不要无故升级）
        if (wordSeverity >= severityOf("intercept")) {
            return "intercept";
        }
        return wordAction == null ? "log" : wordAction;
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
