package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * AI 运行时配置 —— {@code GET /ai/config}（3.10.3）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 本响应<b>刻意不含 {@code apiKey}</b>（连脱敏形式都不给）</h2>
 *
 * <p>只返回 {@link #apiKeyConfigured} 这个布尔值。
 *
 * <p><b>为什么不回显哪怕 {@code sk-****abcd} 这样的脱敏值</b>：
 * <ol>
 *   <li><b>脱敏只是"看起来安全"</b>：前后缀往往足以缩小暴力枚举范围，
 *       而 key 一旦泄露，攻击者可以直接消耗你的额度（甚至被用来跑违规内容）</li>
 *   <li><b>前端没有使用它的场景</b>：管理页只需要知道"配没配"，
 *       配了显示"已配置"，没配显示"未配置，请设置环境变量"</li>
 *   <li><b>日志与浏览器缓存的风险</b>：只要回显一次，它就可能出现在
 *       网络面板、代理日志、截图里</li>
 * </ol>
 * <b>密钥的生命周期应当完全在部署侧（环境变量），而不是在管理界面里。</b>
 *
 * <h2>⭐ 配置化的第一目的是"能关掉"</h2>
 *
 * <p>{@link #auditEnabled} / {@link #replyEnabled} 两个开关让运营在 AI 出问题时
 * <b>一键停用而不需要改代码重启</b>。答辩现场若 AI 不可用，直接关掉即可演示
 * 「AI 是增强而非依赖」。
 */
@Data
public class AiConfigResponse {

    /** AI 内容识别总开关 */
    private Boolean auditEnabled;

    /**
     * 风险分阈值（0.1~1.0），≥ 阈值转人工审核。
     *
     * <p><b>⭐ 阈值不宜过低</b>：过低会让大量正常内容被转人工，<b>审核量爆炸</b>；
     * <b>也不宜过高</b>：会漏掉违规内容。0.7 是保守起点，上线后按误判率调整。
     */
    private BigDecimal auditThreshold;

    /** 识别调用读超时（毫秒） */
    private Integer auditTimeoutMs;

    /**
     * AI 自动处置开关。
     *
     * <p>开启后，风险分 ≥ {@link #autoBlockThreshold} 的内容会在发布后立即被<b>限制展示</b>
     * （并留一条 urgent 人工复核任务）。<b>只改状态、不删数据</b>，审核员点通过即可恢复。
     */
    private Boolean autoBlockEnabled;

    /**
     * 自动处置阈值（0.1~1.0，且必须 ≥ {@link #auditThreshold}）。
     *
     * <p>两档阈值回答两个不同的问题：{@link #auditThreshold} 是"多可疑要请人看"，
     * 本字段是"多严重不能等"。自动处置门槛一旦低于人工阈值，
     * "可疑"就会直接变成用户可见的"帖子莫名消失"。
     */
    private BigDecimal autoBlockThreshold;

    /** AI 暖心回复总开关 */
    private Boolean replyEnabled;

    /** 回复调用读超时（毫秒） */
    private Integer replyTimeoutMs;

    /**
     * 暖心回复日限额。
     *
     * <p><b>⭐ 为什么需要限额</b>：暖回复是消耗 token 的功能，
     * 设日限额防止额度被刷爆（例如某次负面内容集中爆发时被一夜用完）。
     *
     * <p>{@code 0} 表示不限额。
     */
    private Integer replyDailyLimit;

    /** 服务商标识与版本（用于回溯"某次误判是不是换了模型之后出现的"） */
    private String provider;

    /**
     * 兜底模板列表（AI 失败时的预置文案，FR-AI-004）。
     *
     * <p><b>⭐ 为什么放在配置里而不是写死代码</b>：运营可调整；
     * 更重要的是<b>保证演示时页面上不是空白</b>。
     *
     * <p>⚠️ 为空表示"使用内置的按情绪分类模板"。
     */
    private List<String> fallbackTemplates;

    /**
     * 是否已配置 API Key —— <b>只给这个布尔值，不给 key 本身</b>（见类注释）。
     */
    private Boolean apiKeyConfigured;
}
