package com.campus.treehole.controller;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.ChangePasswordRequest;
import com.campus.treehole.dto.request.PrivacySettingRequest;
import com.campus.treehole.dto.response.MyPostItemResponse;
import com.campus.treehole.dto.response.UserInfoResponse;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.dto.response.MyCommentItemResponse;
import com.campus.treehole.dto.response.FeedItemResponse;
import com.campus.treehole.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户个人中心接口（《接口文档.md》3.1 的 {@code /user/*} 部分）。
 *
 * <p><b>⭐ 类级标 {@code @RequireLogin}</b>：本 Controller 下全部接口都要求登录，
 * 标在类上比逐个方法标更不容易漏（新增方法时自动继承登录要求）。
 * 个别方法若需要更高权限，可在方法上叠加更严格的注解（方法级优先，见 {@code AuthInterceptor}）。
 *
 * <p><b>当前实现范围</b>：当前用户信息 3.1.4。
 */
@Slf4j
@Tag(name = "02. 个人中心", description = "当前用户信息 / 改密 / 我的树洞·评论·收藏 / 隐私设置")
@RestController
@RequestMapping("/user")
@RequireLogin
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final com.campus.treehole.service.RecentPostService recentPostService;

    /**
     * 当前用户信息 —— {@code GET /user/me}（3.1.4）。
     *
     * <p><b>无请求参数</b>：用户身份从 token 解析后写入的 {@code UserContext} 取，
     * 不从 URL 或 Query 传 userId —— 这样接口天然不存在"查别人"的可能。
     */
    @Operation(summary = "当前用户信息",
            description = """
                    获取当前登录用户的基本信息与三类内容计数，用于个人中心与顶栏展示。

                    **⭐ 手机号已脱敏**（如 `138****1234`）—— 即使是本人的信息也脱敏，
                    脱敏口径统一在服务端，前端直接展示即可、不做二次处理。

                    **计数口径**：
                    - `postCount` 经 `anonymous_identity` 中转，只统计已绑定帖子的身份
                    - `commentCount` 同样经身份表中转（含二级回复）
                    - `favoriteCount` 按**真实用户**统计（与收藏去重键一致）
                    """)
    @GetMapping("/me")
    public Result<UserInfoResponse> me() {
        return Result.success(userService.getCurrentUser());
    }

    /**
     * 修改密码 —— {@code PUT /user/password}（3.1.5）。
     *
     * <p><b>⭐ 必须验证原密码</b>：否则任何拿到有效 token 的人都能改密并永久占据账号。
     *
     * <p><b>⚠️ 改密后不强制下线</b>（本项目明确取舍）：JWT 无状态，
     * 强制下线需维护"用户级 token 版本号"，成本与收益不成比例。
     * 前端改密成功后应提示"密码已更新"，无需强制重新登录。
     */
    @Operation(summary = "修改密码",
            description = """
                    修改当前用户密码，**需验证原密码**。

                    **新密码强度与注册一致**：8-20 位，须同时包含字母与数字。

                    **错误码**：
                    - `10005` 原密码错误
                    - `10001` 新密码强度不足 / 新密码与原密码相同

                    **⚠️ 改密后现有 token 不会失效**（本项目明确取舍，非遗漏）：
                    JWT 无状态，强制下线需维护用户级 token 版本号，成本与收益不成比例。
                    """)
    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(request);
        return Result.success();
    }

    /**
     * 我的树洞 —— {@code GET /user/posts}（3.1.6）。
     *
     * <p><b>⭐ 作者能看到自己的全部内容</b>（含待审、已屏蔽、仅自己可见）——
     * 否则用户会认为帖子凭空消失。但**不返回已删除（软删）的**。
     *
     * <p><b>游标分页</b>：`cursor` 传上一页返回的 `nextCursor`；
     * 首页不传。`size` 默认 10、最大 20（与接口文档 1.1 节一致）。
     */
    @Operation(summary = "我的树洞",
            description = """
                    分页查询当前用户发布过的所有帖子，**含待审 / 仅自己可见 / 已屏蔽**的 ——
                    作者本人可见自己的全部内容（否则用户会以为帖子凭空消失）。

                    **与首页列表的关键差异**：本接口会返回 `pending` / `blocked` 等非公开状态，
                    前端需对 `blocked` 配合处置理由展示说明。

                    **游标分页**：`cursor` 传上一页的 `nextCursor`，首页不传；`size` 默认 10、最大 20。

                    **返回 `displayName` 而非 `userId`**：即使是自己的列表也展示匿名昵称，
                    保持全站呈现口径一致。
                    """)
    @GetMapping("/posts")
    public Result<CursorResult<MyPostItemResponse>> myPosts(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        return Result.success(userService.getMyPosts(status, cursor, size));
    }

    /**
     * 隐私与通知偏好设置 —— {@code PUT /user/privacy}（3.1.9）。
     *
     * <p><b>⭐ 审核类通知不可关闭</b>（{@code FR-NOTI-005}）：
     * `auditNotify` 传 `false` 也被忽略 —— 审核结果直接关系用户内容是否可见，
     * 属于必要告知，不是营销信息。前端应把该开关渲染为**置灰不可操作**。
     *
     * <p><b>部分更新语义</b>：未传的字段保持原值不变（不重置为默认值）。
     */
    @Operation(summary = "隐私与通知偏好设置",
            description = """
                    设置通知偏好。

                    **⭐ 审核类通知不可关闭**（`FR-NOTI-005`）：`auditNotify` 传 `false` 也按 `true` 处理。
                    字段保留在契约中只是为了让前端能展示一个**置灰的开关** ——
                    审核结果直接关系用户内容是否可见，属于必要告知而非营销信息。
                    若允许关闭，用户会遇到"帖子莫名不见了却没有任何通知"的情形。

                    **部分更新**：未传的字段保持原值不变，不是重置为默认值。
                    例如只想关闭点赞通知时，只需传 `{ "likeNotify": false }`。

                    **评论通知可关**：本项目允许关闭点赞/收藏/评论通知，仅审核类强制开启 ——
                    分层处理比"一刀切全可关"或"全不可关"都更合理。
                    """)
    @PutMapping("/privacy")
    public Result<Void> updatePrivacy(@Valid @RequestBody PrivacySettingRequest request) {
        userService.updatePrivacy(request);
        return Result.success();
    }
    /**
     * 我的评论 —— {@code GET /user/comments}（3.1.7）。
     */
    @Operation(summary = "我的评论",
            description = """
                    分页查询当前用户发表过的所有评论，**每条附带所属帖子的摘要**。

                    **⭐⭐ 为什么必须带帖子摘要**：评论脱离上下文没有意义 ——
                    用户看到「抱抱，期末周大家都这样」想不起来是在回哪个帖。
                    若只返回 `postId`，前端要为列表里每条评论**再发一次请求**取摘要，
                    **这是典型的 N+1**。

                    **⭐ `post` 字段可能为 `null`**：原帖被删除后摘要就取不到了 ——
                    此时前端应显示「原帖已删除」。**不要为了数据完整伪造空帖子对象**，
                    那会让前端无法区分「帖子还在但内容为空」与「帖子没了」。

                    **⭐ `post.status` 一定要用**：若原帖已销毁（`destroyed`）或屏蔽，
                    前端应把该评论**置灰且不可点击跳转**，否则会跳到「内容已销毁」页面。

                    **错误码**：`10002`（未登录）。
                    """)
    @GetMapping("/comments")
    public Result<CursorResult<MyCommentItemResponse>> getMyComments(
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        return Result.success(userService.getMyComments(cursor, size));
    }

    /**
     * 我的收藏 —— {@code GET /user/favorites}（3.1.8）。
     */
    @Operation(summary = "我的收藏",
            description = """
                    分页查询当前用户收藏过的帖子（卡片结构与首页 3.4.4 一致，
                    前端可复用同一个 `PostCard` 组件）。

                    **⭐⭐⭐ 游标是「收藏记录 ID」而不是「帖子 ID」**：
                    用户的心理预期是**最近收藏的排前面**，所以排序依据取自 `like_record`。
                    若用 `post.id` 作游标，**收藏时间顺序与游标顺序不一致，翻页会重复或漏项** ——
                    而这种 bug 只在翻页时出现，极难发现。

                    **⭐⭐ 不可见的帖子会被过滤掉**（销毁 / 屏蔽 / 待审）：
                    否则用户点进去会看到空白页。前端无需特殊处理。

                    **⭐ `favorited` 恒为 `true`**（能出现在这里就说明已收藏）；
                    `liked` 如实反映是否点过赞（收藏了但没点赞是常见情况）。

                    **错误码**：`10002`（未登录）。
                    """)
    @GetMapping("/favorites")
    public Result<CursorResult<FeedItemResponse>> getMyFavorites(
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        return Result.success(userService.getMyFavorites(cursor, size));
    }

    /**
     * 我点赞的帖子 —— {@code GET /user/liked}（3.1.11）。
     *
     * <p><b>⭐ 与收藏共用一套实现</b>：同表（{@code like_record}）、同游标语义、
     * 同一套可见性过滤 —— 复制一份只会让"屏蔽内容过滤"在两边慢慢分叉。
     */
    @Operation(summary = "我点赞的帖子",
            description = """
                    按点赞时间倒序的游标分页，结构同 3.4.4 的卡片（`FeedItemResponse`）。

                    **⭐ 已过滤不可见内容**：屏蔽 / 待审 / 已销毁 / 已删除的帖子不会出现
                    （与收藏列表同一条纪律：列表里出现的每一条都必须点得开）。

                    **参数**：`cursor`（上一页最后一条的 `like_record.id`）、`size` 默认 10、最大 20。

                    **错误码**：`10002`（未登录）。
                    """)
    @GetMapping("/liked")
    public Result<CursorResult<FeedItemResponse>> getMyLikedPosts(
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        return Result.success(userService.getMyLikedPosts(cursor, size));
    }

    /**
     * 常逛的帖子 —— {@code GET /user/recent-posts}（3.1.10）。
     *
     * <p><b>⭐ 数据从哪来</b>：用户每次<b>打开某条帖子详情</b>时由服务端记一次浏览
     * （{@code post_view} 表，同人同帖只累加计数）；本接口按"浏览次数倒序 + 最近时间倒序"返回。
     *
     * <p><b>⚠️ 这是"我自己的"行为数据</b>：只返回当前登录用户看过的帖子
     * （{@code userId} 取自登录态，<b>不接受外部传入</b>），
     * 出参不含 {@code userId}，也<b>不提供</b>"谁看过我的帖子"的反向查询。
     */
    @Operation(summary = "常逛的帖子",
            description = """
                    当前用户**反复浏览过**的帖子列表（侧栏"常逛的帖子"小部件用它）。

                    **数据来源**：每次打开帖子详情（3.4.5）由服务端记录一次浏览；
                    同一人同一帖只保留一行并累加 `viewCount`（幂等，刷新不会产生垃圾行）。

                    **排序**：`viewCount` 倒序 → 相同次数按 `lastViewedAt` 倒序。

                    **⭐ 已自动过滤不可见内容**：屏蔽 / 待审 / 已销毁 / 已删除的帖子不会出现在这里
                    （否则点进去只会拿到 `20002`）。前端无需再判断。

                    **参数**：`size` 默认 5、最大 20。

                    **错误码**：`10002`（未登录）。
                    """)
    @GetMapping("/recent-posts")
    public Result<java.util.List<com.campus.treehole.dto.response.RecentPostItemResponse>> recentPosts(
            @RequestParam(required = false) Integer size) {
        Long userId = UserContext.requireUserId();
        return Result.success(recentPostService.listRecent(userId, size));
    }
}