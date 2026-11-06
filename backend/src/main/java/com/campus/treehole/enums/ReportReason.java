package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 举报理由 —— 对应 {@code report.reason_code}（9 类）
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>⭐ 理由决定审核优先级</b>：{@link #defaultPriority()} 是举报进队列时的
 * 初始优先级（可在 Service 层按内容实际情况调整）。
 * 若不加区分，一条"广告"举报和一条"霸凌"举报会排在同一个位置 —— 这是治理体系最容易失效的地方。
 *
 * <p><b>⭐ 三个高危理由必须给前端视觉提示</b>（FR-REPORT-002）：
 * {@link #BULLYING}、{@link #SELF_HARM}、{@link #PRIVACY}。
 * 用户选错理由会直接导致优先级排错，因此前端要在选择时明确说明各自适用场景。
 */
@Getter
public enum ReportReason {

    /** 辱骂攻击 */
    ABUSE("abuse", "人身攻击/辱骂", AuditPriority.HIGH),

    /** 校园霸凌 —— ⭐高危，需最快响应 */
    BULLYING("bullying", "网络霸凌/骚扰", AuditPriority.URGENT),

    /** 色情低俗 */
    PORN("porn", "色情低俗", AuditPriority.HIGH),

    /** 广告营销 */
    AD("ad", "广告营销", AuditPriority.MEDIUM),

    /** 谣言不实 */
    RUMOR("rumor", "虚假信息/谣言", AuditPriority.HIGH),

    /** 涉及政治 —— ⭐高危，合规红线 */
    POLITICS("politics", "涉政违法", AuditPriority.URGENT),

    /** 泄露隐私 —— ⭐高危，且不可逆（信息一旦扩散无法收回） */
    PRIVACY("privacy", "泄露他人隐私", AuditPriority.URGENT),

    /** 自伤倾向 —— ⭐高危，触发危机干预流程 */
    SELF_HARM("self_harm", "自伤/自杀倾向", AuditPriority.URGENT),

    /** 其他 */
    OTHER("other", "其他", AuditPriority.MEDIUM);

    private final String code;
    private final String label;

    /** 举报进队列时的默认优先级 */
    private final AuditPriority defaultPriority;

    ReportReason(String code, String label, AuditPriority defaultPriority) {
        this.code = code;
        this.label = label;
        this.defaultPriority = defaultPriority;
    }

    /**
     * 是否为高危理由 —— 前端据此做视觉提示，后端据此决定是否立即通知审核员。
     *
     * <p>高危 = 默认优先级为 {@link AuditPriority#URGENT}。
     */
    public boolean isHighRisk() {
        return defaultPriority == AuditPriority.URGENT;
    }

    /**
     * 是否触发危机干预流程。
     *
     * <p><b>⭐ 危机干预的特殊处理（FR-COMP-008）</b>：命中本理由时
     * <b>不对内容做任何限制</b>，而是向举报人（或内容作者）展示心理援助资源 ——
     * 因为限制内容会让真正需要帮助的人失去求助渠道。
     */
    public boolean triggersCrisisIntervention() {
        return this == SELF_HARM;
    }

    public static ReportReason fromCode(String code) {
        for (ReportReason v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
