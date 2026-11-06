package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.SensitiveWord;
import com.campus.treehole.filter.AcAutomaton;
import com.campus.treehole.filter.AcAutomatonBuilder;
import com.campus.treehole.filter.MatchResult;
import com.campus.treehole.filter.PinyinConverter;
import com.campus.treehole.filter.TextNormalizer;
import com.campus.treehole.filter.WordFilterContext;
import com.campus.treehole.mapper.SensitiveWordMapper;
import com.campus.treehole.service.WordFilterService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;

/**
 * 敏感词检测实现（FR-WORD，《开发流程文档.md》5.3）。
 *
 * <p><b>⭐⭐ 本类是全站内容检测的唯一入口</b>。任何地方要判断文本是否违规都走
 * {@link #check(String)}，不在各自的 Service 里重复实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WordFilterServiceImpl implements WordFilterService {

    private final SensitiveWordMapper sensitiveWordMapper;

    /**
     * 当前生效的词库快照引用 —— **整个词库视图的唯一持有者**。
     *
     * <p><b>⭐⭐ 为什么是 `AtomicReference` 而不是 `volatile` 字段（阶段四任务 3 的重构）</b>
     *
     * <p>重构前这里是<b>两个</b> {@code volatile} 字段：{@code context} 与 {@code cachedWords}，
     * 在 {@code reload()} 里分两次写：
     *
     * <pre>{@code
     * this.cachedWords = List.copyOf(words);   // ← volatile 写 ①
     * this.context = newContext;               // ← volatile 写 ②
     * }</pre>
     *
     * <p><b>这两个写不是原子的。</b> 每个 {@code volatile} 写自身原子，但<b>两次写之间有窗口</b> ——
     * 此刻读线程可能看到「新词条列表 + 旧自动机」，也可能看到反过来。
     *
     * <p>这正是文档"<b>热更新必须原子替换引用</b>"（单数）要禁止的情形：
     * 被原子替换的应当是<b>「整个词库视图」</b>，而不是几个字段各自替换。
     *
     * <p><b>本重构的修正</b>：把词条列表也并入 {@link WordFilterContext}，
     * 使"版本 / 自动机 / 正则 / 词条列表 / 跳过数"同属一个不可变快照。
     * 这里只持有一个引用，<b>一次替换完成全部切换</b> ——
     * 「词条与自动机不一致」在结构上不可能发生。
     *
     * <p><b>⭐ 为什么用 {@code AtomicReference} 而不仍是 {@code volatile} 字段</b>：
     * 见 {@link WordFilterContext#swap} 的说明 —— 关键是把"原子替换"这件事
     * <b>收敛成一个方法</b>，让原子性不依赖调用方记得写对。
     */
    private final AtomicReference<WordFilterContext> contextRef =
            new AtomicReference<>(WordFilterContext.empty());

    /**
     * 启动时加载词库。
     *
     * <p><b>⚠️ 加载失败不让应用启动失败</b>：词库读不出来时应用仍应能起来
     * （其余功能可用），只是内容检测能力降级，启动日志会打 error。
     * <b>若让启动失败，一次数据库抖动就会导致整个服务不可用，代价过大。</b>
     */
    @PostConstruct
    public void init() {
        try {
            reload();
        } catch (Exception e) {
            log.error("⭐ 启动时加载敏感词库失败，内容检测将不可用（应用继续启动）：{}", e.getMessage(), e);
        }
    }

    // ==================================================================================
    //  检测（核心）
    // ==================================================================================

    /**
     * 检测文本并给出处置结果。
     *
     * <p><b>⭐ 七步执行流程，顺序不可变</b>（《开发流程文档.md》5.3）：
     * 归一化 → contains 扫描 → exact 整段匹配 → 正则 → 拼音 → 取最严重动作 → 处置正文。
     *
     * <p><b>⭐⭐ 为什么在方法开头只读一次 {@code contextRef.get()}</b>：
     * 一次检测必须**全程使用同一个快照**。
     * 若在多处各自 {@code get()}，热更新恰好发生在中间时，
     * 同一次检测就会「用旧自动机扫描、用新正则库判断」——
     * 结果是<b>命中结果与处置动作来自两个不同版本的词库</b>，行为无法解释。
     * <b>把快照取到局部变量，是保证"一次请求一个视图"的关键。</b>
     */
    @Override
    public WordCheckResult check(String text) {
        // ⭐ 全程使用同一个快照（见方法注释：多处 get() 会让一次检测跨越两个版本）
        WordFilterContext ctx = this.contextRef.get();

        WordCheckResult result = new WordCheckResult();
        result.setWordVersion(ctx.version());
        result.setMatches(new ArrayList<>());

        if (text == null || text.isEmpty()) {
            result.setText(text);
            return result;
        }

        // ---- 1. 归一化 ----
        TextNormalizer.Normalized normalized = TextNormalizer.normalize(text);
        result.setNormalizedText(normalized.normalized());

        // 归一化后为空（如输入全是间隔符）→ 视为干净
        if (normalized.isEmpty()) {
            result.setText(text);
            return result;
        }

        // ---- 2. contains 扫描（AC 自动机，O(n) 与词库规模无关）----
        List<MatchResult> hits = new ArrayList<>(ctx.containsAutomaton().match(normalized.normalized()));

        // ---- 3. exact 整段匹配 ----
        //    ⭐⭐ 用 matchExactResult 一次拿到命中（含动作与分类），
        //    而不是"先问是否命中、再反查动作"两次独立遍历 ——
        //    两次遍历一旦分叉，就会出现"命中但查不到动作"，
        //    于是命中被当成无意见，**本该处置的内容被判为干净**。
        //    现在判定与取动作是同一份实现，结构上不可能不一致。
        MatchResult exactHit = ctx.exactAutomaton().matchExactResult(normalized.normalized());
        if (exactHit != null) {
            hits.add(exactHit);
        }

        // ---- 4. 正则词条（无法用自动机表达，只能逐个跑）----
        for (WordFilterContext.RegexEntry re : ctx.regexEntries()) {
            Matcher m = re.pattern().matcher(normalized.normalized());
            while (m.find()) {
                hits.add(new MatchResult(m.group(), m.start(), m.end(),
                        "regex", re.category(), re.action()));
            }
        }

        // ---- 5. 拼音变体扫描 ----
        //    ⭐ 拼音命中的位置在**拼音串**上，与原文下标无对应关系，因此只记录、不参与替换。
        //    ⭐⭐ 处置按来源分级，见下方 letterOrigin。
        //
        //    ⚠️ 去重是必需的：用户直接写了中文「加微信」时，中文路径已命中，
        //       拼音路径也会命中（拼音相同）。必须把拼音键还原成词条原文，
        //       才能识别出"这是同一条词"。
        Set<String> alreadyHitWords = new HashSet<>();
        for (MatchResult h : hits) {
            if (h.word() != null) {
                alreadyHitWords.add(h.word());
            }
        }

        boolean pinyinHit = false;
        String compactPinyin = PinyinConverter.toCompactPinyin(normalized.normalized());
        // ⚠️ 这里**不能**用 "拼音串 == 原文 就跳过" 做短路优化。
        //    反例：文本就是裸拼音 "jiaweixin"（**最典型的规避形态**）——
        //    它没有任何汉字可转换，拼音串与原文完全相同，
        //    一旦短路就会**恰好跳过最该检测的那类输入**。
        //    本方法第一版正是这样漏检的：字母型全部命中不了。
        //    （字表未覆盖的汉字同理：全部原样保留时也会与原文字面相同。）
        if (!compactPinyin.isEmpty()) {
            for (MatchResult p : ctx.pinyinAutomaton().match(compactPinyin)) {
                // 拼音键 → 词条原文（报告与去重都用原文）
                String originalWord = ctx.pinyinKeyToWord().getOrDefault(p.word(), p.word());
                if (alreadyHitWords.contains(originalWord)) {
                    continue;   // ⭐ 字面路径已命中，不重复计
                }

                // ⭐⭐ 判定命中来源（决定处置上限）：
                //    字母型   = 原文里**真的出现了**这串拼音字母（用户主动打拼音规避）
                //    谐音型   = 原文里没有这串字母，是同音汉字转换来的
                //    判据：归一化原文是否直接包含该拼音串 —— 简单、无需额外索引。
                boolean letterOrigin = normalized.normalized().contains(p.word());

                String capped = WordFilterContext.capPinyinAction(p.action(), letterOrigin);
                pinyinHit = true;
                // 位置标记为 -1，明确"不可用于替换"
                hits.add(new MatchResult(originalWord, -1, -1, "pinyin", p.category(), capped));
            }
        }

        result.setPinyinHit(pinyinHit);
        result.setHitCount(hits.size());
        result.setMatches(hits);

        if (hits.isEmpty()) {
            // 无命中 → action 保持 null（与 log 不同，见 DTO 注释）
            result.setText(text);
            return result;
        }

        // ---- 6. 取最严重动作 ----
        result.setAction(determineAction(hits));

        // ---- 7. 处置正文：只对"原文直接命中"的 replace 区间做替换 ----
        result.setText(applyReplace(text, normalized, hits));
        return result;
    }

    /**
     * 词条测试（3.9.5）—— 与 {@link #check} 相同，但语义上强调"返回完整调试信息"。
     *
     * <p>当前实现下两者逻辑一致（{@code check} 也会填 {@code normalizedText}）；
     * 分开是为了将来 {@code check} 若为性能而省略某些字段时，
     * 测试接口仍能给出完整信息 —— <b>管理端调试词条必须看得到归一化结果</b>。
     */
    @Override
    public WordCheckResult test(String text) {
        return check(text);
    }

    /**
     * 取最严重动作：{@code reject > intercept > replace > log}。
     *
     * <p><b>⭐ 为什么"取最严重"而不是"按第一个命中"</b>：
     * 一段话可能同时命中「傻子」（{@code log}）与「约炮」（{@code reject}）。
     * 按第一个命中处置会让结果<b>依赖词条在文本中的出现顺序</b> ——
     * 用户只要把严重词放到后面就能降级处置。这显然不可接受。
     *
     * <p><b>🔒 唯一的严重度定义处</b>：比较用的是
     * {@link WordFilterContext#severityOf}，<b>本类不再自己写一份 if-else 表</b>。
     * 若这里另写一份，两处迟早不一致（比如将来加一档，
     * 只改了一处 → 新档在某些路径上被当成最低级，<b>违规内容被降级放行</b>）。
     *
     * <p><b>⭐⭐ 为什么 null 动作必须"跳过"而不是当作最低级（本方法的一处硬性要求）</b>
     *
     * <p>{@link WordFilterContext#severityOf} 对未知/空动作返回 {@code 0}，
     * 与 {@code log} 同级。若直接把 null 当作"一个候选动作"，会出现这种情况：
     * <ul>
     *   <li>命中列表里先出现一个 {@code action == null} 的项（严重度 0），
     *       它成为初始最优</li>
     *   <li>随后出现一个真正的 {@code log} 项，严重度同样为 0，
     *       因 {@code 0 > 0} 不成立而<b>无法取代</b></li>
     *   <li>结果返回 {@code null} —— 而 {@code null} 在
     *       {@code WordCheckResult.isClean()} 里表示"<b>什么都没命中</b>"</li>
     * </ul>
     * 于是<b>一条明确的 {@code log} 级命中被报告成了"干净"</b>，
     * 运营侧完全看不到它。
     *
     * <p>因此这里把 {@code null} 视为"这条命中没给意见"直接跳过；
     * 只有<b>所有</b>命中都没意见时才返回 {@code null}。
     *
     * @param hits 命中列表（非空；混合 contains / exact / regex / pinyin）
     * @return 最严重动作；所有命中都没有动作时返回 {@code null}
     */
    private String determineAction(List<MatchResult> hits) {
        String worst = null;
        int worstSeverity = -1;
        for (MatchResult h : hits) {
            if (h.action() == null) {
                // ⭐ 跳过"没给意见"的命中，见方法注释的第二个说明：
                //    把它当候选会让后续的 log 无法取代它，最终误报"干净"
                continue;
            }
            int s = WordFilterContext.severityOf(h.action());
            if (s > worstSeverity) {
                worstSeverity = s;
                worst = h.action();
            }
        }
        return worst;
    }

    /**
     * 应用 {@code replace} 处置：把命中区间替换为等长的 {@code *}。
     *
     * <p><b>⭐⭐ 四个关键约束</b>：
     * <ol>
     *   <li><b>只用原文直接命中的区间</b>（{@code start >= 0}）：
     *       拼音命中的位置在拼音文本上，与原文无关，用它替换会把用户文字改坏</li>
     *   <li><b>通过 {@link TextNormalizer.Normalized#toOriginalRange} 还原原文下标</b>：
     *       归一化删除了间隔符，归一化下标 ≠ 原文下标。
     *       直接用归一化下标截取会错位（{@code 傻*逼} 会被替换成 {@code 傻**}} 之类）</li>
     *   <li><b>按起点排序并合并重叠区间</b>：重叠时若不合并，
     *       后一次替换会用到已失效的下标，导致错位</li>
     *   <li><b>替换为等长 {@code *}</b>：保持文本长度不变，
     *       前端字数统计与选区位置都不会错乱</li>
     * </ol>
     *
     * <p><b>⚠️ 只改写 {@code replace} 档的命中</b>：
     * {@code intercept} / {@code reject} 档的处置是"转待审 / 拒绝"，
     * 正文本身不该被改写 —— 审核员需要看到<b>原文</b>才能判断。
     * 若把待审内容的违规词也打码，审核员看到的是被处理过的文本，容易误判。
     *
     * @return 处置后的文本；无需替换时返回<b>原对象</b>（避免无意义的拷贝）
     */
    private String applyReplace(String originalText, TextNormalizer.Normalized normalized,
                                List<MatchResult> hits) {
        List<int[]> ranges = new ArrayList<>();
        for (MatchResult h : hits) {
            if (h.start() < 0) {
                continue;   // 拼音命中：位置不可用于原文替换
            }
            if (!"replace".equals(h.action())) {
                continue;   // 只有 replace 档改写正文
            }
            int[] range = normalized.toOriginalRange(h.start(), h.end());
            if (range != null) {
                ranges.add(range);
            }
        }
        if (ranges.isEmpty()) {
            return originalText;
        }

        ranges.sort((a, b) -> Integer.compare(a[0], b[0]));
        List<int[]> merged = new ArrayList<>();
        for (int[] r : ranges) {
            if (!merged.isEmpty() && r[0] <= merged.get(merged.size() - 1)[1]) {
                int[] last = merged.get(merged.size() - 1);
                last[1] = Math.max(last[1], r[1]);
            } else {
                merged.add(new int[]{r[0], r[1]});
            }
        }

        char[] chars = originalText.toCharArray();
        for (int[] r : merged) {
            int start = Math.max(0, r[0]);
            int end = Math.min(chars.length, r[1]);
            for (int i = start; i < end; i++) {
                chars[i] = '*';
            }
        }
        return new String(chars);
    }

    // ==================================================================================
    //  词库加载与热更新
    // ==================================================================================

    /**
     * 重新加载词库并**原子替换**快照（《开发流程文档.md》5.3 硬性约束）。
     *
     * <p><b>⭐⭐ 两步，顺序不可颠倒</b>：
     * <ol>
     *   <li>在<b>局部变量</b>里构建完整的新快照（此时旧快照仍在正常服务请求）</li>
     *   <li>用 {@link WordFilterContext#swap} 一次性替换引用</li>
     * </ol>
     *
     * <p><b>⚠️ 绝不允许的写法</b>：
     * <ul>
     *   <li>"清空旧词库 → 逐个加入新词条" —— 那期间到达的请求会看到不完整甚至空的词库，
     *       表现为<b>违规内容在这个窗口里全部放行</b></li>
     *   <li>"分多个字段分别赋值" —— 即本类重构前的写法（{@code cachedWords} 与
     *       {@code context} 各写一次），两次写之间读线程会看到<b>词条与自动机不一致</b>。
     *       详见类注释与 {@link WordFilterContext#swap}</li>
     * </ul>
     *
     * <p><b>⭐ 为什么第 1 步要在局部变量里做</b>：只要没走到第 2 步，
     * 旧快照就完全不受影响 —— 构建过程中抛任何异常（比如数据库断连、正则编译失败）
     * 都<b>不会让线上检测能力降级</b>。这是"先构建、后切换"最重要的收益。
     */
    @Override
    public void reload() {
        List<SensitiveWord> words = sensitiveWordMapper.selectList(
                new LambdaQueryWrapper<SensitiveWord>()
                        .eq(SensitiveWord::getEnabled, true));
        String version = computeVersion(words);

        // ---- 第 1 步：构建完整的新快照（旧快照此刻仍在正常服务）----
        //    ⭐ 这里若抛异常，旧快照保持不变，检测能力不受影响
        WordFilterContext newContext = AcAutomatonBuilder.build(words, version);

        // ---- 第 2 步：一次原子替换（词条列表与自动机同时生效）----
        WordFilterContext old = WordFilterContext.swap(contextRef, newContext);
        log.info("词库已热更新：{} → {}（旧快照仍在服务完本轮已开始的检测）",
                old.version(), newContext.version());

        if (newContext.isEmpty()) {
            log.error("⚠️ 敏感词库为空！内容检测将全部放行（无词可匹配）。"
                    + "请检查 sensitive_word 表是否有 enabled=1 的词条");
        }
    }

    @Override
    public String currentVersion() {
        return contextRef.get().version();
    }

    @Override
    public int currentWordCount() {
        return contextRef.get().wordCount();
    }

    @Override
    public int currentPinyinWordCount() {
        return contextRef.get().pinyinWordCount();
    }

    /**
     * 取紧凑拼音形式 —— 供管理端解释「为什么拼音命中了」。
     *
     * <p>见接口注释：把「拼音怎么转换」这个实现细节收敛在引擎内部，
     * 业务代码不必（也不该）直接依赖 {@code PinyinConverter}。
     */
    @Override
    public String pinyinFormOf(String text) {
        return PinyinConverter.toCompactPinyin(text);
    }

    /**
     * 当前生效的词条列表。
     *
     * <p><b>⭐ 直接取自快照</b>（{@code loadedWords()}）而不是另一个缓存字段 ——
     * 它返回的列表与"正在用于匹配的自动机"来自**同一个快照**，
     * 因此"后台显示有某词、但检测不生效"这种排查噩梦不可能发生。
     */
    @Override
    public List<SensitiveWord> snapshotWords() {
        return contextRef.get().loadedWords();
    }

    /**
     * 计算词库版本号：{@code 词条数 : 最大更新时间}。
     *
     * <p><b>⭐ 为什么"数量 + 时间"两样都要</b>：
     * <ul>
     *   <li>只看 {@code MAX(updated_at)}：<b>删除</b>词条不改变最大值，版本号不变
     *       → 删除操作永远不生效</li>
     *   <li>只看 {@code COUNT(*)}：<b>修改</b>词条（数量不变）不改变计数，版本号不变
     *       → 修改永远不生效</li>
     *   <li>两者一起：增、删、改都会改变版本号</li>
     * </ul>
     * <b>这是热更新能否正确触发的关键，漏一个就会出现"改了词库但检测没变"。</b>
     *
     * <p>用内存中已查到的词条计算，不额外查库（省一次往返）。
     */
    private String computeVersion(List<SensitiveWord> words) {
        if (words == null || words.isEmpty()) {
            return "0:0";
        }
        long maxUpdated = 0L;
        for (SensitiveWord w : words) {
            if (w.getUpdatedAt() != null) {
                // 用 epochMilli 而不是 hashCode：hashCode 在不同 JVM 间不稳定，
                // 虽然本项目是单实例，但用明确的时间戳更易读、更可预期
                maxUpdated = Math.max(maxUpdated, w.getUpdatedAt().atZone(
                        java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());
            }
        }
        return words.size() + ":" + maxUpdated;
    }

    /**
     * 从数据库重算版本号（不重建自动机）—— 见接口注释。
     *
     * <p><b>⚠️ 只 select {@code updated_at}</b>：本方法每 60 秒跑一次，
     * 没必要把词条文本也捞出来（词库大时那是几百 KB 的无用传输）。
     *
     * <p><b>⚠️ 查询失败返回 null</b>：让调用方跳过本轮。
     * 若"失败"被当成"版本变了"，一次数据库抖动就会触发重建 ——
     * 而重建需要全量读词库，抖动期间重建失败的概率更高，容易连环失败。
     */
    @Override
    public String currentDbVersion() {
        try {
            List<SensitiveWord> words = sensitiveWordMapper.selectList(
                    new LambdaQueryWrapper<SensitiveWord>()
                            .eq(SensitiveWord::getEnabled, true)
                            .select(SensitiveWord::getUpdatedAt));
            return computeVersion(words);
        } catch (Exception e) {
            log.warn("读取词库版本失败（本轮版本比对跳过）：{}", e.getMessage());
            return null;
        }
    }
}