package com.campus.treehole.service;

import com.campus.treehole.dto.response.ReportReasonResponse;

import java.util.List;

/**
 * 举报服务（《接口文档.md》3.6）—— 治理闭环的**入口**。
 *
 * <p><b>当前实现范围</b>：举报理由列表（3.6.1）。提交举报（3.6.2）、我的举报（3.6.3）后续补充。
 *
 * <p><b>⭐ 为什么举报是整个治理体系最重要的一环</b>：
 * 机审（敏感词 + AI）只能拦住"明显违规"的内容，
 * 而<b>校园场景里大量伤害是"看起来正常"的</b> —— 阴阳怪气、孤立某个人的暗语、
 * 私下传播的截图。<b>这些只有当事人才看得出来</b>。
 * 因此举报通道的质量，直接决定治理体系能不能覆盖那部分内容。
 */
public interface ReportService {

    /**
     * 举报理由列表 —— {@code GET /reports/reasons}（3.6.1）。
     *
     * <p><b>⭐⭐ 从后端返回而不是前端写死</b>：
     * <ol>
     *   <li>调整优先级映射（如把某类提升为 {@code urgent}）不用改前端、不用重新发版</li>
     *   <li><b>保证前后端的理由枚举永远一致</b> —— 前端写死最容易出现
     *       "后端加了新理由、前端不显示"，而那条理由恰恰可能是合规要求的</li>
     * </ol>
     *
     * <p><b>⭐ 顺序 = 按默认优先级从高到低</b>：高危理由排在最前，
     * 用户打开弹窗第一眼就能看到「网络霸凌/骚扰」「自伤/自杀倾向」这类选项。
     * （与文档示例的顺序略有不同，见实现类的说明 —— 有意为之。）
     *
     * @return 理由列表（含优先级与危机干预标记）
     */
    List<ReportReasonResponse> listReasons();
}
