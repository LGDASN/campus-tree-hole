package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 举报理由项 —— {@code GET /reports/reasons}（3.6.1）。
 *
 * <hr>
 *
 * <h2>⭐ 为什么优先级要跟着理由一起返回</h2>
 *
 * <p>举报弹窗上可以给高危理由加视觉提示（如"网络霸凌"标红），
 * <b>引导用户选对理由</b> —— 而这不是锦上添花：
 *
 * <p><b>理由选错会直接导致审核优先级排错</b>，
 * 高危内容被当普通举报处理，等轮到它时可能已经造成伤害。
 *
 * <h2>⭐ 为什么还要 {@link #crisisIntervention}</h2>
 *
 * <p>{@code self_harm} 不是普通违规 —— 命中它时<b>不对内容做任何限制</b>
 * （限制会让真正需要帮助的人失去求助渠道），而是<b>展示心理援助资源</b>（FR-COMP-008）。
 *
 * <p>前端必须知道"哪一个理由会触发危机干预"，
 * 否则它只能把该行为硬编码成 {@code if (code === 'self_harm')} ——
 * <b>那正是本接口存在的意义所在：把这类规则收回后端</b>。
 * 将来若要新增"涉及未成年人"等需要特殊处理的理由，前端一行都不用改。
 */
@Data
public class ReportReasonResponse {

    /**
     * 理由编码（存库用，如 {@code bullying}）。
     *
     * <p>⚠️ 它是 {@code report.reason_code} 的取值，<b>一旦上线不可改名</b> ——
     * 改编码会让历史举报数据的统计断开。要调整表述请改 {@link #name}。
     */
    private String code;

    /** 理由名称（给用户看，可随运营口径调整） */
    private String name;

    /**
     * 该理由对应的**默认审核优先级**：{@code urgent} / {@code high} / {@code medium} / {@code low}。
     *
     * <p>只做前端视觉提示用；真正的优先级由后端在建任务时决定
     * （{@code audit_task.priority}），前端不应据此自行决定提交参数。
     */
    private String priority;

    /**
     * 是否触发**危机干预**（当前仅 {@code self_harm} 为 {@code true}）。
     *
     * <p>为 {@code true} 时，前端应展示心理援助资源，<b>且不得提示"已举报成功、内容将被处理"</b> ——
     * 因为这类内容不会被限制。
     */
    private Boolean crisisIntervention;
}
