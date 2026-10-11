package com.campus.treehole.dto.response;

import com.campus.treehole.filter.MatchResult;
import lombok.Data;

import java.util.List;

/**
 * 敏感词检测结果（内部传递用，不直接作为接口响应）。
 *
 * <p><b>⭐ 为什么需要一个专门的返回对象，而不是只返回 {@code String action}</b>：
 * 调用方（发帖 / 评论 / 编辑）要据此决定三件事：
 * <ol>
 *   <li><b>帖子状态</b>：{@code intercept} → {@code pending}，其余 → {@code published}</li>
 *   <li><b>要落库的正文</b>：{@code replace} 命中的区间必须替换为 {@code *}，
 *       因此需要 {@link #text}（处置后的文本），而不只是"有没有命中"</li>
 *   <li><b>写库的词条 ID</b>：命中计数与运营分析需要</li>
 * </ol>
 *
 * <p>只返回一个动作字符串会迫使每个调用方各自再跑一遍检测来拿详情 ——
 * 那是重复计算，且容易出现"两处口径不一致"。
 */
@Data
public class WordCheckResult {

    /**
     * 最严重的命中动作：{@code reject} / {@code intercept} / {@code replace} / {@code log}。
     *
     * <p>{@code null} 表示<b>无命中</b>（正常内容）—— 与 {@code log} 不同：
     * {@code log} 是"命中了但只记录"，{@code null} 是"什么都没命中"。
     */
    private String action;

    /**
     * 处置后的文本 —— <b>应当落库的正文</b>。
     *
     * <p>无 {@code replace} 命中时它与原文**逐字相同**（同一引用），
     * 有 {@code replace} 命中时命中区间已被替换为等长的 {@code *}。
     *
     * <p><b>⚠️ 调用方必须落库这个字段而不是用户传的原文</b>，
     * 否则 {@code replace} 档就形同虚设（词库说要替换，结果原样存了）。
     */
    private String text;

    /** 所有命中（含被替换的与仅记录的），供日志与运营分析 */
    private List<MatchResult> matches;

    /** 命中词条数量 */
    private int hitCount;

    /**
     * 是否由**拼音匹配**命中。
     *
     * <p><b>⭐ 这个标志的作用是"升级处置等级，但不做替换"</b>：
     * 拼音命中的位置是拼音文本上的位置，与原文下标无法对应
     * （见 {@code PinyinConverter} 的说明）。
     * 因此拼音命中只影响"是否转待审 / 拒绝"，<b>不参与"替换哪个区间"的计算</b>——
     * 否则会把用户原文改坏。
     */
    private boolean pinyinHit;

    /** 归一化后的文本（调试与"词条测试"接口 3.9.5 需要展示） */
    private String normalizedText;

    /** 词库版本号（便于排查"这条内容是用哪一版词库判的"） */
    private String wordVersion;

    /** 是否无任何命中 */
    public boolean isClean() {
        return action == null;
    }
}
