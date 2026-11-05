package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 提交举报的响应 —— {@code POST /reports}（3.6.2）。
 *
 * <p>文档示例为 {@code {reportId, status, merged}}；
 * 本实现另加 {@link #crisisIntervention} 与 {@link #helpText}（见下）。
 */
@Data
public class ReportSubmitResponse {

    /** 本次新建的举报记录 ID */
    private Long reportId;

    /** 举报状态（新提交恒为 {@code pending}） */
    private String status;

    /**
     * 是否为**合并计数**（{@code true} 表示该内容此前已有举报，本次未新建审核任务）。
     *
     * <p><b>⭐ 为什么要把这个告诉前端</b>：合并时前端文案可以更克制
     * （"已记录，我们会一并处理"），而不是让用户以为"我这一条又把优先级顶上去了"。
     * <b>让用户理解"合并不是被忽略"，是举报机制可信任的一部分。</b>
     */
    private Boolean merged;

    /**
     * 是否命中**危机干预**（当 {@code reasonCode = self_harm} 时为 {@code true}）。
     *
     * <p><b>⭐⭐ 命中时服务端<b>不会</b>对内容做任何屏蔽或限流</b>（BR-052）——
     * 干预的目标是"让需要帮助的人看到求助途径"，不是"审查用户"。
     * 限制内容只会让真正需要帮助的人<b>失去求助渠道</b>。
     */
    private Boolean crisisIntervention;

    /**
     * 心理援助提示文案（仅 {@code crisisIntervention = true} 时返回）。
     *
     * <p><b>⭐ 为什么由后端给文案</b>：援助渠道与话术会变（学校心理中心电话、热线号码），
     * <b>前端写死就会在号码变更后继续显示旧号码</b> —— 那比不显示更糟。
     */
    private String helpText;
}
