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
import com.campus.treehole.dto.request.PostUpdateRequest;
import com.campus.treehole.dto.response.PostUpdateResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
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

    /**
     * 编辑树洞 —— {@code PUT /posts/{id}}（3.4.2）。
     *
     * <p><b>⭐ 三个硬约束</b>：
     * <ol>
     *   <li><b>编辑后必须重跑敏感词检测</b> —— 否则存在"先发正常内容、
     *       过审后再改成违规内容"的绕过路径</li>
     *   <li><b>{@code pending} 不可编辑</b>（`20003`）—— 待审时编辑会让审核员
     *       看到的内容与最终内容不一致，导致误判</li>
     *   <li><b>{@code ttl} 不可编辑</b> —— 请求结构里没有这个字段。
     *       允许改 TTL 会产生"临到期前延长"的规避行为</li>
     * </ol>
     *
     * <p><b>⭐⭐ 修改命中 {@code reject} / {@code intercept} 档时：修改不生效，原内容保持不变</b>
     * （返回 {@code code=0} + {@code applied=false} + {@code rejectReason}）。
     * 理由见 {@code PostService.updatePost} 的注释 —— 核心是：
     * 帖子<b>已经对外可见</b>，不应因为一次编辑就把基于"原内容"通过审核的帖子撤下来。
     */
    @Operation(summary = "编辑树洞",
            description = """
                    编辑自己帖子的正文、图片、情绪标签。

                    **⭐ 编辑后重新跑敏感词检测** —— 防止"先发正常内容、审核通过后再改成违规内容"。
                    这是内容治理的常识性漏洞，很多学生项目会漏。

                    **⭐ 部分更新语义**：不传的字段 = 不改。
                    唯一例外是 `images`：**传空数组 `[]` 表示清空图片**，不传则不动图片。

                    **`ttl` 不可编辑**：请求结构里没有这个字段。一旦发布，"什么时候销毁"
                    就应该是确定的事实；允许改 TTL 会产生"临到期前延长"的规避行为。想改请删除重发。

                    **⭐⭐ 修改命中违规词条时的行为**：

                    | 命中动作 | code | `applied` | 帖子状态 |
                    |---|---|---|---|
                    | 无命中 / `log` | `0` | `true` | `published` |
                    | `replace` | `0` | `true`（命中处已打码） | `published` |
                    | `intercept` | **`0`** | **`false`** | **保持 `published`**（原内容不变） |
                    | `reject` | **`0`** | **`false`** | **保持 `published`**（原内容不变） |

                    **⚠️ 与发帖的区别（刻意不同）**：发帖时 `intercept` 是"转待审"（内容还不存在，
                    先不公开即可）；编辑时帖子**已经对外可见**，不应因为一次编辑就把基于
                    "原内容"通过审核的帖子从所有人的列表里撤下来。
                    而且"拒绝修改"本身就完整防住了绕过 —— 违规内容从未进入数据库。

                    **前端处理**：`applied=false` 时用 `currentContent` 把编辑框**恢复成库里的内容**，
                    并展示 `rejectReason`。`replace` 档生效后也必须用 `currentContent` 覆盖本地输入，
                    否则用户看到的还是自己输入的原文。

                    **权限**：只能编辑自己的帖子（服务端校验归属，横向越权返回 `10003`）。
                    """)
    @RequireLogin
    @PutMapping("/{id}")
    public Result<PostUpdateResponse> updatePost(@PathVariable Long id,
                                                 @Valid @RequestBody PostUpdateRequest request) {
        return Result.success(postService.updatePost(id, request));
    }
}
