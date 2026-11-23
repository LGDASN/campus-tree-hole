package com.campus.treehole.controller;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.dto.request.AuditHandleRequest;
import com.campus.treehole.dto.response.AuditHandleResponse;
import com.campus.treehole.dto.response.AuditReasonResponse;
import com.campus.treehole.dto.response.AuditTaskDetailResponse;
import com.campus.treehole.security.UserContext;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

import java.util.List;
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

    /**
     * 审核任务详情 —— {@code GET /audit/tasks/{id}}（3.8.2）。
     */
    @Operation(summary = "审核任务详情",
            description = """
                    获取任务详情：完整内容、图片、AI 识别结果、该内容的历史举报。

                    **⭐⭐⭐ 举报列表连 `reporterId` 都不返回**（BR-030）：
                    审核员判断「举报是否成立」只需要看**理由与证据**，
                    **不需要知道是谁举报的**。
                    举报是用户行使监督权的行为 ——
                    **一旦举报人可被识别，举报量会立刻崩塌**，而治理闭环完全依赖举报这个入口。

                    **⭐⭐ `previousViolations` 是"次数"而不是"用户 ID"**：
                    审核员需要「这个人是不是惯犯」来判断处置力度，但不需要知道他是谁。
                    **用聚合信息替代身份信息，是隐私与治理的平衡点。**

                    **⭐ `aiLabel` 是参考而非结论**：AI 风险分低（如 0.32）但举报理由为 `bullying` 时，
                    **应以人工判断为准**。接口把分数与命中标签一起返回，
                    让审核员能看到「AI 为什么给这个分」，而不是只看到一个数字。

                    **⭐ `ipRegion` 只到省级**（NFR-S-010）：完整 IP 在校园场景下
                    几乎等同于真实身份（可定位到具体楼栋）。

                    **错误码**：`10004`（任务不存在）· `10003`（非审核员）。
                    """)
    @GetMapping("/audit/tasks/{id}")
    public Result<AuditTaskDetailResponse> getTaskDetail(@PathVariable Long id) {
        return Result.success(auditService.getTaskDetail(id));
    }

    /**
     * 处置理由模板 —— {@code GET /audit/reasons}（3.8.4）。
     *
     * <p><b>⭐ 本接口<b>不</b>标 {@code @LogOperation}</b>：它是只读的字典查询。
     * 审核员每次打开处置面板都会调它 ——
     * 若也记日志，光是"打开面板"就能把审计表刷满，
     * <b>真正需要追溯的处置记录反而被淹没</b>。
     */
    @Operation(summary = "处置理由模板",
            description = """
                    返回处置理由模板列表，供审核员在处置时选择（也便于统一口径与统计）。

                    **⭐ 为什么做成模板而不是让审核员自由填写**：
                    ① 作者收到的理由**表述不一**，难以理解；
                    ② **无法按理由统计**（「屏蔽原因分布」这类治理看板做不出来）；
                    ③ 审核员写理由耗时，**于是倾向于随便填**。

                    **⭐ `pointing`（点名/挂人）单独一条**：
                    指向特定个人的点名内容是本项目的合规红线
                    （BR-071，依据《网络暴力信息治理规定》第 19 条与「清朗」专项行动），
                    **必须是显式的处置理由** ——
                    若只能选「其他」，这类内容在治理统计里就消失了。

                    **⭐ 模板由后端返回而非前端写死**：便于运营调整口径。
                    若前后端各写一份，两端迟早不一致 ——
                    而理由会**同步发给作者**，前后端说法不同会直接伤害用户信任。

                    **⚠️ 本接口是只读的**：不记 `operation_log`
                    （审核员每次打开处置面板都会调它，记日志会把审计表刷满）。

                    **错误码**：`10003`（非审核员）。
                    """)
    @GetMapping("/audit/reasons")
    public Result<List<AuditReasonResponse>> listReasons() {
        return Result.success(auditService.listReasons());
    }
    /**
     * 处置 —— {@code POST /audit/tasks/{id}/handle}（3.8.3）。
     *
     * <p><b>⚠️ 审计日志的 {@code action} 用固定的 {@code AUDIT_HANDLE}</b>：
     * 注解的 {@code action} 是静态字符串，无法按 {@code result} 动态取值；
     * 而<b>具体处置结果已经在 {@code audit_task.result} 里</b>（那才是权威数据源，
     * 可按结果统计"屏蔽原因分布"），并同时写进本次日志的 {@code after_snapshot}。
     * <b>不为了日志的粒度去改共享的切面基础设施</b> —— 那会影响学校/词库等既有模块。
     */
    @Operation(summary = "处置",
            description = """
                    对审核任务作出处置：通过 / 限流 / 屏蔽 / 封号。
                    处置结果通知作者，操作写入审计日志。

                    | result | 内容状态 | 作者侧效果 |
                    |---|---|---|
                    | `pass` | 恢复 `published`（待审内容变可见） | 无影响 |
                    | `limit` | 保持可见 | 用户 `limited`（新内容不进列表） |
                    | `block` | `blocked` | 从列表移除，作者本人仍可见 |
                    | `ban` | `blocked` | 账号 `muted`（有期限）/ `banned`（永久） |

                    ⚠️ **`limit` 的实现取舍**：`post.status` 的取值集合里**没有 `limited`**，
                    因此本项目把「限流」落在**用户级**（`user.status = 'limited'`），内容本身保持可见。
                    按内容粒度的「不进首页列表」需要给 `post` 增加标记列（表结构变更），
                    本次未做 —— 如实记录于此。

                    **⭐⭐⭐ 并发处置用条件更新（乐观锁）**：
                    ```sql
                    UPDATE audit_task SET status='done', ...
                     WHERE id = ? AND status <> 'done'
                    ```
                    受影响行数为 0 表示**已被其他审核员处理**，返回 `20006`。
                    **不能用「先查状态再更新」** —— 那中间有窗口，两人都会"成功"，
                    导致重复通知、重复扣分。

                    **⭐⭐ `reasonCode` 必填且同步告知作者**（BR-033）：
                    **不写理由的处置是治理机制里最伤用户信任的做法** ——
                    用户会认为平台在随意删帖，之后既不会申诉、也不会再认真发内容。

                    **⭐ 处置后重算 `destroy_at`**（BR-061）：
                    屏蔽时置空以**暂停 TTL 计时**（审核证据不能被 TTL 销毁）；
                    恢复发布时按原 `ttl_seconds` 重新计算销毁时间。

                    **⭐ 处置必须留痕**（FR-AUDIT-007）：
                    写 `operation_log` 含前后快照，由 `@LogOperation` + AOP 完成，
                    **不允许手工 insert**。

                    **错误码**：`20006`（已被他人处置）· `10001`（`result` 非法、
                    `reasonCode` 未传或非法、`result=ban` 但未传/超出范围的 `banDays`）·
                    `10004`（任务不存在）· `10003`（非审核员）。
                    """)
    @LogOperation(action = "AUDIT_HANDLE", target = "audit_task",
            reason = "#request.reasonCode", targetId = "#id")
    @PostMapping("/audit/tasks/{id}/handle")
    public Result<AuditHandleResponse> handleTask(@PathVariable Long id,
                                                  @Valid @RequestBody AuditHandleRequest request) {
        Long auditorId = UserContext.requireUserId();
        return Result.success(auditService.handleTask(id, auditorId, request));
    }

    /**
     * 审核视角取帖子 —— {@code GET /audit/posts/{id}}（3.8.5）。
     *
     * <p><b>⭐ 为什么需要它</b>：普通详情接口对"已屏蔽/待审"的内容只对作者开放，
     * 审核员点进去是 {@code 20002} —— 于是"想处置一条已屏蔽的帖子"反而没有入口。
     * 本接口**任何状态都可读**，且出参是 {@link com.campus.treehole.dto.response.AuditPostVO}
     * （**不含 {@code userId}**，与审核任务详情同一道保护）。
     */
    @Operation(summary = "审核视角取帖子（任意状态）",
            description = """
                    审核员/管理员按帖子 ID 直接查看内容，**不受"仅作者可见"限制**。

                    **⭐ 出参是审核专用 VO**：只有 `anonymousIdentityId` 与 `displayName`，
                    **绝不含 `userId`**；`ipRegion` 只到省级。

                    **典型用途**：审核员发现一条违规帖子（AI 未命中、也没人举报），
                    直接按 ID 打开内容并处置（3.8.6），不必先有审核任务。

                    **错误码**：`10004`（帖子不存在或已删除）· `10002` · `10003`。
                    """)
    @GetMapping("/audit/posts/{id}")
    public Result<com.campus.treehole.dto.response.AuditPostVO> getPostForAudit(
            @PathVariable Long id) {
        return Result.success(auditService.getPostForAudit(id));
    }

    /**
     * 不经任务直接处置一条帖子 —— {@code POST /audit/posts/{id}/disposition}（3.8.6）。
     *
     * <p><b>⭐ 补齐的缺口</b>：过去审核入口只有"审核任务"，没有任务就**无法处置**
     * （AI 没命中、没人举报，但审核员自己发现了违规内容）。
     *
     * <p>与任务处置走**同一套**逻辑：四档结果、理由必填、通知作者、审计留痕、
     * "不能处置管理员账号"的保护；若该内容有 pending 任务，会一并置为 done。
     */
    @Operation(summary = "直接处置帖子（不经任务）",
            description = """
                    审核员/管理员对任意帖子执行处置，**不要求该帖子存在审核任务**。

                    **请求体与 3.8.3 完全一致**：`result`（pass/limit/block/ban）、
                    `reasonCode`（必填，取自 3.8.4）、`banDays`（`result=ban` 时必填，0=永久）、
                    `reasonDetail`（选填）。

                    **行为**：
                    - 处置内容状态、作者账号（`ban`/`limit`）、TTL（`block` 暂停、`pass` 重算）；
                    - 通知作者（含理由，不可关闭）；
                    - 写审计日志（`action=AUDIT_DIRECT_DISPOSE`，含前后状态快照）；
                    - 该帖子若有 `pending` 任务，一并置 `done`（不留僵尸任务）。

                    **错误码**：`10004`（帖子不存在）· `10001`（result/理由/天数非法）·
                    `10003`（非审核员）· `10002`（未登录）。
                    """)
    @PostMapping("/audit/posts/{id}/disposition")
    public Result<AuditHandleResponse> disposePost(@PathVariable Long id,
                                                  @Valid @RequestBody AuditHandleRequest request) {
        Long auditorId = UserContext.requireUserId();
        return Result.success(auditService.disposeDirectly("post", id, auditorId, request));
    }
}
