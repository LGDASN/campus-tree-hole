package com.campus.treehole.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 修改 AI 配置 —— {@code PUT /ai/config}（3.10.4）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 全部字段可选 = 部分更新语义</h2>
 *
 * <p>前端可能只想关掉识别开关（{@code {"auditEnabled": false}}），
 * 不该被迫把整份配置回传 —— 那有<b>把别的字段改回默认值</b>的风险
 * （用户只改了开关，却因为没传阈值而把阈值重置了）。
 *
 * <p><b>⚠️ 未传 = 不改</b>（不是"改成 null"）。
 *
 * <h2>⭐⭐ 为什么每个字段都有上下界</h2>
 *
 * <p>这些值直接决定<b>多少内容会被转人工</b>与<b>AI 会消耗多少额度</b>：
 * <ul>
 *   <li>阈值传 {@code 0} → 所有内容 ≥ 0 都转人工 → <b>审核队列瞬间爆炸</b></li>
 *   <li>阈值传 {@code 1} → 永远不转人工 → <b>违规内容全部漏放</b></li>
 *   <li>超时传 {@code 0} → 每次调用立即超时 → AI 功能等于关闭，但日志会被 warn 刷满</li>
 *   <li>超时传 {@code 60000} → AI 变慢时把异步线程池占满</li>
 *   <li>日限额传 {@code 999999} → 等于没限额</li>
 * </ul>
 * <b>一个手滑就能造成的后果，必须由校验拦住。</b>
 */
@Data
public class AiConfigRequest {

    /** AI 内容识别总开关（不传 = 不改） */
    private Boolean auditEnabled;

    /**
     * 风险分阈值，0.1~1.0。
     *
     * <p>⚠️ 下界取 0.1 而不是 0：0 会让<b>所有内容都转人工</b>，实际是把审核队列打爆。
     */
    @DecimalMin(value = "0.1", message = "auditThreshold 不能小于 0.1（否则所有内容都会转人工）")
    @DecimalMax(value = "1.0", message = "auditThreshold 不能大于 1.0（否则永远不转人工）")
    private BigDecimal auditThreshold;

    /**
     * 识别调用读超时（1000~10000ms）。
     *
     * <p>⚠️ 上限 10s：再长会让异步线程池被慢调用占满。
     */
    @Min(value = 1000, message = "auditTimeoutMs 不能小于 1000")
    @Max(value = 10000, message = "auditTimeoutMs 不能大于 10000")
    private Integer auditTimeoutMs;

    /** AI 自动处置开关（不传 = 不改）。关闭后只建人工任务，内容保持可见。 */
    private Boolean autoBlockEnabled;

    /**
     * 自动处置阈值（0.1~1.0）。
     *
     * <p><b>⭐⭐ 必须 ≥ {@code auditThreshold}</b>：这条跨字段约束在
     * {@code AiServiceImpl.updateConfig} 里校验 —— 两档阈值分别表示
     * "多可疑要请人看"与"多严重不能等"，自动处置门槛更低会让可疑内容直接被屏蔽。
     */
    @DecimalMin(value = "0.1", message = "autoBlockThreshold 不能小于 0.1")
    @DecimalMax(value = "1.0", message = "autoBlockThreshold 不能大于 1.0")
    private BigDecimal autoBlockThreshold;

    /** AI 暖心回复总开关（不传 = 不改） */
    private Boolean replyEnabled;

    /** 回复调用读超时（1000~15000ms；回复比识别可以宽松些） */
    @Min(value = 1000, message = "replyTimeoutMs 不能小于 1000")
    @Max(value = 15000, message = "replyTimeoutMs 不能大于 15000")
    private Integer replyTimeoutMs;

    /**
     * 暖心回复日限额（0~10000）。
     *
     * <p>{@code 0} 表示不限额 —— 语义已在文档中明确，因此这里允许 0。
     */
    @Min(value = 0, message = "replyDailyLimit 不能为负数")
    @Max(value = 10000, message = "replyDailyLimit 不能大于 10000")
    private Integer replyDailyLimit;

    /**
     * 兜底模板（最多 5 条，每条 ≤100 字）。
     *
     * <p><b>⭐ 为什么限制 100 字</b>：与 {@code ai_reply.content} 的<b>展示</b>约束一致 ——
     * 兜底模板太长会在气泡里显示不下，<b>反而更难看</b>。
     *
     * <p>⚠️ 传空数组表示"清空自定义模板，回退到内置模板"。
     */
    @Size(max = 5, message = "兜底模板最多 5 条")
    private List<@Size(max = 100, message = "单条兜底模板不能超过 100 字") String> fallbackTemplates;
}
