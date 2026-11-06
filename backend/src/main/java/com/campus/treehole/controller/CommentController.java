package com.campus.treehole.controller;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.dto.response.CommentDeleteResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * 评论接口（《接口文档.md》3.5）—— 发表 / 列表 / 删除。
 *
 * <p><b>⭐⭐ 本类刻意<b>不写</b>类级 {@code @RequestMapping}，每个方法写全路径</b>
 *
 * <p>原因：评论的三个接口<b>分属两个不同的资源路径</b>：
 * <table border="1">
 *   <caption>路径分布</caption>
 *   <tr><th>接口</th><th>路径</th></tr>
 *   <tr><td>3.5.1 发表评论</td><td>{@code POST /posts/{id}/comments}</td></tr>
 *   <tr><td>3.5.2 评论列表</td><td>{@code GET /posts/{id}/comments}</td></tr>
 *   <tr><td>3.5.3 删除评论</td><td>{@code DELETE /comments/{id}} ← <b>没有 {@code /posts} 前缀</b></td></tr>
 * </table>
 *
 * <p><b>⚠️ Spring 的类级 {@code @RequestMapping} 是"强制前缀"</b>：
 * 它会在每个方法路径前拼接 —— 方法里写以 {@code /} 开头的路径<b>也无法覆盖</b>。
 * 因此若保留 {@code @RequestMapping("/posts")}，删除接口会变成
 * {@code /posts/comments/{id}}，<b>而契约要求 {@code /comments/{id}}</b> ——
 * 前端按契约调用会直接 404，且<b>从代码上看不出任何问题</b>。
 *
 * <p><b>⭐ 为什么选择"去掉类级前缀"而不是"拆成两个 Controller"</b>：
 * 拆开会让"评论相关的三个接口"分散在两个文件里，
 * 将来改评论逻辑（如统一的权限或限流）容易漏掉其中一个。
 * 去掉前缀后三个接口仍在一处，代价只是每个方法多写几个字符 —— <b>这个交换是划算的</b>。
 */
@Slf4j
@Tag(name = "06. 评论", description = "发表评论 / 评论列表 / 删除评论")
@RestController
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
    @PostMapping("/posts/{id}/comments")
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
    @GetMapping("/posts/{id}/comments")
    public Result<CursorResult<CommentItemResponse>> listComments(
            @PathVariable Long id,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        // ⭐ 公开接口：用 getUserIdOrNull（游客为 null → 只看已发布评论）
        Long viewerUserId = UserContext.getUserIdOrNull();
        return Result.success(commentService.listComments(id, viewerUserId, cursor, size));
    }

    /**
     * 删除评论 —— {@code DELETE /comments/{id}}（3.5.3）。
     *
     * <p><b>⚠️ 注意路径<b>不带</b> {@code /posts}</b> ——
     * 这正是本类不写类级 {@code @RequestMapping} 的原因（见类注释）。
     *
     * <p><b>⭐ 只有评论者本人能删</b>（FR-INT-005）。
     *
     * <p><b>⭐⭐ 删一级评论会级联软删它的二级回复</b>：
     * 删掉提问却留下回答，读者看到的是断裂的对话；
     * 且这样 {@code comment_count} 能保持精确。
     *
     * <p><b>⭐⭐ 本接口记入操作日志</b>（FR-INT-005 明确要求"软删除，保留操作日志"）：
     * <ul>
     *   <li>{@code action = "DELETE_COMMENT"}、{@code target = "comment"} ——
     *       这两个取值在 {@code operation_log} 的建表注释里<b>已经预定义</b>，
     *       说明设计时本就打算记录评论删除</li>
     *   <li>返回 {@link CommentDeleteResponse} 而非 {@code Void}，
     *       使切面能取到 {@code target_id} 与 {@code after_snapshot} ——
     *       <b>否则日志的 {@code target_id} 会是 null，审计时查不到"这条日志说的是哪条评论"</b>
     *       （不报错，只是悄悄失去追溯能力）</li>
     *   <li>快照只含 {@code id / status / deletedReplyCount}，<b>绝不含评论正文</b> ——
     *       {@code operation_log} 是长期留存表，把正文复制进去等于让"已删除"的内容永久可读</li>
     * </ul>
     *
     * <p><b>⚠️ 楼主删除他人评论（FR-INT-006）属 P1，本接口不做</b>：
     * 它需要单独的路径（{@code DELETE /posts/{postId}/comments/{id}}）与不同的权限模型，
     * 且必须记入操作日志 —— 否则会成为"楼主随意删差评"的滥用通道。
     */
    @Operation(summary = "删除评论",
            description = """
                    软删除自己发表的评论。**只有评论者本人能删**（FR-INT-005）。

                    ⚠️ **路径不带 `/posts`**：`DELETE /comments/{id}`。

                    **⭐⭐ 删一级评论会级联软删它的二级回复**（本项目在契约未明确处的取舍）：
                    · **对话完整性** —— 删掉提问却留下回答，读者看到的是断裂的对话
                    （"谢谢"在回应一条不存在的内容）
                    · **`comment_count` 能保持精确** —— 一次 `UPDATE` 拿到真实条数
                    · **"上移"方案在契约里同样说不清** —— 被删父评论的子回复归属哪条一级评论？
                    `replyToName` 显示谁？如何参与游标分页？三个问题都没有答案

                    响应里的 `deletedReplyCount` 告诉调用方**连带删了几条回复** ——
                    否则用户会以为"只删了我那一条"，而实际上别人的回复也一起消失了。

                    **⭐ 软删除保留记录**：与帖子删除同理，供审核追溯。

                    **⭐⭐ 本接口记入操作日志**（FR-INT-005）：
                    `action = DELETE_COMMENT`、`target = comment`（两者在建表注释里已预定义）。
                    快照**只含 `id` / `status` / `deletedReplyCount`，绝不含评论正文** ——
                    `operation_log` 是长期留存表，把正文复制进去等于让"已删除"的内容永久可读。

                    **⚠️ 楼主删除他人评论（FR-INT-006）属 P1，本接口不做。**

                    **错误码**：`10004`（评论不存在或已被删除）·
                    `10003`（不是本人发表的评论）· `10002`（未登录）。
                    """)
    @LogOperation(action = "DELETE_COMMENT", target = "comment",
            reason = "用户删除自己发表的评论")
    @RequireLogin
    @DeleteMapping("/comments/{id}")
    public Result<CommentDeleteResponse> deleteComment(@PathVariable Long id) {
        Long userId = UserContext.requireUserId();
        return Result.success(commentService.deleteComment(id, userId));
    }
}
