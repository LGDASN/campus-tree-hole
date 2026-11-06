package com.campus.treehole.controller;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.NotificationReadAllResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import com.campus.treehole.dto.response.NotificationResponse;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 通知接口（《接口文档.md》3.7）。
 *
 * <p><b>当前实现范围</b>：通知列表（3.7.1）、未读数量（3.7.2）。
 * 标记已读（3.7.3 / 3.7.4）后续补充。
 *
 * <p><b>⚠️ 类级 {@code @RequireLogin}</b>：通知是"我的"通知，没有登录态就没有主体。
 *
 * <p><b>⚠️ 本类不写类级 {@code @RequestMapping}</b>：与项目其它控制器一致。
 */
@Slf4j
@Tag(name = "10. 通知", description = "通知列表 / 未读数 / 标记已读")
@RestController
@RequiredArgsConstructor
@RequireLogin
public class NotificationController {

    private final NotificationService notificationService;

    /**
     * 通知列表 —— {@code GET /notifications}（3.7.1）。
     */
    @Operation(summary = "通知列表",
            description = """
                    分页获取当前用户的通知，按时间倒序。

                    **⭐⭐⭐ 通知文案里没有「谁做的」**：
                    写「有人回复了你的树洞」，**不是**「今晚的橘猫回复了你」。
                    昵称虽然是匿名的，但**通知是最容易被忽略的泄露通道** ——
                    把昵称写进通知，等于给了用户一条「谁在什么时候活跃」的时间序列。
                    **通知里连昵称都不给，最稳。**

                    **⭐⭐ 点赞通知必须聚合**（任务 11）：5 人点赞只发 1 条「5 人赞了你的树洞」。
                    否则用户能通过通知的**时间与数量**推断出活跃用户的在线规律 ——
                    **这是匿名产品特有的隐私风险**。

                    **⭐ 点赞/收藏类通知的 `content` 为空串**：聚合通知只需标题。

                    **⭐ 审核类通知必须带理由**（FR-NOTI-003）：例如「原因：包含人身攻击内容」。
                    不写理由的处置是治理机制里最伤用户信任的做法。

                    **错误码**：`10001`（`type` 非法、`size` 超 50 或非正、`cursor` 非正）·
                    `10002`（未登录）。
                    """)
    @GetMapping("/notifications")
    public Result<CursorResult<NotificationResponse>> listNotifications(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        Long userId = UserContext.requireUserId();
        return Result.success(notificationService.listNotifications(userId, type, cursor, size));
    }

    /**
     * 未读通知总数 —— {@code GET /notifications/unread-count}（3.7.2）。
     */
    @Operation(summary = "未读通知数量",
            description = """
                    返回未读通知总数，用于顶栏铃铛角标。

                    **⭐ 为什么单独一个轻量接口**：铃铛角标会在**每次路由切换**时刷新，
                    若复用列表接口会带来不必要的负载。本接口只做一次 `COUNT(*)`，
                    走 `idx_user_read_created` 索引，代价极低。

                    **⭐ 前端应做「本地乐观更新 + 服务端兜底校准」**：
                    标记某条已读后前端直接把角标减 1、不再请求本接口；
                    下次路由切换时以服务端值为准校准。

                    **错误码**：`10002`（未登录）。
                    """)
    @GetMapping("/notifications/unread-count")
    public Result<Map<String, Long>> countUnread() {
        Long userId = UserContext.requireUserId();
        return Result.success(Map.of("unreadCount", notificationService.countUnread(userId)));
    }
    /**
     * 标记单条通知已读 —— {@code PUT /notifications/{id}/read}（3.7.3）。
     */
    @Operation(summary = "标记通知已读",
            description = """
                    将单条通知标记为已读。

                    **⭐⭐ 必须校验归属**：否则用户可以遍历 ID 把别人的通知标为已读 ——
                    后果虽不严重，但**属于越权**，且是自动化安全测试的必测项（T-ANON-022）。

                    **⭐ 幂等**：重复标记已读返回成功、不报错（前端重试或用户连点都不该看到错误），
                    且**不刷新首次已读时间**。

                    **⭐ 先判存在、再判归属**：顺序反了会把「通知不存在」误报成「无权限」，
                    用户看到「你没有权限」会以为是自己账号的问题。

                    **错误码**：`10004`（通知不存在）· `10003`（不属于当前用户）· `10002`（未登录）。
                    """)
    @PutMapping("/notifications/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        Long userId = UserContext.requireUserId();
        notificationService.markRead(id, userId);
        return Result.success(null);
    }

    /**
     * 全部标记已读 —— {@code PUT /notifications/read-all}（3.7.4）。
     */
    @Operation(summary = "全部标记已读",
            description = """
                    把当前用户所有未读通知标记为已读。

                    **⭐⭐ 一条 UPDATE 完成**：

                    ```sql
                    UPDATE notification SET is_read = 1, read_at = NOW(3)
                     WHERE user_id = ? AND is_read = 0
                    ```

                    **不要循环单条更新** —— 一个攒了 200 条未读的用户点一次「全部已读」
                    就是 200 次数据库往返，而它明明可以是一次。

                    **⭐ 返回 `updatedCount`**：前端可据此提示「已清理 N 条未读」，
                    给用户明确的完成感。

                    **⭐ 审核类通知也能标已读**：它不能「关闭」（合规要求必须送达），
                    但**已读是另一件事** —— 用户可以知道它存在、只是不想看角标。

                    **错误码**：`10002`（未登录）。
                    """)
    @PutMapping("/notifications/read-all")
    public Result<NotificationReadAllResponse> markAllRead() {
        Long userId = UserContext.requireUserId();
        int updated = notificationService.markAllRead(userId);
        return Result.success(new NotificationReadAllResponse(updated));
    }
}