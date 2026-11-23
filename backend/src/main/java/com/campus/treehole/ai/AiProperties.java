package com.campus.treehole.ai;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 服务配置 —— 绑定 {@code treehole.ai.*}（见 application.yml）。
 *
 * <p>
 * <b>当前方案：DeepSeek（OpenAI 兼容接口）一个模型同时承担内容识别与暖心回复</b>，
 * 不再区分「内容安全 API」与「大模型 API」两个厂商。
 * 后续若换厂商或上专用内容安全服务，只需改本类字段与 {@code impl/DeepSeekChatApi}，
 * 业务层（{@code AiReplyService} / {@code AiAuditService}）不受影响 ——
 * 这正是接口抽象的意义（《开发流程文档.md》5.5）。
 *
 * <p>
 * <b>安全约定：apiKey 绝不写进仓库。</b> 默认走环境变量 {@code DEEPSEEK_API_KEY}，
 * 或在本机私有的 application-local.yml 里覆盖（该文件已被 .gitignore 排除）。
 *
 * <p>
 * <b>降级铁律（《开发流程文档.md》5.7）：AI 挂掉不阻断发帖。</b>
 * 因此所有开关默认 {@code false}，拿到 Key 后再打开；打开后也必须在业务层 try-catch 降级。
 */
@Data
@Component
@ConfigurationProperties(prefix = "treehole.ai")
public class AiProperties {

    /**
     * 服务商标识（写入 ai_reply.provider / ai_label.provider 字段，如
     * "deepseek/deepseek-flash"）
     */
    private String provider = "deepseek";

    /** DeepSeek OpenAI 兼容接口 base-url（官方文档：https://api.deepseek.com） */
    private String baseUrl = "https://api.deepseek.com";

    /**
     * API Key（走 {@code ${DEEPSEEK_API_KEY:}} 环境变量，或 application-local.yml 覆盖）。
     *
     * <p><b>⚠️ 绝不要把真实 Key 写在本字段的初始值里。</b>
     * 本文件入 git 仓库，写在这里等于把 Key 公开（本项目已发生过一次，
     * 现由 {@code DeepSeekProbeTest#configSanity} 的静态扫描兜住）。正确做法只有两种：
     * <ol>
     *   <li>{@code application.yml} 中写 {@code api-key: ${DEEPSEEK_API_KEY:}}，Key 走环境变量</li>
     *   <li>本机私有的 {@code application-local.yml} 覆盖（该文件已被 .gitignore 排除）</li>
     * </ol>
     */
    private String apiKey = "";

    /**
     * 模型名。
     *
     * <p>
     * <b>⚠️ 必须用 {@code deepseek-flash}，不要写 {@code deepseek-v4-flash}</b> ——
     * 后者是旧模型名，官方已说明"对应模型已下线"，虽仍可调用但会由新模型顶替并按 Flash 计费，
     * 容易造成"以为在用某个版本、实际不是"的混淆。
     */
    private String model = "deepseek-flash";

    /**
     * ⭐ 是否开启思考模式（DeepSeek 默认 {@code enabled}，本项目必须关掉）。
     *
     * <p>
     * <b>为什么必须关</b>：本项目的两个用途都是轻量任务 ——
     * 内容识别是短文本分类，暖心回复是 50 字短文案，都不需要长链条推理。
     * 开启思考模式会先产出一大段 {@code reasoning_content} 再给答案，导致
     * <b>延迟与 token 成本成倍增加</b>，而本项目的硬要求是
     * "AI 超时 5s 不阻塞发帖"（《开发流程文档.md》5.7、T-AI-004）。
     *
     * <p>
     * 默认 {@code false}（即向接口传 {@code thinking.type=disabled}）。
     * 若将来要做"深度分析帖子情绪成因"之类复杂任务，再单独为那个调用打开。
     */
    private boolean thinkingEnabled = false;

    // ==================== 内容识别（audit） ====================

    /** 内容识别开关（默认关） */
    private boolean auditEnabled = false;

    /** 风险分阈值：≥ 该值则补建审核任务（0~1） */
    private double auditThreshold = 0.7;

    /**
     * ⭐ AI 自动处置开关（默认开）。
     *
     * <p>开启后，风险分达到 {@link #autoBlockThreshold} 的内容会在**发布后立即被自动限制**
     * （状态置 {@code blocked}、暂停 TTL、通知作者、写审计日志），
     * 并保留一条 urgent 人工任务供复核 —— 审核员点 {@code pass} 即可恢复。
     *
     * <p><b>为什么敢默认开</b>：自动处置只改状态、**不删数据**，且一定留人工复核任务；
     * 它是"宁可先限制、事后纠正"的保守策略，而不是"AI 定罪"。
     * 若要完全交人工，把它设为 {@code false} 即可（只建任务、不自动屏蔽）。
     */
    private boolean autoBlockEnabled = true;

    /**
     * 自动屏蔽阈值（0~1，默认 0.9）：风险分 ≥ 该值才自动限制。
     *
     * <p><b>为什么必须高于 {@link #auditThreshold}</b>：0.7 是"可疑、请人看"，
     * 0.9 才是"严重到不能等"。两档之间的内容只建任务、保持可见 ——
     * <b>自动处置的门槛一旦和"可疑"同档，误判就会直接变成用户可见的"帖子莫名消失"。</b>
     */
    private double autoBlockThreshold = 0.9;

    /** 内容识别超时（毫秒） */
    private int auditTimeoutMs = 5000;

    /** 内容识别单次最大输出 token（防模型啰嗦导致超时；识别结果是一小段 JSON，512 足够） */
    private int auditMaxTokens = 512;

    // ==================== 暖心回复（reply） ====================

    /** 暖心回复开关（默认关） */
    private boolean replyEnabled = false;

    /** 暖心回复超时（毫秒） */
    private int replyTimeoutMs = 8000;

    /** 暖心回复单次最大输出 token（要求 50 字以内，256 足够，同时能兜住模型偶发啰嗦） */
    private int replyMaxTokens = 256;

    /** 每日生成回复上限（防刷额度） */
    private int replyDailyLimit = 200;

    /**
     * 兜底模板（AI 失败时的预置文案，FR-AI-004）。
     *
     * <p><b>⭐ 为空表示"使用内置的按情绪分类模板"</b>（见 {@code AiReplyTemplates}）——
     * 这样默认状态就有文案可用，运营不配置也不会出现空白页。
     *
     * <p>⚠️ 由管理端 {@code PUT /ai/config} 修改，<b>存内存</b>：
     * 改后立即生效，重启回到 {@code application.yml} / 内置值。
     * 持久化需要新增配置表（本次未做，已如实记录在接口文档）。
     */
    private java.util.List<String> fallbackTemplates = new java.util.ArrayList<>();

    /**
     * 启动时的默认值快照 —— 供管理端「恢复默认配置」使用。
     *
     * <p><b>⭐ 为什么不直接写一份新的默认值常量</b>：默认值来自
     * {@code application.yml} / {@code application-local.yml}，写成 Java 常量等于
     * <b>在代码里再维护一份</b>，迟早和配置文件不一致。这里在 Bean 初始化完成后抄一份，
     * 之后无论管理端怎么改，都能准确回到"这台机器启动时的配置"。
     */
    private transient Defaults defaults;

    /** 记录"同一个进程内、配置被第一次读取时"的初值 */
    @PostConstruct
    void captureDefaults() {
        if (defaults == null) {
            defaults = new Defaults(this);
        }
    }

    /** 恢复为启动时的默认配置（仅内存，重启后本来也会回到 yml 值） */
    public void resetToDefaults() {
        Defaults d = defaults;
        if (d == null) {
            return;
        }
        this.auditEnabled = d.auditEnabled;
        this.auditThreshold = d.auditThreshold;
        this.auditTimeoutMs = d.auditTimeoutMs;
        this.auditMaxTokens = d.auditMaxTokens;
        this.autoBlockEnabled = d.autoBlockEnabled;
        this.autoBlockThreshold = d.autoBlockThreshold;
        this.replyEnabled = d.replyEnabled;
        this.replyTimeoutMs = d.replyTimeoutMs;
        this.replyMaxTokens = d.replyMaxTokens;
        this.replyDailyLimit = d.replyDailyLimit;
        this.fallbackTemplates = new ArrayList<>(d.fallbackTemplates);
    }

    /** 仅恢复审核阈值（参数中心的「恢复默认」用它，避免把 AI 其它开关一起重置） */
    public void resetAuditThresholdToDefault() {
        if (defaults != null) {
            this.auditThreshold = defaults.auditThreshold;
        }
    }

    /** 启动时的审核阈值（参数中心「恢复默认」需要） */
    public double defaultAuditThreshold() {
        return defaults == null ? auditThreshold : defaults.auditThreshold;
    }

    /** 默认值快照（不可变拷贝；不参与 JSON 序列化） */
    private static final class Defaults {
        private final boolean auditEnabled;
        private final double auditThreshold;
        private final int auditTimeoutMs;
        private final int auditMaxTokens;
        private final boolean autoBlockEnabled;
        private final double autoBlockThreshold;
        private final boolean replyEnabled;
        private final int replyTimeoutMs;
        private final int replyMaxTokens;
        private final int replyDailyLimit;
        private final List<String> fallbackTemplates;

        private Defaults(AiProperties p) {
            this.auditEnabled = p.auditEnabled;
            this.auditThreshold = p.auditThreshold;
            this.auditTimeoutMs = p.auditTimeoutMs;
            this.auditMaxTokens = p.auditMaxTokens;
            this.autoBlockEnabled = p.autoBlockEnabled;
            this.autoBlockThreshold = p.autoBlockThreshold;
            this.replyEnabled = p.replyEnabled;
            this.replyTimeoutMs = p.replyTimeoutMs;
            this.replyMaxTokens = p.replyMaxTokens;
            this.replyDailyLimit = p.replyDailyLimit;
            this.fallbackTemplates = p.fallbackTemplates == null
                    ? List.of() : new ArrayList<>(p.fallbackTemplates);
        }
    }

    /**
     * 实际生效的自动处置阈值。
     *
     * <p><b>⭐ 为什么不在改人工阈值时强行改写 {@code autoBlockThreshold}</b>：
     * 那会让"改 A 却悄悄改了 B"，审计快照里出现用户没操作过的字段。
     * 这里用 {@code max(自动阈值, 人工阈值)} 保证「自动处置永远不比人工审核更宽松」，
     * 配置项本身保持用户填写的原值。
     */
    public double effectiveAutoBlockThreshold() {
        return Math.max(autoBlockThreshold, auditThreshold);
    }

    /** 是否已配置 API Key（测试与业务层判断"是否真的去调 AI"的依据） */
    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** provider 与 model 的拼接标识，写入数据库 provider 字段 */
    public String providerTag() {
        return provider + "/" + model;
    }
}
