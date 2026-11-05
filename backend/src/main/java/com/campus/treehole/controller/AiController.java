package com.campus.treehole.controller;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.AiLabelFalsePositiveRequest;
import com.campus.treehole.dto.response.AiLabelResponse;
import com.campus.treehole.security.annotation.RequireAuditor;
import com.campus.treehole.service.AiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * AI 识别结果与配置接口（《接口文档.md》3.10）。
 *
 * <p><b>当前实现范围</b>：识别结果列表（3.10.1）、标记误判（3.10.2）。
 * 配置读写（3.10.3 / 3.10.4）随阶段五任务 6 补充。
 *
 * <p><b>⭐⭐⭐ 类级 {@code @RequireAuditor}</b>：AI 识别结果<b>不能给普通用户看</b> ——
 * "你被打了 0.87 分"会诱发用户试探规则。
 *
 * <p><b>⚠️ 本类不写类级 {@code @RequestMapping}</b>：与项目其它控制器一致。
 */
@Slf4j
@Tag(name = "09. AI 能力", description = "识别结果 / 误判回流 / 配置")
@RestController
@RequiredArgsConstructor
@RequireAuditor
public class AiController {

    private final AiService aiService;

    /**
     * AI 识别结果列表 —— {@code GET /ai/labels}（3.10.1）。
     */
    @Operation(summary = "AI 识别结果列表",
            description = """
                    查询 AI 内容识别的结果记录，支持按风险分区间筛选，
                    用于复核 AI 判断质量与标记误判。

                    **⭐⭐ 本接口同样不含 `userId`**：只给 `anonymousIdentityId`（**贴抛身份**）
                    与昵称，与审核队列同一条纪律。

                    **⭐ `emotionSource` 区分情绪来源**（`user` 用户手选 / `ai` AI 推断）：
                    省掉它，就**无法回答「这个情绪标签是用户自己选的还是机器猜的」** ——
                    两者混在一起统计时，情绪分布的数据就不可信了（FR-AI-011）。

                    **⭐ `provider` 记录服务商与版本**：
                    **没有版本记录的 AI 效果对比是没法做的** ——
                    「某次误判是不是换了模型之后才出现的」必须能区分来源。

                    **⚠️ `labels` 里可能没有 `score`**：本项目用大模型做分类，
                    模型只输出「命中了哪些类别」，没有逐标签置信度 ——
                    **如实反映，不编造分数**。

                    **错误码**：`10001`（分数越界 0~1、`minScore > maxScore`、
                    `size` 超 100 或非正、`cursor` 非正）· `10003`（非审核员）。
                    """)
    @GetMapping("/ai/labels")
    public Result<CursorResult<AiLabelResponse>> listLabels(
            @RequestParam(required = false) BigDecimal minScore,
            @RequestParam(required = false) BigDecimal maxScore,
            @RequestParam(required = false) Boolean falsePositive,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        return Result.success(aiService.listLabels(minScore, maxScore, falsePositive, cursor, size));
    }

    /**
     * 标记 / 取消标记 AI 误判 —— {@code PUT /ai/labels/{id}/false-positive}（3.10.2）。
     *
     * <p><b>⭐ 为什么要记 {@code EDIT_AI_LABEL}</b>：这是管理端写操作，
     * 按项目硬约束必须留痕（操作日志只走 {@code @LogOperation}）。
     * 误判标记会影响"误判率"这个治理指标，<b>谁改的、什么时候改的必须可追溯</b>。
     *
     * <p><b>⚠️ {@code reason} 用静态文案</b>：本接口没有理由入参（契约只有
     * {@code falsePositive}），而 {@code operation_log.reason} 是 NOT NULL ——
     * 用固定文案说明"这是一次误判标记操作"，并由 {@code after_snapshot} 记录改后的值。
     */
    @Operation(summary = "标记 AI 误判",
            description = """
                    把某条 AI 识别结果标记为误判，作为后续优化的样本。

                    **⭐ 误判回流为什么重要**：AI 识别必然有误判。
                    **没有回流机制，误判就只是「用户抱怨一下」**，无法变成改进依据。
                    标记后至少能回答：误判率多高？集中在哪个标签？换了模型之后是变好还是变差？

                    **⭐ 本项目不训练模型**：标记只入库不做训练（2 人团队 + 课程设计）。
                    **但回流通道预留在这里** —— 体现的是工程上的可迭代思维。

                    **⭐ 支持取消标记**（`falsePositive=false`）：审核员会标错（手滑、看错内容），
                    **没有取消通道的错误标记会永久污染误判率统计**。

                    **⭐ 幂等**：重复标记 / 重复取消都返回成功 —— 审核员可能连续点击，
                    报错会让他以为「操作失败了」，反而更可能反复点。

                    **错误码**：`10001`（未传 `falsePositive`）· `10004`（记录不存在）·
                    `10003`（非审核员）。
                    """)
    @LogOperation(action = "EDIT_AI_LABEL", target = "ai_label",
            reason = "审核员标记/取消 AI 误判", targetId = "#id")
    @PutMapping("/ai/labels/{id}/false-positive")
    public Result<Void> markFalsePositive(@PathVariable Long id,
                                          @Valid @RequestBody AiLabelFalsePositiveRequest request) {
        aiService.markFalsePositive(id, request.getFalsePositive());
        return Result.success(null);
    }
}
