package com.campus.treehole.controller;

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
}
