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
import java.util.List;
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
     * 当前生效的词库快照。
     *
     * <p><b>⭐⭐ 为什么是 {@code volatile} 而不是普通字段</b>：
     * 热更新时由定时任务线程写入新快照，而匹配由大量请求线程读取。
     * {@code volatile} 保证"读到的一定是完整的某个快照"，
     * 而不是"构造到一半的对象"（后者会导致随机漏匹配或死循环）。
     *
     * <p>注意：{@code volatile} 只保证<b>引用可见性</b>，
     * <b>快照本身的不可变性</b>由 {@link WordFilterContext} 的 final 字段保证 —— 两者缺一不可。
     */
    private volatile WordFilterContext context = new WordFilterContext(
            "empty", new AcAutomaton(List.of()), new AcAutomaton(List.of()), List.of());

    /**
     * 最近一次加载的词条（供 {@link #snapshotWords()} 与管理端展示）。
     *
     * <p>同样是 {@code volatile}，与 {@link #context} 一起被替换。
     */
    private volatile List<SensitiveWord> cachedWords = List.of();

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
     */
    @Override
    public WordCheckResult check(String text) {
        WordFilterContext ctx = this.context;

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
        if (ctx.exactAutomaton().matchExact(normalized.normalized())) {
            String exactAction = exactActionOf(ctx, normalized.normalized());
            hits.add(new MatchResult(normalized.normalized(), 0, normalized.normalized().length(),
                    "exact", null, exactAction));
        }

        // ---- 4. 正则词条（无法用自动机表达，只能逐个跑）----
        for (WordFilterContext.RegexEntry re : ctx.regexEntries()) {
            Matcher m = re.pattern().matcher(normalized.normalized());
            while (m.find()) {
                hits.add(new MatchResult(m.group(), m.start(), m.end(),
                        "regex", re.category(), re.action()));
            }
        }

        // ---- 5. 拼音扫描（捕获拼音变体）----
        //    ⭐ 拼音命中的位置与原文下标无法对应，因此**只记录命中、不参与替换定位**。
        //    它只影响"处置等级"，见 determineAction。
        boolean pinyinHit = false;
        String pinyinText = PinyinConverter.toPinyinText(normalized.normalized());
        if (!pinyinText.isEmpty() && !pinyinText.equals(normalized.normalized())) {
            List<MatchResult> pinyinHits = ctx.containsAutomaton().match(pinyinText);
            if (!pinyinHits.isEmpty()) {
                pinyinHit = true;
                // 位置标记为 -1，明确"不可用于替换"
                for (MatchResult p : pinyinHits) {
                    hits.add(new MatchResult(p.word(), -1, -1, "pinyin", p.category(), p.action()));
                }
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
     * 一段话可能同时命中"傻子"（log）与"约炮"（reject）。
     * 按第一个命中处置会让结果<b>依赖词条在文本中的出现顺序</b> ——
     * 用户只要把严重词放到后面就能降级处置。这显然不可接受。
     */
    private String determineAction(List<MatchResult> hits) {
        String worst = null;
        int worstSeverity = -1;
        for (MatchResult h : hits) {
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

    /**
     * 取 {@code exact} 自动机中命中词条的动作。
     *
     * <p>{@code matchExact} 只返回布尔值，命中后需要反查动作。
     * 做法是取"所有覆盖整段文本的 exact 词条中动作最严重的那个"——
     * 理论上可能存在多条同形词条，此时应按最严重处置。
     */
    private String exactActionOf(WordFilterContext ctx, String normalizedText) {
        String action = null;
        int worst = -1;
        for (MatchResult h : ctx.exactAutomaton().match(normalizedText)) {
            if (h.start() == 0 && h.end() == normalizedText.length()) {
                int s = WordFilterContext.severityOf(h.action());
                if (s > worst) {
                    worst = s;
                    action = h.action();
                }
            }
        }
        return action;
    }

    // ==================================================================================
    //  词库加载与热更新
    // ==================================================================================

    /**
     * 重新加载词库并原子替换快照。
     *
     * <p><b>⭐⭐ 原子替换的两步</b>：
     * <ol>
     *   <li>在局部变量里构建<b>完整的新快照</b>（此时旧快照仍在服务请求）</li>
     *   <li>一次性替换引用（{@code volatile} 写）</li>
     * </ol>
     * 绝不允许"清空旧词库 → 逐个加入新词条"这种中间态 ——
     * 那期间到达的请求会看到不完整甚至空的词库。
     */
    @Override
    public void reload() {
        List<SensitiveWord> words = sensitiveWordMapper.selectList(
                new LambdaQueryWrapper<SensitiveWord>()
                        .eq(SensitiveWord::getEnabled, true));
        String version = computeVersion(words);

        // 构建新快照（旧快照此刻仍在正常服务）
        WordFilterContext newContext = AcAutomatonBuilder.build(words, version);

        // ⭐ 原子替换
        this.cachedWords = List.copyOf(words);
        this.context = newContext;

        if (newContext.isEmpty()) {
            log.error("⚠️ 敏感词库为空！内容检测将全部放行（无词可匹配）。"
                    + "请检查 sensitive_word 表是否有 enabled=1 的词条");
        }
    }

    @Override
    public String currentVersion() {
        return context.version();
    }

    @Override
    public int currentWordCount() {
        return context.wordCount();
    }

    @Override
    public List<SensitiveWord> snapshotWords() {
        return cachedWords;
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
}
