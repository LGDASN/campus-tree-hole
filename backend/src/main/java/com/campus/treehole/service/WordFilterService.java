package com.campus.treehole.service;

import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.SensitiveWord;

import java.util.List;

/**
 * 敏感词检测服务（FR-WORD）—— <b>全站唯一的内容检测入口</b>。
 *
 * <p><b>⭐⭐ 硬约束（《项目结构文档.md》第四章第 1 条）</b>：
 * 任何地方要判断文本是否违规，<b>只允许调 {@link #check(String)}</b>，
 * 不允许在各自 Service 里手写关键词遍历。
 * 违规判定的口径只能有一处实现 —— 否则"发帖能过、评论不能过"这类不一致迟早出现。
 *
 * <p><b>词库热更新</b>：词库变更只由 {@link #reload()} 处理（或定时任务触发），
 * 构建**新的**快照后原子替换引用，<b>不原地修改</b>正在被读取的自动机。
 */
public interface WordFilterService {

    /**
     * 检测文本并给出处置结果。
     *
     * <p><b>⭐ 执行流程（《开发流程文档.md》5.3，顺序不可变）</b>：
     * <ol>
     *   <li>归一化待检文本（全角→半角、去间隔符、小写）</li>
     *   <li>在 {@code contains} 自动机上扫描（O(n)，与词库规模无关）</li>
     *   <li>在 {@code exact} 自动机上做整段精确匹配</li>
     *   <li>跑正则词条</li>
     *   <li>拼音文本再扫一遍（捕获拼音变体）</li>
     *   <li>取最严重动作：{@code reject > intercept > replace > log}</li>
     *   <li>按 {@code replace} 命中的区间处置正文（<b>只对原文直接命中做替换</b>）</li>
     * </ol>
     *
     * @param text 待检文本（用户原文）
     * @return 检测结果；{@code text} 为空时返回"无命中"的干净结果
     */
    WordCheckResult check(String text);

    /**
     * 词条测试 —— 对应 {@code POST /words/test}（3.9.5），供管理端调试词条。
     *
     * <p>与 {@link #check} 的区别：会额外返回<b>归一化后的文本</b>与命中的位置，
     * 便于管理员判断"为什么这个词没命中"（多半是归一化后与词条不一致）。
     */
    WordCheckResult test(String text);

    /**
     * 重新加载词库并**原子替换**内存快照（热更新）。
     *
     * <p><b>⭐ 为什么必须原子替换</b>：检测是同步高频的。
     * 若原地修改正在被读取的自动机，会出现"读到一半结构变了"——
     * 表现为随机漏匹配或死循环，且只在更新瞬间复现，几乎无法排查。
     *
     * <p><b>⚠️ 加载失败时保留旧快照</b>：宁可继续用旧词库，也不能让检测能力归零。
     */
    void reload();

    /**
     * 当前内存中生效的词库版本号。
     *
     * <p>用于定时任务比对"是否需要重建"（{@code MAX(updated_at) + COUNT(*)}）。
     */
    String currentVersion();

    /** 当前生效的词条数量（管理端展示与启动自检用） */
    int currentWordCount();

    /**
     * 当前参与**拼音变体检测**的词条数（覆盖度自检用）。
     *
     * <p><b>⭐ 为什么要单独暴露这个数字</b>：拼音变体的覆盖取决于两个条件 ——
     * ① 词条的每个字都在拼音字表里；② 拼音长度达标。
     * 只要有一条不满足，<b>该词的拼音变体就会静默漏检</b>（字面检测照常工作）。
     *
     * <p>把「实际参与拼音检测的词条数」暴露出来，运维才能回答
     * <b>「我的词库有多少条真的能抓拼音变体」</b>——
     * 否则漏检是完全不可观测的，而「静默失效」正是治理场景最危险的事。
     */
    int currentPinyinWordCount();

    /**
     * 取某个词条（或任意文本）的**紧凑拼音形式** —— 用于管理端解释「为什么拼音命中了」。
     *
     * <p><b>⭐ 为什么这个方法属于本接口，而不是让调用方直接用 {@code PinyinConverter}</b>
     *
     * <p>「拼音怎么转换」是<b>引擎的实现细节</b>（用空格分隔、去空格、字表覆盖范围……）。
     * 若管理端代码直接调 {@code PinyinConverter}，就绕过了统一入口 ——
     * 而"绕开统一入口"正是本项目 {@code WordFilterSingleEntryTest} 规则②要禁止的事。
     *
     * <p>本方法把这件事<b>收敛回接口</b>：调用方只表达"我要这个词的拼音形式"，
     * 不关心它是怎么算出来的。将来拼音实现换成完整字表/第三方库，
     * 调用方一行都不用改。
     *
     * <p><b>⚠️ 返回的是"匹配用的形式"</b>（无空格、小写），
     * 与 {@code POST /words/test}（3.9.5）里 {@code matchedForm} 对拼音命中的展示一致 ——
     * 管理员据此能把"命中的拼音"与"词条的拼音"直接对照。
     *
     * @param text 词条或文本（{@code null} 返回空串）
     * @return 紧凑拼音（去掉空格）；未收录的字原样保留
     */
    String pinyinFormOf(String text);

    /**
     * 取当前生效的词条快照（管理端列表 / 导出用）。
     *
     * <p><b>⚠️ 返回的是内存快照，不是数据库实时查询</b>：
     * 它反映"检测实际用的词库"，与数据库可能有最长 60 秒的延迟
     * （定时任务比对间隔）。管理端若要看"最新入库的词条"应直接查库。
     */
    List<SensitiveWord> snapshotWords();

    /**
     * 从**数据库**重新计算当前词库版本号（{@code 词条数:最大更新时间epochMilli}），
     * <b>但不重建自动机</b>。
     *
     * <p><b>⭐⭐ 为什么需要"只算版本"这个能力</b>：定时任务每 60 秒比对一次
     * "内存里的版本"与"库里的版本"（《开发流程文档.md》5.8）。
     * 若每次都调 {@link #reload()} 再比较，等于<b>每分钟重建一次 AC 自动机</b> ——
     * 白耗 CPU 与内存，词库大时还会周期性 GC 抖动。
     *
     * <p>因此拆成两步：<b>先便宜地算版本 → 不一致才重建</b>。
     *
     * <p><b>⚠️ 口径必须与 {@link #currentVersion()} 完全一致</b>：
     * 两者都由同一段 {@code computeVersion} 逻辑产出。
     * 若口径不一致，会出现"永远不相等 → 每分钟都 reload"这种最坏结果
     * （不会报错，只会让服务慢慢变卡）。
     *
     * @return 数据库侧版本号；空库为 {@code "0:0"}；查询失败时返回 {@code null}
     *         （调用方应视为"无法判断，跳过本轮"，而不是"版本变了"）
     */
    String currentDbVersion();
}