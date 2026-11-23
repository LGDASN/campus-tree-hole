package com.campus.treehole.controller;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.AiConfigRequest;
import com.campus.treehole.dto.response.AiConfigResponse;
import com.campus.treehole.dto.response.AiConfigUpdateResponse;
import com.campus.treehole.dto.request.AiLabelFalsePositiveRequest;
import com.campus.treehole.dto.request.AiAuditTestRequest;
import com.campus.treehole.dto.response.AiAuditTestResponse;
import com.campus.treehole.dto.response.AiConfigStatsResponse;
import com.campus.treehole.dto.response.AiConfigTestResponse;
import com.campus.treehole.dto.response.AiLabelResponse;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.security.annotation.RequireAuditor;
import com.campus.treehole.service.AiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    /**
     * 查询 AI 配置 —— {@code GET /ai/config}（3.10.3）。
     *
     * <p><b>⚠️ 本接口是 {@code @RequireAdmin}</b>（不是审核员）：
     * 配置里有阈值与限额，能改它就能影响"多少内容被转人工"，
     * 属于<b>规则制定权</b>，与词库管理同级。
     */
    @Operation(summary = "查询 AI 配置",
            description = """
                    查询 AI 能力的运行时配置（开关、阈值、超时、日限额、兜底模板）。

                    **⭐⭐⭐ 响应体不含 `apiKey`**（连脱敏形式都没有），只给 `apiKeyConfigured` 布尔值：
                    ① 脱敏只是「看起来安全」，前后缀足以缩小暴力枚举范围；
                    ② 前端没有使用它的场景（只需知道「配没配」）；
                    ③ 只要回显一次，它就可能出现在网络面板、代理日志、截图里。
                    **密钥的生命周期应完全在部署侧（环境变量），而不是在管理界面里。**

                    **⭐ 配置化的第一目的是「能关掉」**：AI 出问题时一键停用、不必改代码重启。
                    答辩现场若 AI 不可用，直接关掉即可演示「AI 是增强而非依赖」。

                    **错误码**：`10003`（非管理员）· `10002`（未登录）。
                    """)
    @RequireAdmin
    @GetMapping("/ai/config")
    public Result<AiConfigResponse> getConfig() {
        return Result.success(aiService.getConfig());
    }

    /**
     * 修改 AI 配置 —— {@code PUT /ai/config}（3.10.4）。
     *
     * <p><b>⭐⭐ 必须记 {@code EDIT_AI_CONFIG} 且含前后快照</b>：
     * 阈值直接决定"多少内容会被转人工"，<b>改错会导致审核量爆炸或违规内容漏放</b>。
     *
     * <p><b>⚠️ 响应 {@code data} 不是 null</b>（与文档示例不同）：
     * 操作日志的切面只能从<b>返回值</b>取快照，要满足"前后快照"就必须返回 before/after ——
     * 详见 {@code AiConfigUpdateResponse} 类注释。顺带好处：前端可直接用返回值刷新界面。
     */
    @Operation(summary = "修改 AI 配置",
            description = """
                    修改 AI 配置（开关、阈值、超时、日限额、兜底模板）。**全部字段可选 = 部分更新**。

                    **⭐⭐ 为什么必须部分更新**：前端可能只想关掉开关，
                    不该被迫回传整份配置 —— 那有「没传的字段被重置」的风险。
                    而阈值一旦被意外重置，**审核队列可能瞬间被灌满**。

                    **⭐⭐ 必须记 `EDIT_AI_CONFIG` 且含前后快照**：
                    阈值改错会让审核量爆炸或违规内容漏放，必须可追溯谁在什么时候改的。
                    ⚠️ 响应 `data` 为 `{before, after}` 而文档写 `null` ——
                    因为审计切面只能从返回值取快照，详见 `AiConfigUpdateResponse` 说明。

                    **⭐ 各字段都有上下界**：阈值 0.1~1.0、超时 1000~10000ms（回复到 15000）、
                    日限额 0~10000、模板最多 5 条且单条 ≤100 字。
                    **一个手滑就能造成灾难**（阈值传 0 → 全部转人工；传 1 → 全部漏放）。

                    **错误码**：`10001`（越界、模板超限）· `10003`（非管理员）。
                    """)
    @LogOperation(action = "EDIT_AI_CONFIG", target = "ai_config",
            reason = "管理员修改 AI 运行时配置")
    @RequireAdmin
    @PutMapping("/ai/config")
    public Result<AiConfigUpdateResponse> updateConfig(@Valid @RequestBody AiConfigRequest request) {
        return Result.success(aiService.updateConfig(request));
    }

    /**
     * 恢复默认 AI 配置 —— {@code POST /ai/config/reset}。
     *
     * <p><b>⭐ 默认值来自启动快照</b>（yml / 环境变量），不是代码里另写一份常量 ——
     * 改错阈值之后必须有一条"确定能回到原样"的路。
     */
    @Operation(summary = "恢复默认 AI 配置",
            description = """
                    把 AI 配置恢复为**本机启动时**的默认值（来自 yml / application-local.yml 快照）。

                    **⭐ 为什么需要它**：阈值改错会导致审核队列瞬间爆炸或违规内容漏放；
                    没有恢复入口时，管理员只能凭记忆逐项改回去，几乎不可能完全一致。

                    **⚠️ 同样记 `EDIT_AI_CONFIG` 前后快照**，恢复操作本身也必须可追溯。

                    **错误码**：`10003`（非管理员）。
                    """)
    @LogOperation(action = "EDIT_AI_CONFIG", target = "ai_config",
            reason = "管理员恢复 AI 默认配置")
    @RequireAdmin
    @PostMapping("/ai/config/reset")
    public Result<AiConfigUpdateResponse> resetConfig() {
        return Result.success(aiService.resetConfig());
    }

    /**
     * AI 运行统计 —— {@code GET /ai/config/stats}。
     *
     * <p>真实聚合 {@code ai_label} 与 {@code ai_reply}，不是演示常量。
     */
    @Operation(summary = "AI 运行统计",
            description = """
                    返回识别总量 / 今日量 / 转人工量 / 误判数 / 误判率 / 平均风险分，
                    以及暖心回复总量与今日额度使用率。

                    **⭐ 为什么配置页需要它**：阈值调高调低不能只凭感觉 ——
                    先看「当前阈值下有多少内容被转人工、误判率多高」，再决定调整方向。

                    所有数字来自数据库实时聚合。

                    **错误码**：`10003`（非管理员）。
                    """)
    @RequireAdmin
    @GetMapping("/ai/config/stats")
    public Result<AiConfigStatsResponse> getConfigStats() {
        return Result.success(aiService.getConfigStats());
    }

    /**
     * AI 连通性自检 —— {@code POST /ai/config/test}。
     *
     * <p><b>真实调用</b>一次极小的 chat 请求；失败如实返回原因，不伪装成功。
     */
    @Operation(summary = "AI 连通性自检",
            description = """
                    用当前配置**真实发起一次**极小的 chat/completions 请求（要求模型只回复 OK），
                    返回是否连通、往返耗时与失败原因。

                    **⭐ 失败不是接口错误**：未配 Key / 网络不通 / 额度耗尽都会返回
                    `reachable=false` 与 `message`，页面应展示为"AI 当前不可用，已降级为敏感词过滤"。

                    **错误码**：`10003`（非管理员）。
                    """)
    @RequireAdmin
    @PostMapping("/ai/config/test")
    public Result<AiConfigTestResponse> testConnection() {
        return Result.success(aiService.testConnection());
    }

    /**
     * 内容识别试跑 —— {@code POST /ai/test-audit}。
     *
     * <p>让管理员在改阈值前先看到一段真实文本的识别结果与阈值命中情况。
     */
    @Operation(summary = "内容识别试跑",
            description = """
                    用当前 AI 配置对一段文本做识别，返回风险分、命中标签、推断情绪，
                    以及是否达到人工审核阈值 / 自动处置阈值。

                    **⭐ 不会真的处置任何内容**：这是只读的试跑，不写 {@code ai_label}、
                    不建审核任务、不修改帖子状态 —— 避免管理员试一下就把线上内容屏蔽。

                    **错误码**：`10001`（文本为空/超 2000 字）· `10003`（非管理员）。
                    """)
    @RequireAdmin
    @PostMapping("/ai/test-audit")
    public Result<AiAuditTestResponse> testAudit(@Valid @RequestBody AiAuditTestRequest request) {
        return Result.success(aiService.testAudit(request.getText()));
    }
}