package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.ReportReasonResponse;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.dto.request.ReportRequest;
import com.campus.treehole.dto.response.ReportSubmitResponse;
import com.campus.treehole.security.UserContext;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.ReportItemResponse;
import org.springframework.web.bind.annotation.RequestParam;
import com.campus.treehole.service.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 举报接口（《接口文档.md》3.6）。
 *
 * <p><b>当前实现范围</b>：举报理由列表（3.6.1）。提交举报（3.6.2）、我的举报（3.6.3）后续补充。
 *
 * <p><b>⚠️ 类级 {@code @RequireLogin}</b>：举报需要知道"谁举报的"（一人一内容只能举报一次），
 * 因此必须登录；但<b>举报人身份对被举报方永久不可见</b>（BR-030）。
 *
 * <p><b>⚠️ 本类不写类级 {@code @RequestMapping}</b>：与项目其它控制器一致。
 */
@Slf4j
@Tag(name = "07. 举报", description = "举报理由 / 提交举报 / 我的举报")
@RestController
@RequiredArgsConstructor
@RequireLogin
public class ReportController {

    private final ReportService reportService;

    /**
     * 举报理由列表 —— {@code GET /reports/reasons}（3.6.1）。
     */
    @Operation(summary = "举报理由列表",
            description = """
                    返回举报理由选项（9 类）及各自的默认优先级，供前端渲染举报弹窗。

                    **⭐⭐ 理由列表从后端返回，不在前端写死**：
                    ① 调整优先级映射（如把某类提升为 `urgent`）不用改前端、不用重新发版；
                    ② **保证前后端的理由枚举永远一致** —— 前端写死最容易出现
                    「后端加了新理由、前端不显示」，而那条理由恰恰可能是合规要求的。

                    **⭐ `priority` 一并返回**：举报弹窗上可以给高危理由加视觉提示
                    （如「网络霸凌」标红），**引导用户选对理由**。
                    理由选错会直接导致审核优先级排错，**高危内容被当普通举报处理**。

                    **⭐ `crisisIntervention`**：`self_harm` 为 `true` 时命中危机干预
                    （FR-COMP-008）—— **不对内容做任何限制**，而是展示心理援助资源，
                    因为限制内容会让真正需要帮助的人失去求助渠道。
                    前端据这个标记决定「是否展示援助资源」与「是否提示内容将被处理」，
                    **不必硬编码 `if (code === 'self_harm')`**。

                    **错误码**：`10002`（未登录）。
                    """)
    @GetMapping("/reports/reasons")
    public Result<List<ReportReasonResponse>> listReasons() {
        return Result.success(reportService.listReasons());
    }
    /**
     * 提交举报 —— {@code POST /reports}（3.6.2）。
     *
     * <p><b>⚠️ 举报人来自登录态</b>（{@code UserContext}），
     * <b>绝不接受客户端传入的 reporterId</b> —— 否则任何人都能伪造"某人举报了某内容"，
     * 而举报记录是治理处置的依据。
     */
    @Operation(summary = "提交举报",
            description = """
                    举报帖子或评论。同一内容已有待处理举报时**合并计数**，不新建任务（BR-032）。

                    **⭐⭐⭐ 合并靠唯一索引，不靠「先查后插」**：
                    `audit_task` 上的 `uk_target_source` 保证「同一内容同一来源只有一个任务」。
                    新举报进来时**直接尝试插入**，冲突就说明已有任务 → 只把 `post.report_count + 1`。
                    若写成「先 SELECT 有没有、没有就 INSERT」，**两个用户同时举报会产生两个任务** ——
                    那不是「可能」，是并发下必然出现的重复。

                    **⭐⭐ `uk_reporter_target` 防同一人反复举报**（BR-031）：
                    同一人对同一目标只能举报一次，重复提交返回 `20004`。
                    否则**一个用户狂点举报就能把任意内容顶上 urgent** —— 那是最容易被滥用的机制。

                    **⭐⭐ `self_harm` 理由的额外处理**（BR-052）：
                    返回 `crisisIntervention=true` 与心理援助文案，
                    且服务端**不对内容做任何屏蔽或限流** ——
                    干预的目标是「让用户看到求助途径」，不是「审查用户」。
                    限制内容只会让真正需要帮助的人**失去求助渠道**。

                    **⭐ 举报数达 5 时优先级升一级**：单条举报可能是私人恩怨，
                    但 5 个不同用户都举报同一条内容时，它大概率真的有问题。

                    **错误码**：`20001`（30 次/小时超限）· `20002`（目标已销毁/删除）·
                    `20004`（重复举报）· `10001`（理由非法 / 说明超长 / 截图超 3 张）。
                    """)
    @PostMapping("/reports")
    public Result<ReportSubmitResponse> submitReport(@Valid @RequestBody ReportRequest request) {
        Long reporterId = UserContext.requireUserId();
        return Result.success(reportService.submitReport(reporterId, request));
    }
    /**
     * 我的举报 —— {@code GET /reports/mine}（3.6.3）。
     *
     * <p><b>⭐⭐⭐ 本接口的边界：{@code handleResult} 只给"对内容的处理结论"，
     * 不给"对被举报人的处罚细节"</b>（FR-REPORT-004）。
     * 可以告诉举报人「已屏蔽该内容」，但<b>不能</b>告诉「该用户被封禁 7 天」。
     */
    @Operation(summary = "我的举报",
            description = """
                    查看自己提交过的举报及处理结果。

                    **⭐⭐⭐ `handleResult` 返回处理结论，但不含被举报方细节**（FR-REPORT-004）：
                    可以告诉举报人「已屏蔽该内容」，但**不能**告诉「该用户被封禁 7 天」——
                    后者属于**对第三方的处置信息**，举报人无权知晓。

                    这个边界很容易被顺手破坏：数据就在 `audit_task` 里，
                    多查一个字段不会报错、也不会让任何测试失败。
                    **而知道处置力度会让举报变成一种「报复工具」** ——
                    用户举报的目的从「让内容消失」变成「看他被罚得多重」。

                    **⭐ 举报进度对用户可见是必要的**：若举报后没有任何反馈，
                    用户会认为「举报没用」，下次就不举报了 ——
                    **治理机制的可信度取决于反馈闭环**。
                    因此 `status` 区分 `valid`（成立）/ `invalid`（不成立）/ `duplicate`（重复）——
                    统一成「已处理」会让用户认为平台在和稀泥。

                    **⚠️ 只返回自己的举报**：`reporter_id` 来自登录态，绝不接受客户端传入 ——
                    否则任何人都能翻别人的举报记录，**直接暴露「谁举报了什么」**。

                    **错误码**：`10001`（`status` 非法、`size` 超 50 或非正、`cursor` 非正）·
                    `10002`（未登录）。
                    """)
    @GetMapping("/reports/mine")
    public Result<CursorResult<ReportItemResponse>> listMyReports(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        Long reporterId = UserContext.requireUserId();
        return Result.success(reportService.listMyReports(reporterId, status, cursor, size));
    }
}