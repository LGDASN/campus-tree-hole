package com.campus.treehole.controller;

import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.UserListItemResponse;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.dto.request.AdminUserStatusRequest;
import com.campus.treehole.dto.response.AdminUserStatusResponse;
import com.campus.treehole.security.UserContext;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import com.campus.treehole.dto.response.OperationLogResponse;
import com.campus.treehole.dto.response.OperationLogActionResponse;
import com.campus.treehole.dto.response.OperationLogExportResponse;
import com.campus.treehole.service.OperationLogService;
import com.campus.treehole.dto.request.ParamConfigRequest;
import com.campus.treehole.dto.response.ParamConfigResponse;
import com.campus.treehole.dto.response.ParamConfigUpdateResponse;
import com.campus.treehole.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端接口（《接口文档.md》3.11）。
 *
 * <p><b>当前实现范围</b>：用户列表（3.11.1）。
 * 禁言/封禁（3.11.2）、操作日志（3.11.3）、参数配置（3.11.4/3.11.5）后续补充。
 *
 * <p><b>⭐⭐⭐ 类级 {@code @RequireAdmin}</b>：管理端只对管理员开放 ——
 * 审核员不参与账号管理（他们的职责是判断内容，不是处置人）。
 */
@Slf4j
@Tag(name = "11. 管理端", description = "用户管理 / 操作日志 / 参数配置")
@RestController
@RequiredArgsConstructor
@RequireAdmin
public class AdminController {

    private final AdminService adminService;
    private final OperationLogService operationLogService;
    /** ⭐ 话题运营（3.11.x）：增删改隐藏 + 删除前校验话题内是否还有帖子 */
    private final com.campus.treehole.service.TopicService topicService;

    /**
     * 用户列表 —— {@code GET /admin/users}（3.11.1）。
     */
    @Operation(summary = "用户列表",
            description = """
                    分页查询用户列表，支持按手机号、学校、状态、角色筛选。

                    **⭐⭐⭐ 手机号在管理端也必须脱敏**（`138****0000`）：
                    很多人会认为「管理员当然能看完整手机号」，本项目**刻意不这样做**：
                    ① 管理员是**学生团队成员**，不是平台正式员工，
                    **没有理由知道其他同学的完整手机号**；
                    ② 若将来排查问题确需完整号码，应走**单独的、有审计的流程**
                    （本项目未实现，但设计上留了这条边界）；
                    ③ 需要定位用户时用 `userId` 即可 ——
                    **手机号对中国用户是强身份标识，能不给就不给**。

                    **⭐⭐⭐ `phone` 查询必须精确匹配**：模糊匹配（`LIKE '138%'`）
                    等于提供了一个「号段枚举」接口，可被用来**批量试探哪些号码注册过**。
                    因此本接口：① 用 `eq` 而非 `like`；② **入参必须是完整 11 位手机号**，
                    传 3 位会直接报 `10001`。

                    **⭐ 本接口不返回 `password_hash`**（连"无意义的哈希"也不返回）：
                    出参用专用 VO 而不是 `User` 实体 ——
                    **直接返回实体是最容易泄露敏感字段的写法**
                    （实体加字段，接口就会自动多返回一个，而没人会去检查）。

                    **⭐ `violationCount`**：与审核端一致，**给聚合统计而不给内容细节** ——
                    管理员判断"是否累犯"只需要这个数字。

                    **错误码**：`10001`（`status`/`role` 非法、手机号格式非法、
                    `page` < 1、`size` 超 100）· `10003`（非管理员）。
                    """)
    @GetMapping("/admin/users")
    public Result<PageResult<UserListItemResponse>> listUsers(
            @RequestParam(required = false) String phone,
            @RequestParam(required = false) String school,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.success(adminService.listUsers(phone, school, status, role, page, size));
    }
    /**
     * 禁言 / 封禁 / 解禁 —— {@code PUT /admin/users/{id}/status}（3.11.2）。
     *
     * <p><b>⭐⭐ 必须记审计日志</b>：账号处置是<b>影响最大的写操作之一</b>
     * （用户可能立刻无法发言），必须可追溯谁在什么时候以什么理由做的。
     *
     * <p><b>⚠️ {@code action} 用固定的 {@code EDIT_USER_STATUS}</b>：
     * 注解的 action 是静态字符串，无法按 {@code status} 动态取值；
     * <b>具体状态在 {@code user.status}（权威数据源）与本次日志的快照里</b>。
     * 不为日志粒度去改共享的切面基础设施（同 3.8.3 的处置接口）。
     */
    @Operation(summary = "禁言 / 封禁 / 解禁",
            description = """
                    修改用户账号状态：禁言（`muted`）、限流（`limited`）、封禁（`banned`）、
                    恢复正常（`normal`）。

                    **⭐⭐⭐ 禁止处置管理员账号**（返回 `10003`）：
                    看似多余，但**这是防止权限滥用/误操作的最后一道闸** ——
                    如果只有一个管理员账号，误操作会让**自己把自己封了（无法恢复）**。

                    **⭐⭐ `reason` 必填且告知用户**（BR-033）：用户收到「你被禁言 7 天」
                    必须同时知道原因，否则只会引发申诉与投诉。

                    **⭐⭐ 到期自动解除由定时任务负责**：`ban_until` 记录到期时间，
                    每分钟扫描 `ban_until <= NOW(3) AND status IN ('muted','banned')` 并恢复 `normal`。
                    **不做「登录时判断是否过期」** —— 那样长期不登录的用户状态会一直挂着，
                    管理端列表看不到真实状态。

                    **⭐ 限流（`limited`）比禁言温和**：内容可发布但**不进首页列表**，
                    适合「内容质量差但没违规」的场景。

                    **⭐ `banDays=0` 表示永久**：此时 `banUntil` 为 null，只能人工解禁。

                    **错误码**：`10001`（`status` 非法、缺 `banDays`、天数越界、原因为空）·
                    `10003`（目标是管理员）· `10004`（用户不存在）。
                    """)
    @LogOperation(action = "EDIT_USER_STATUS", target = "user",
            reason = "#request.reason", targetId = "#id")
    @PutMapping("/admin/users/{id}/status")
    public Result<AdminUserStatusResponse> updateUserStatus(
            @PathVariable Long id,
            @Valid @RequestBody AdminUserStatusRequest request) {
        Long operatorId = UserContext.requireUserId();
        return Result.success(adminService.updateUserStatus(operatorId, id, request));
    }
    /**
     * 操作日志 —— {@code GET /admin/operation-logs}（3.11.3）。
     *
     * <p><b>⚠️ 本接口<b>只读</b>，本项目<b>不提供</b>删除日志的接口</b>：
     * 审计日志的价值就在不可篡改 —— <b>滥用者第一步就是删掉自己的记录</b>。
     */
    @Operation(summary = "操作日志",
            description = """
                    分页查询管理端操作日志，支持按操作人、操作类型、目标对象、时间范围筛选。

                    **⭐⭐⭐ 本接口只读，没有「删除日志」接口**（NFR-S-010）：
                    审计日志的价值就在于**不可篡改**。如果管理端能删日志，
                    日志就失去了全部意义 —— **滥用者第一步就是删掉自己的记录**。
                    数据库层也不提供删除入口。

                    **⭐⭐ 支持按 `targetId` 反查**：回答「这条帖子被谁动过、按什么理由」
                    是审计的核心场景（走 `idx_target` 索引）。

                    **⭐⭐ 快照里只有结构化字段，没有内容原文**：
                    `beforeSnapshot` / `afterSnapshot` 记录的是**变更了哪些字段**
                    （如 `{"status":"published"}`），**不把整篇内容抄进日志**。
                    理由：`operation_log` 是长期保留的表，若存了正文全文，
                    **内容「删了还在」**——用户以为过期消失了，管理员却随时能读到原文，
                    **这与 TTL 销毁机制直接冲突**。

                    **⭐ 时间区间颠倒会报错**（`10001`）：静默返回空列表会让管理员
                    以为「这段时间没人动过」，而不是「我参数传错了」。

                    **错误码**：`10001`（`page` < 1、`size` 超 100、时间区间颠倒）·
                    `10003`（非管理员）。
                    """)
    @GetMapping("/admin/operation-logs")
    public Result<PageResult<OperationLogResponse>> listOperationLogs(
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            java.time.LocalDateTime startTime,
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            java.time.LocalDateTime endTime,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.success(operationLogService.listLogs(
                operatorId, action, targetType, targetId, startTime, endTime, page, size));
    }

    /**
     * 导出操作日志为 CSV —— {@code GET /admin/operation-logs/export}。
     *
     * <p><b>⭐⭐ 导出沿用与列表完全相同的筛选条件</b>：否则管理员看到的列表与下载的文件
     * 对不上，却无法判断是哪一边错了 —— 这在审计场景里不可接受。
     *
     * <p><b>⚠️ 导出仍然是只读</b>：不写库、不提供任何删除入口（NFR-S-010）。
     * 单次最多 {@code OperationLogService.EXPORT_MAX} 条，超出会明确告知"已截断"。
     */
    @Operation(summary = "导出操作日志 CSV",
            description = """
                    把当前筛选条件下的操作日志导出为 CSV（UTF-8 BOM，Excel 直接打开不乱码）。

                    **⭐ 与列表同源筛选**：按操作人 / 操作类型 / 目标 / 时间范围过滤，
                    导出的行与列表看到的完全一致。

                    **⭐ 单次上限 10000 条**：超过时 `truncated=true`，页面应提示缩小时间范围。
                    这样既避免一次导出把服务打满，也不会"悄悄少导了几千条"。

                    **⚠️ 只读**：导出不会修改或删除任何日志。

                    **错误码**：`10001`（时间区间颠倒）· `10003`（非管理员）。
                    """)
    @GetMapping("/admin/operation-logs/export")
    public Result<OperationLogExportResponse> exportOperationLogs(
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            java.time.LocalDateTime startTime,
            @RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            java.time.LocalDateTime endTime) {
        return Result.success(operationLogService.exportLogs(
                operatorId, action, targetType, targetId, startTime, endTime));
    }

    /**
     * 日志中出现过的操作类型 —— {@code GET /admin/operation-logs/actions}。
     *
     * <p><b>⭐ 筛选项由数据决定，而不是前端写死</b>：
     * 后端新增操作类型后，如果前端列表没跟上，表现是"这类操作查不出来" ——
     * <b>不报错，只是审计时少了一大块</b>。从数据聚合就没有这个缺口。
     */
    @Operation(summary = "操作日志筛选项（操作类型）",
            description = """
                    返回 `operation_log` 里真实出现过的操作类型与条数（按条数倒序）。

                    前端用它渲染筛选下拉框，因此新增的操作类型会自动出现。

                    **错误码**：`10003`（非管理员）。
                    """)
    @GetMapping("/admin/operation-logs/actions")
    public Result<java.util.List<OperationLogActionResponse>> listOperationLogActions() {
        return Result.success(operationLogService.listActions());
    }
    /**
     * 查询系统参数 —— {@code GET /admin/params}（3.11.4）。
     */
    @Operation(summary = "查询系统参数",
            description = """
                    查询系统运行参数（TTL 档位、频率限额、AI 阈值）。

                    **⭐ 参数集中返回，前端不写死**：TTL 档位、限流阈值这类参数
                    **运营需要在试运行期间按实际情况调整**，集中管理避免「改一个参数要改多处代码」。

                    **⭐ `ttlOptions` 里 `0` 表示永久**：用 `0` 而不是 `null`
                    是因为前端下拉框的 value 统一为数字更好处理；
                    服务端收到 `0` 会转成 `ttl_seconds = null` 落库。

                    **⭐ `aiAuditThreshold` 与 `GET /ai/config` 读的是同一个值**：
                    文档要求「两处读同一个值，改任意一处都生效，
                    **不要做成两个独立的存储**」—— 本实现读写的是同一个 `AiProperties` 字段。

                    **错误码**：`10003`（非管理员）。
                    """)
    @GetMapping("/admin/params")
    public Result<ParamConfigResponse> getParams() {
        return Result.success(adminService.getParams());
    }

    /**
     * 修改系统参数 —— {@code PUT /admin/params}（3.11.5）。
     */
    @Operation(summary = "修改系统参数",
            description = """
                    修改系统运行参数。**全部字段可选 = 部分更新**。

                    **⭐⭐ 必须校验 `defaultTtl ∈ ttlOptions`**：否则前端下拉框**选不中默认值**，
                    用户会看到一个「没有选中项」的 TTL 选择器 ——
                    而这是**配置之间的引用一致性**，不会有任何报错提示。

                    **⭐⭐ `ttlOptions` 必须含 `0`（永久）**：否则用户**无法选择永久保留**，
                    而那是一个明确的隐私承诺（「我选永久就不会被删」）。

                    **⭐⭐ 限流值必须在 1~1000 之间**：**误填 `0` 等于禁言全站**
                    （所有请求都超限），误填 `999999` 等于没有限制 ——
                    一个手滑就能造成全站不可用。

                    **⭐⭐ 必须记 `EDIT_PARAM` 含前后快照**：限流改动直接影响全站体验，
                    事后必须能回答「改之前是多少、什么时候改的、谁改的」。
                    ⚠️ 响应 `data` 为 `{before, after}` 而文档写 `null` ——
                    因为审计切面只能从返回值取快照。

                    **错误码**：`10001`（`defaultTtl` 不在档位内、档位不含 0、
                    限流值越界、阈值超范围）· `10003`（非管理员）。
                    """)
    @LogOperation(action = "EDIT_PARAM", target = "config",
            reason = "管理员修改系统参数")
    @PutMapping("/admin/params")
    public Result<ParamConfigUpdateResponse> updateParams(
            @Valid @RequestBody ParamConfigRequest request) {
        return Result.success(adminService.updateParams(request));
    }

    /**
     * 恢复默认系统参数 —— {@code POST /admin/params/reset}。
     *
     * <p>默认值来自启动快照（yml），不是代码里另写一份常量；
     * TTL 档位、默认 TTL、各项限流与 AI 阈值一次性回到初始值。
     */
    @Operation(summary = "恢复默认系统参数",
            description = """
                    把系统参数恢复为**本机启动时**的默认值（TTL 档位 / 默认 TTL / 各项限流 / AI 阈值）。

                    **⭐ 为什么需要它**：限流误填 1 会让全站用户发不出帖，
                    没有恢复入口时只能凭记忆逐项改回去，几乎不可能完全一致。

                    **⚠️ 同样记 `EDIT_PARAM` 前后快照**，恢复操作也必须可追溯。
                    只恢复参数中心管理的项，不会改动 AI 能力开关。

                    **错误码**：`10003`（非管理员）。
                    """)
    @LogOperation(action = "EDIT_PARAM", target = "config",
            reason = "管理员恢复默认系统参数")
    @PostMapping("/admin/params/reset")
    public Result<ParamConfigUpdateResponse> resetParams() {
        return Result.success(adminService.resetParams());
    }
    // ==================================================================================
    //  话题管理 3.11.x（运营可控：新增 / 改名 / 排序 / 隐藏 / 删除）
    // ==================================================================================

    /**
     * 话题列表（含隐藏）—— {@code GET /admin/topics}。
     *
     * <p><b>⭐ 每个话题带两个数字</b>：{@code totalPosts}（全部可见帖子，删除校验依据）
     * 与 {@code recentPosts}（最近 7 天，榜单口径）。管理员据此判断"能不能删"。
     */
    @Operation(summary = "话题列表（含隐藏）",
            description = """
                    返回全部未删除话题（含 `enabled=false` 的隐藏话题），按排序权重倒序。

                    **每个话题带两个计数**：
                    - `totalPosts`：该话题绑定的情绪标签下**全部**可见帖子数（不限时间窗）—— **删除校验依据**；
                    - `recentPosts`：最近 7 天的帖子数（榜单口径，前端展示用）。

                    **错误码**：`10003`（非管理员）。
                    """)
    @GetMapping("/admin/topics")
    public Result<java.util.List<com.campus.treehole.dto.response.TopicAdminItemResponse>> listTopics() {
        return Result.success(topicService.listForAdmin());
    }

    /**
     * 新建话题 —— {@code POST /admin/topics}。
     *
     * <p><b>⭐ {@code emotionTag} 决定它是什么话题</b>：绑定标签 → 该话题下就是该标签的帖子
     * （可筛选、删除前会校验）；不传 → 纯展示话题（没有帖子，可随时删）。
     */
    @Operation(summary = "新建话题",
            description = """
                    `code`（2-32 位小写字母/数字/_/-，唯一）与 `name`（1-32 字，唯一）必填；

                    **`emotionTag` 决定话题性质**：
                    - 传合法标签 → 该话题下 = 该标签的帖子（前端可筛选，删除前会校验是否还有帖子）
                    - 不传 → 纯展示话题（计数恒 0，可随时删除）

                    **错误码**：`10001`（编码/名称重复、标签非法）· `10003`（非管理员）。
                    """)
    @LogOperation(action = "CREATE_TOPIC", target = "topic", reason = "#request.code")
    @PostMapping("/admin/topics")
    public Result<com.campus.treehole.dto.response.TopicAdminItemResponse> createTopic(
            @Valid @RequestBody com.campus.treehole.dto.request.TopicCreateRequest request) {
        return Result.success(topicService.create(request));
    }

    /**
     * 修改话题 —— {@code PUT /admin/topics/{id}}。
     *
     * <p><b>⚠️ 编码不可改</b>：它是话题的稳定标识（前端筛选、外链、统计都靠它）。
     */
    @Operation(summary = "修改话题",
            description = """
                    可改 `name` / `emotionTag` / `sortOrder` / `enabled`，**`code` 不可改**。

                    **`emotionTag` 传空串 = 解绑**（话题变成纯展示话题）。
                    **`enabled=false` = 隐藏**：用户端不再展示，但数据与关联都保留，随时可恢复。

                    **错误码**：`10004`（话题不存在）· `10001`（名称重复、标签非法）· `10003`。
                    """)
    @LogOperation(action = "EDIT_TOPIC", target = "topic", targetId = "#id", reason = "管理员修改话题")
    @PutMapping("/admin/topics/{id}")
    public Result<com.campus.treehole.dto.response.TopicAdminItemResponse> updateTopic(
            @PathVariable Long id,
            @Valid @RequestBody com.campus.treehole.dto.request.TopicUpdateRequest request) {
        return Result.success(topicService.update(id, request));
    }

    /**
     * 删除话题 —— {@code DELETE /admin/topics/{id}}。
     *
     * <p><b>⭐⭐ 删除前必须检测"该话题下是否还有帖子"</b>：有则拒绝，提示改用隐藏。
     * 原因：删掉一个还有内容的话题，会让这些内容失去分组入口，
     * 用户看到的是"话题没了、帖子还在"——比"话题被隐藏"更让人困惑。
     */
    @Operation(summary = "删除话题（有帖子时拒绝）",
            description = """
                    **⭐⭐ 删除前会检测该话题下是否还有帖子**（绑定标签的全部可见帖子，不限时间窗）。
                    - 有帖子 → `10001`，提示"该话题下仍有 N 条帖子，不能删除；请改为隐藏"
                    - 无帖子（或纯展示话题）→ 软删除

                    **错误码**：`10004`（话题不存在）· `10001`（仍有帖子）· `10003`。
                    """)
    @LogOperation(action = "DELETE_TOPIC", target = "topic", targetId = "#id", reason = "管理员删除话题")
    @DeleteMapping("/admin/topics/{id}")
    public Result<Void> deleteTopic(@PathVariable Long id) {
        topicService.delete(id);
        return Result.success(null);
    }
}