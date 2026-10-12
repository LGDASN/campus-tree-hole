package com.campus.treehole.controller;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.CommentItemResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.CommentCreateRequest;
import com.campus.treehole.dto.response.CommentCreateResponse;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.CommentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评论接口（《接口文档.md》3.5）。
 *
 * <p><b>当前实现范围</b>：发表评论 3.5.1。
 * 评论列表 3.5.2 与删除评论 3.5.3 在后续任务中补充。
 *
 * <p><b>⚠️ 删除评论（3.5.3）的路径是 {@code /comments/{id}}，不带 {@code /posts} 前缀</b> ——
 * 它属于另一个资源路径。届时若加在本类，需要看 Spring 是否允许类级
 * {@code @RequestMapping("/posts")} 下声明一个绝对路径映射
 * （**不允许** —— 类级前缀会拼上去），因此删除接口应当放在单独的 Controller
 * 或改用方法级完整路径。这里先把这一点记下来，避免届时误加导致 404。
 */
@Slf4j
@Tag(name = "06. 评论", description = "发表评论 / 评论列表 / 删除评论")
@RestController
@RequestMapping("/posts")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;

    /**
     * 发表评论 / 回复 —— {@code POST /posts/{id}/comments}（3.5.1）。
     *
     * <p><b>⭐⭐ 层级只允许两级</b>：{@code parentId} 只能指向**一级评论**。
     * 若允许指向二级评论，会出现"回复的回复的回复" ——
     * 前端渲染要递归、后端查询要递归、"被删了怎么显示"的组合会爆炸。
     *
     * <p><b>⭐ 服务端强制校验，不能只信前端</b>：
     * 前端不展示"回复二级评论"的按钮，但脚本可以直接构造请求。
     *
     * <p><b>⭐⭐ 评论者身份复用该帖内已有的身份</b>（BR-041）：
     * 楼主用自己的（发帖时创建的）身份，其他人各自新建 ——
     * <b>"评论者身份必须与楼主不同"是结构上自然满足的</b>，
     * 因为唯一索引 {@code uk_post_user(post_id, user_id)} 保证
     * 同一人在同一帖只有一条身份记录。
     */
    @Operation(summary = "发表评论",
            description = """
                    在帖子下发表评论，或在已有评论下回复（二级）。
                    评论者使用**与楼主不同的匿名身份**，但在同一帖子内身份稳定（BR-041）。

                    **⭐⭐ 层级只允许两级**：`parentId` **只能指向一级评论**。
                    服务端会查出 `parentId` 对应评论，
                    **若它的 `parentId` 不为 `null` 就拒绝**（`10001`）。

                    为什么要限制：若允许指向二级评论，会出现"回复的回复的回复"——
                    前端渲染要递归、后端查询要递归、"被删了怎么显示"的组合会爆炸。
                    **两个层级足以表达"评论 + 回复"。**

                    **⚠️ 不能只信前端传参**：前端不展示"回复二级评论"的按钮，
                    但脚本可以直接构造请求，**层级约束必须由服务端强制**。

                    **⭐⭐ 评论者身份**：复用该帖内已有的身份。
                    · **楼主** → 复用发帖时创建的身份（楼主用自己的身份评论）
                    · **其他人** → 各自新建（与楼主身份不同）

                    这不是靠代码判断"你是不是楼主"，而是
                    `uk_post_user(post_id, user_id)` 唯一索引在结构上保证的。

                    **⭐ 响应里返回 `displayName`**：前端立即渲染
                    "我以『午后的海鸥』的身份评论了"，与发布前的预览形成闭环。

                    **⭐ 同步敏感词检测**（与发帖一致）：
                    · `log` / `replace` → `published`（命中处已打码）
                    · `intercept` → **`code=0`** + `status=pending`（受理成功、等待审核）
                    · `reject` → `10001`，不落库

                    **错误码**：`10007`（禁言）· `20001`（超过 30 条/小时的评论频率限制）·
                    `20002`（帖子已删除 / 已销毁 / 不可见）· `10004`（父评论不存在）·
                    `10003`（父评论不属于本帖）· `10001`（内容为空或超 1000 字、
                    **`parentId` 指向二级评论**、命中 reject 级词条）。
                    """)
    @RequireLogin
    @PostMapping("/{id}/comments")
    public Result<CommentCreateResponse> createComment(
            @PathVariable Long id,
            @Valid @RequestBody CommentCreateRequest request) {
        Long userId = UserContext.requireUserId();
        return Result.success(commentService.createComment(id, userId, request));
    }

    /**
     * 评论列表 —— {@code GET /posts/{id}/comments}（3.5.2）。
     *
     * <p><b>⭐ 公开接口（无 {@code @RequireLogin}），但登录后能看到更多</b>：
     * 与首页列表、帖子详情同理 —— 游客只能看已发布的评论，
     * <b>作者本人还能看到自己的待审评论</b>
     * （否则他刚发完评论看不到，会以为发丢了、反复重发）。
     *
     * <p><b>⭐⭐ 每个一级评论只内嵌最近 3 条回复</b>：
     * 内嵌让前端不必为每条评论再查一次回复（N+1 次请求），
     * 但代价是单页数据量大 —— 一页 10 条评论若各带 50 条回复，响应就有 500 条。
     *
     * <p><b>⭐ 一次请求只做 4 次查询，与页大小无关</b>：
     * 一级评论 / 全部回复（一次 {@code IN}）/ 点赞数 / 匿名身份。
     */
    @Operation(summary = "评论列表",
            description = """
                    获取帖子的评论列表（一级评论 + 各自的二级回复），**按时间正序**。

                    **⭐ 为什么正序**：评论区是对话，正序才读得通（与首页信息流的倒序相反）。

                    **⭐⭐ 每个一级评论只内嵌最近 3 条回复**：
                    内嵌让前端不必为每条评论再查一次回复（那是 N+1 次请求），
                    但代价是单页数据量偏大 —— 一页 10 条评论若各带 50 条回复，响应就有 500 条。
                    限制 3 条让响应体大小可预期。

                    ⚠️ "最近 3 条"指按创建时间**正序**的前 3 条（最早的 3 条）——
                    这样用户看到的是"这条评论下对话的开头"，读起来连贯；
                    若取时间上最后 3 条，会看到一段没有前文的对话。

                    ⚠️ **文档提到的"展开更多（带 `parentId` 参数）"未实现** ——
                    3.5.2 的请求参数表里**没有定义 `parentId`**。
                    契约里没写的参数不应凭空实现，否则前端无从得知它的存在与语义。

                    **⭐⭐ 可见性规则**：

                    | 评论状态 | 作者本人 | 其他人 / 游客 |
                    |---|---|---|
                    | `published` | ✅ | ✅ |
                    | `pending` 待审 | ✅ | ❌ 不出现 |
                    | `blocked` / `deleted` | ❌ 不出现 | ❌ 不出现 |

                    **⚠️ 帖子本身的可见性同样生效**：帖子是 `pending` / `self_only` 时，
                    只有作者能翻到它的评论 —— 否则等于用一个"侧门"绕过了详情页的可见性控制。

                    **⭐ 已删除的回复会被隐藏，且不影响同一条评论下的其它回复**。

                    **`isAuthor`**：标记该评论是否为楼主所发（BR-042），前端据此打"楼主"标签。
                    判定依据是"评论的身份是否就是帖子的身份"，**不做任何 userId 反查**。

                    **`replyToName`**：`@` 的对象，是**匿名昵称**（BR-071），绝不是真实姓名。

                    **出参安全**：绝不含 `userId` / `anonymousIdentityId` / `phone` / `ip`。

                    **错误码**：`10004`（帖子不存在）· `20002`（帖子已删除 / 已销毁 / 不可见）·
                    `10001`（`size` 超 20 或非正、`cursor` 非正）。
                    """)
    @GetMapping("/{id}/comments")
    public Result<CursorResult<CommentItemResponse>> listComments(
            @PathVariable Long id,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        // ⭐ 公开接口：用 getUserIdOrNull（游客为 null → 只看已发布评论）
        Long viewerUserId = UserContext.getUserIdOrNull();
        return Result.success(commentService.listComments(id, viewerUserId, cursor, size));
    }
}
