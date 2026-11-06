package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 识别结果列表项 —— {@code GET /ai/labels}（3.10.1）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 本模块同样不含 {@code userId}</h2>
 *
 * <p>它与审核队列共享同一条纪律：审核员只给
 * {@link #anonymousIdentityId}（<b>贴抛身份</b>）与昵称，
 * <b>绝不返回真实账号</b>。由 {@code NoIdentityLeakTest} 自动断言。
 *
 * <h2>⭐ 三个字段值得单独解释</h2>
 *
 * <table border="1">
 *   <caption>为什么这些字段不能省</caption>
 *   <tr><th>字段</th><th>省掉会怎样</th></tr>
 *   <tr>
 *     <td>{@link #emotionSource}</td>
 *     <td><b>无法回答"这个情绪是用户自己选的还是机器猜的"</b> ——
 *         而两者混在一起统计时，<b>情绪分布的数据就不可信了</b>（FR-AI-011）。
 *         例如"焦虑占 40%"，若其中一半是 AI 猜的，这个数字就说明不了任何事</td>
 *   </tr>
 *   <tr>
 *     <td>{@link #provider}</td>
 *     <td><b>没有版本记录的 AI 效果对比没法做</b> ——
 *         审核员想回答"某次误判是不是换了模型之后才出现的"，
 *         就必须能区分"哪条结果出自哪个版本"</td>
 *   </tr>
 *   <tr>
 *     <td>{@link #labels}</td>
 *     <td>只剩一个风险分时，审核员无法判断<b>是哪一类违规</b> ——
 *         而误判往往集中在特定类别（例如 AI 把正常吐槽判成"自伤"）</td>
 *   </tr>
 * </table>
 */
@Data
public class AiLabelResponse {

    /** 识别记录 ID（{@code ai_label.id}） */
    private Long labelId;

    /** {@code post} / {@code comment} */
    private String targetType;

    private Long targetId;

    /**
     * 内容作者的**贴抛匿名身份 ID**。
     *
     * <p>⚠️ 同一用户在不同帖子里的此 ID 不同，<b>无法跨帖关联</b>；
     * 它让审核员能把"同一身份的多条识别结果"放在一起看。
     */
    private Long anonymousIdentityId;

    /** 匿名昵称 */
    private String displayName;

    /**
     * 内容摘要（服务端截断）。
     *
     * <p><b>⭐ 为什么给摘要而不是全文</b>：本接口用于<b>批量复核 AI 判断质量</b>，
     * 一页 20 条若都带全文，响应会明显变重；而"这条判得对不对"通常看开头就能判断。
     * 需要全文时点进审核详情（3.8.2）。
     */
    private String contentPreview;

    /** 识别服务商与版本（如 {@code deepseek}）—— 见类注释 */
    private String provider;

    /** 风险分 0~1 */
    private BigDecimal riskScore;

    /**
     * 命中的标签明细。
     *
     * <p>⚠️ 标签<b>可能没有分数</b>（本项目用大模型做分类，模型只输出"命中了哪些类别"），
     * 此时 {@code score} 为 {@code null} —— 如实反映，不编造逐标签置信度。
     */
    private List<AiLabelVO.LabelItem> labels;

    /** AI 推断的情绪（可为 null） */
    private String emotionGuess;

    /** 情绪标签来源：{@code user} 用户手选 / {@code ai} AI 推断 —— 见类注释 */
    private String emotionSource;

    /** 是否已被人工标记为误判（{} 误判回流的标记位） */
    private Boolean isFalsePositive;

    private LocalDateTime createdAt;
}
