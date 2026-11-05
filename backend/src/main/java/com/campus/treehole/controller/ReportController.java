package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.ReportReasonResponse;
import com.campus.treehole.security.annotation.RequireLogin;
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
}
