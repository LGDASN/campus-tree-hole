package com.campus.treehole.filter;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 敏感词库的**内存快照** —— 不可变，支持热更新的原子替换（《开发流程文档.md》5.3）。
 *
 * <p><b>⭐⭐ 为什么必须是"不可变快照 + 原子替换引用"，而不是"原地修改"</b>：
 * 检测是<b>同步、高频</b>的（每次发帖、评论、编辑都要跑）。
 * 若词库更新时原地修改正在被匹配线程读取的自动机，
 * 会出现"读到一半结构变了"——表现为<b>随机漏匹配或死循环</b>，
 * 而且只在更新的那一瞬间复现，<b>几乎无法排查</b>。
 *
 * <p>正确做法：构建一个**全新的** {@code WordFilterContext}，
 * 再用一次引用赋值（{@code volatile} 写）替换掉旧的。
 * 正在用旧快照的线程把这一轮跑完即可，新旧互不干扰。
 *
 * <p><b>⚠️ 本类不可变</b>：所有字段 {@code final}，列表在构造时拷贝为不可变视图。
 * 匹配方法不做任何写入（命中计数由 Service 侧另行统计，不在这里做）。
 */
public final class WordFilterContext {

    /**
     * 一个正则词条（已预编译）。
     *
     * @param id       词条 ID（用于命中统计）
     * @param pattern  预编译的正则
     * @param source   正则原文（用于回传命中信息）
     * @param category 分类
     * @param action   命中动作
     */
    public record RegexEntry(Long id, Pattern pattern, String source,
                             String category, String action) {
    }

    /** 词库版本号（{@code MAX(updated_at) + COUNT(*)}），用于热更新比对 */
    private final String version;

    /** {@code contains} 词条的自动机 */
    private final AcAutomaton containsAutomaton;

    /** {@code exact} 词条的自动机（语义不同，必须与上面分开） */
    private final AcAutomaton exactAutomaton;

    /** 正则词条（无法用自动机表达） */
    private final List<RegexEntry> regexEntries;

    public WordFilterContext(String version,
                             AcAutomaton containsAutomaton,
                             AcAutomaton exactAutomaton,
                             List<RegexEntry> regexEntries) {
        this.version = version;
        this.containsAutomaton = containsAutomaton;
        this.exactAutomaton = exactAutomaton;
        // ⭐ 拷贝为不可变视图：调用方之后修改原列表不会影响本快照
        this.regexEntries = regexEntries == null ? List.of() : List.copyOf(regexEntries);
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
}
