package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.PostCreateRequest;
import com.campus.treehole.dto.response.PostCreateResponse;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.PostService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 帖子接口（《接口文档.md》3.4）—— 本项目的核心业务。
 *
 * <p><b>当前实现范围</b>：发布树洞 3.4.1。
 * 编辑 / 删除 / 详情 / 首页列表 / 搜索在后续任务中补充。
 *
 * <p><b>⚠️ 本类的方法级别鉴权注解各不相同</b>（发帖要登录、首页列表公开），
 * 因此不设类级 {@code @RequireLogin}。
 */
@Slf4j
@Tag(name = "05. 帖子", description = "发帖 / 编辑 / 删除 / 首页列表 / 详情 / 搜索")
@RestController
@RequestMapping("/posts")
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;

    /**
     * 发布树洞 —— {@code POST /posts}（3.4.1）。
     *
     * <p><b>⭐⭐ 四档检测结果的语义（BR-010 / BR-016）</b>——注意
     * <b>{@code intercept} 档返回的是成功码</b>：
     *
     * <table border="1">
     *   <caption>四档结果</caption>
     *   <tr><th>敏感词动作</th><th>接口返回</th><th>帖子状态</th><th>用户侧提示</th></tr>
     *   <tr><td>{@code log}</td><td>{@code code=0}</td><td>{@code published}</td><td>无提示</td></tr>
     *   <tr><td>{@code replace}</td><td>{@code code=0}</td><td>{@code published}</td>
     *       <td>无提示（命中处已替换为 {@code *}）</td></tr>
     *   <tr><td>{@code intercept}</td><td><b>{@code code=0}</b></td><td><b>{@code pending}</b></td>
     *       <td>"内容正在审核，通过后自动发布"</td></tr>
     *   <tr><td>{@code reject}</td><td>{@code 10001}</td><td>不落库</td>
     *       <td>"内容包含违规信息，请修改后重试"</td></tr>
     * </table>
     *
     * <p><b>⭐ 为什么 {@code intercept} 必须返回成功码</b>：它是"受理成功、等待审核"，
     * 不是失败。若返回错误码，用户会以为发帖失败而<b>反复重试</b>，
     * 产生大量重复待审内容 —— 审核员面对一堆重复内容，治理效率反而下降。
     */
    @Operation(summary = "发布树洞",
            description = """
                    发布匿名树洞。服务端生成/复用匿名身份，跑敏感词检测，
                    命中拦截级则置为待审，否则直接发布。**这是本项目的核心接口。**

                    **⭐⭐ 四档检测结果的语义**（前端必须按此展示不同提示）：

                    | 命中动作 | code | status | 用户侧提示 |
                    |---|---|---|---|
                    | `log` | `0` | `published` | 无提示，正常发布 |
                    | `replace` | `0` | `published` | 无提示（命中处已替换为 `*`） |
                    | `intercept` | **`0`** | **`pending`** | "内容正在审核，通过后自动发布" |
                    | `reject` | `10001` | 不落库 | "内容包含违规信息，请修改后重试" |

                    **⚠️ `intercept` 返回成功码是刻意的**：它是"受理成功、等待审核"，不是失败。
                    若返回错误码，用户会以为发帖失败而反复重试，产生大量重复待审内容。

                    **`ttl` 用秒不用枚举**：前端下拉框显示"24 小时"、传值传 `86400`。
                    允许值 `3600` / `21600` / `86400` / `604800` / `0`（永久），默认 `86400`。
                    新增档位不需要改后端枚举。

                    **`images`**：元素为 3.2.1 返回的 `url`，最多 9 张。
                    ⚠️ 服务端会校验**每个 url 确实由当前用户上传**，否则返回 `20005` ——
                    这防止了"盗用他人上传的图片发帖"。

                    **错误码**：`10007` 被禁言 · `20001` 发帖频率超限（10 帖/时、30 帖/天）·
                    `10001` 参数非法或命中 reject 级词条 · `20005` 图片路径无效或不属于本人。
                    """)
    @RequireLogin
    @PostMapping
    public Result<PostCreateResponse> createPost(@Valid @RequestBody PostCreateRequest request) {
        return Result.success(postService.createPost(request));
    }
}
