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
    /**
     * 提交举报 —— {@code POST /reports}（3.6.2）。
     *
     * <p><b>⭐⭐⭐ 合并靠唯一索引，不靠"先查后插"</b>：
     * {@code audit_task} 上的 {@code uk_target_source} 保证"同一内容同一来源只有一个任务"。
     * 新举报进来时<b>直接尝试插入</b>，冲突（{@code DuplicateKeyException}）就说明已有任务，
     * 此时<b>只把 {@code post.report_count + 1}，不新建任务</b>。
     *
     * <p>若写成"先 SELECT 有没有待处理任务，没有就 INSERT"，
     * <b>两个用户同时举报会产生两个任务</b> —— 这不是"可能"，是并发下必然出现的重复。
     * 而重复任务会让审核员看到同一内容排两次队，也让"举报数"这个信号失真。
     *
     * <p><b>⭐⭐ {@code uk_reporter_target} 防同一人反复举报</b>（BR-031）：
     * 同一人对同一目标只能举报一次。否则<b>一个用户狂点举报就能把任意内容顶上 urgent</b> ——
     * 那是最容易被滥用的机制，也是举报系统最常见的漏洞。
     *
     * <p><b>⭐⭐ {@code self_harm} 的额外处理</b>（BR-052）：
     * 命中时<b>不对内容做任何屏蔽或限流</b>，而是返回心理援助提示文案 ——
     * 干预的目标是"让用户看到求助途径"，不是"审查用户"。
     *
     * @param reporterId 举报人（来自登录态，<b>绝不接受客户端传入</b>）
     * @param request    举报内容
     * @return 举报 ID + 是否合并 + 是否危机干预
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 20001} 频率超限 · {@code 20002} 目标已销毁/删除 ·
     *         {@code 20004} 重复举报 · {@code 10001} 参数非法
     */
    com.campus.treehole.dto.response.ReportSubmitResponse submitReport(
            Long reporterId, com.campus.treehole.dto.request.ReportRequest request);
    /**
     * 我的举报 —— {@code GET /reports/mine}（3.6.3）。
     *
     * <p><b>⭐⭐⭐ 本方法最重要的约束：{@code handleResult} 只给"对内容的处理结论"，
     * 不给"对被举报人的处罚细节"</b>（FR-REPORT-004）。
     *
     * <p>可以告诉举报人「已屏蔽该内容」，但不能告诉「该用户被封禁 7 天」——
     * 后者属于对第三方的处置信息。**这个边界不写清楚，实现时最容易顺手全返回**：
     * 数据就在 {@code audit_task} 里，多查一个字段不会报错、也不会让任何测试失败。
     *
     * @param reporterId 举报人（来自登录态）
     * @param status     状态筛选（可空）
     * @param cursor     游标（上一页最后一条 {@code reportId}），首页传 {@code null}
     * @param size       每页条数，默认 10、最大 50
     * @return 游标分页的举报列表
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 状态取值非法 / {@code size}、{@code cursor} 非法
     */
    com.campus.treehole.common.result.CursorResult<com.campus.treehole.dto.response.ReportItemResponse> listMyReports(
            Long reporterId, String status, Long cursor, Integer size);
}