package com.campus.treehole.controller;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.AuditTaskResponse;
import com.campus.treehole.security.annotation.RequireAuditor;
import com.campus.treehole.service.AuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审核后台接口（《接口文档.md》3.8）。
 *
 * <p><b>当前实现范围</b>：审核队列 3.8.1。任务详情/处置（3.8.2/3.8.3）与处置理由（3.8.4）后续补充。
 *
 * <p><b>⭐⭐⭐ 类级 {@code @RequireAuditor}</b>：整个审核后台只对<b>审核员与管理员</b>开放。
 * 普通用户访问 → {@code 10003}；未登录 → {@code 10002}。
 *
 * <p><b>⭐⭐⭐ 本类的出参不含 {@code userId}</b>（审核端零身份泄露）：
 * 审核员的职责是判断"内容是否违规"，不是"谁发的"。
 * 若审核台能看到真实账号，会立刻产生两个问题：
 * ① 审核员可能因为认识某人而区别对待；
 * ② 一旦审核员账号被盗或滥用，<b>所有发帖人身份一次性暴露</b>。
 * <b>权限隔离不是"多一层麻烦"，而是匿名产品能成立的前提。</b>
 *
 * <p><b>⚠️ 本类不写类级 {@code @RequestMapping}</b>：与 {@code CommentController}、
 * {@code WordController} 同理，方法路径直接写全，避免"类级前缀强制拼接"。
 */
@Slf4j
@Tag(name = "08. 审核后台", description = "审核队列 / 任务详情 / 处置")
@RestController
@RequiredArgsConstructor
@RequireAuditor
public class AuditController {

    private final AuditService auditService;

    /**
     * 审核队列 —— {@code GET /audit/tasks}（3.8.1）。
     *
     * <p><b>⭐⭐ 排序必须用 {@code FIELD()} 显式指定优先级顺序</b>：
     * {@code priority} 是 VARCHAR，直接 {@code ORDER BY priority} 会得到
     * <b>字典序</b>{@code high < low < medium < urgent} ——
     * <b>最紧急的 urgent 会排到最后，而且不报错，极其隐蔽</b>。
     */
    @Operation(summary = "审核队列",
            description = """
                    获取待处理的审核任务队列，按优先级与时间排序。
                    汇总三个来源：敏感词拦截（`word`）、用户举报（`report`）、AI 高风险（`ai`）。

                    **⭐⭐ 排序用 `FIELD()` 显式指定优先级顺序**：

                    ```sql
                    ORDER BY FIELD(priority,'urgent','high','medium','low'), created_at ASC, id ASC
                    ```

                    ⚠️ 直接 `ORDER BY priority` 会得到**字典序**：
                    `high < low < medium < urgent` —— **最紧急的 urgent 排到最后**，
                    而且**不报错**，从接口上看不出任何异常。

                    **⭐⭐⭐ 审核端零身份泄露**：本接口出参
                    **只含 `anonymousIdentityId` 与 `displayName`，绝不含 `userId`**。
                    审核员是学生助理或兼职人员，职责是判断「内容是否违规」，不是「谁发的」；
                    若审核台能看到真实账号，① 审核员可能因认识某人而区别对待，
                    ② 审核员账号一旦被盗或滥用，**所有发帖人身份一次性暴露**。

                    **⚠️ 游标语义（本项目实现取舍）**：排序是「优先级 + 时间」的复合序，
                    而契约里的 `cursor` 只有一个 long。本实现把 `cursor` 定义为
                    「上一页最后一条任务的 ID」，服务端翻页时**反查该任务的优先级权重**，
                    按 `(rank, id)` 复合条件定位下一页 —— 保证跨页不重不漏。
                    若只用 `id > cursor`，一个「id 更小但优先级更高」的任务会被**永久跳过**，
                    而它恰恰是最紧急的那一条。

                    **⭐ `contentPreview` 在列表页截断**（50 字）：队列一次 20 条，
                    每条都带全文会让响应明显变重；全文在任务详情（3.8.2）里给。

                    **错误码**：`10001`（`status`/`source`/`priority` 取值非法、
                    `size` 超 100 或非正、`cursor` 非正）· `10003`（非审核员）。
                    """)
    @GetMapping("/audit/tasks")
    public Result<CursorResult<AuditTaskResponse>> listTasks(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        return Result.success(auditService.listTasks(status, source, priority, cursor, size));
    }
}
