package com.campus.treehole.controller;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.result.Result;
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
}
