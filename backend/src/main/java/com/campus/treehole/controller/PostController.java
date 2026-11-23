package com.campus.treehole.controller;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.FeedItemResponse;
import com.campus.treehole.security.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.InteractionRequest;
import com.campus.treehole.dto.response.PostInteractionResponse;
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
import com.campus.treehole.dto.response.PostDetailResponse;
import com.campus.treehole.dto.response.PostUpdateResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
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
    /** ⭐ 话题榜改由运营实体提供（3.4.8 / 3.11.x），不再是"由情绪标签现算" */
    private final com.campus.treehole.service.TopicService topicService;

    /**
     * 首页信息流 —— {@code GET /posts}（3.4.4）。
     *
     * <p><b>⭐ 公开接口（无 {@code @RequireLogin}），但登录后能看到更多</b>：
     * <ul>
     *   <li><b>游客</b>：只能看 {@code published}；{@code liked}/{@code favorited} 恒为 false；
     *       <b>必须显式传 {@code school}</b>（游客没有账号，无从推断学校）</li>
     *   <li><b>登录用户</b>：{@code school} 取自<b>账号</b>（传了别的也按账号为准）；
     *       能看到自己的 {@code self_only}（仅自己可见）帖子；
     *       {@code liked}/{@code favorited} 反映真实状态</li>
     * </ul>
     * 这个差异能做到，是因为 {@code JwtAuthFilter} 对<b>所有</b>请求都尝试解析 token
     * 并写入 {@code UserContext}（解析失败只视为未登录、不拦截），而拦截器只负责
     * "能不能访问"。<b>过滤器管"你是谁"，拦截器管"你能不能"。</b>
     */
    @Operation(summary = "首页信息流",
            description = """
                    首页树洞列表，按发布时间倒序，支持情绪标签筛选。
                    自动应用"校园围墙 + 屏蔽 + 限流 + 已销毁"四层过滤（BR-022）。

                    **⭐ 公开接口，但登录后能看到更多**：

                    | | 游客 | 登录用户 |
                    |---|---|---|
                    | `school` | **必传**（无账号可推断） | 取**账号**所属学校（传了别的也按账号为准） |
                    | 可见状态 | 仅 `published` | `published` + **自己的** `self_only` |
                    | `liked` / `favorited` | 恒 `false` | 真实状态 |

                    **⭐⭐ 四层过滤链（顺序不可颠倒）**：

                    | 层 | 含义 | 落点 |
                    |---|---|---|
                    | ① | 校园围墙 `school = ?` | **SQL 第一个条件**（先把范围缩到本校，后续过滤才便宜） |
                    | ② | 已屏蔽用户 | ⚠️ 当前**无屏蔽表**，实现里已预留落点 |
                    | ③ | 限流内容 | **状态白名单**（不是"排除 limited" —— 排除法会让 `pending` 待审内容漏进公开列表） |
                    | ④ | 已销毁内容 | `destroyed_at IS NULL` |

                    **⭐ 游标分页**：用"上一页最后一条的 ID"定位，而不是 `OFFSET`。
                    树洞是持续有新内容插入的信息流，`OFFSET` 在翻页期间插入新帖会导致
                    **内容重复或漏掉**（分页漂移）。游标既走主键索引又不受插入影响。

                    **⭐ `liked` / `favorited` 批量查**：一次性
                    `WHERE user_id = ? AND target_id IN (...)`，
                    **不是**对每条帖子各查一次（那 20 条帖子就是 80 次额外查询）。

                    **⚠️ `ipRegion` 只到省级**，绝不返回完整 IP。

                    **错误码**：`10001`（`size` 超 20 / 非正、`cursor` 非正、**未登录且未传 `school`**）。
                    """)
    @GetMapping
    public Result<CursorResult<FeedItemResponse>> getFeed(
            @RequestParam(required = false) String emotionTag,
            @RequestParam(required = false) String school,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        // ⭐ 用 getUserIdOrNull 而不是 requireUserId：本接口允许游客访问。
        //    JwtAuthFilter 已对所有请求尝试解析 token，因此登录时这里拿到真实 userId，
        //    未登录 / token 失效时为 null。
        Long viewerUserId = UserContext.getUserIdOrNull();
        return Result.success(postService.getFeed(viewerUserId, school, emotionTag, cursor, size));
    }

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

    /**
     * 删除树洞 —— {@code DELETE /posts/{id}}（3.4.3）。
     *
     * <p><b>⭐ 软删除而非物理删除</b>：置 {@code deleted_at} + {@code status='deleted'}。
     * 理由：① 审核证据需要留存（若该帖正在被举报）；
     * ② 通知里指向该帖的跳转链接能给出"内容已删除"而非 404。
     *
     * <p><b>⭐ 与 TTL 销毁的区别</b>：删除是"作者不想要了"（正文保留、软删除）；
     * TTL 销毁是"到期自动消失"（**正文与图片物理删除**）。
     * 把两者混为一谈会让"内容真的消失了"与"内容还在但不显示"无法区分 ——
     * 而后者在审核追溯时是必需的。
     *
     * <p><b>⭐ 关联评论一并隐藏</b>：帖子删除后评论没有展示上下文，留着会形成"孤儿评论"。
     * 同时保留评论记录（软删除），供审核追溯。
     */
    @Operation(summary = "删除树洞",
            description = """
                    软删除自己的帖子，**关联评论一并隐藏**。

                    **⭐ 软删除而非物理删除**：置 `deleted_at` + `status = 'deleted'`。理由：
                    ① 审核证据需要留存（若该帖正在被举报）；
                    ② 通知里指向该帖的跳转链接能给出"内容已删除"而非 404。

                    **⭐ 与 TTL 销毁的区别**：

                    | | 删除（本接口） | TTL 销毁 |
                    |---|---|---|
                    | 触发者 | 作者主动 | 到期自动 |
                    | 正文 | **保留**（软删除） | **物理删除** |
                    | 图片文件 | 释放（可回收） | 物理删除 |
                    | 状态列 | `deleted` | `destroyed` |

                    **⭐ 关联评论一并隐藏**：帖子删除后评论没有展示上下文，留着会形成"孤儿评论"。
                    同时保留评论记录（软删除），供审核追溯。

                    **权限**：只能删除自己的帖子（服务端校验归属）。

                    **错误码**：

                    | code | 触发条件 |
                    |---|---|
                    | `10004` | 帖子 ID **查无记录**（从未存在） |
                    | `20002` | 帖子**已删除 / 已销毁** |
                    | `10003` | 非楼主本人 |

                    **⚠️ `10004` 与 `20002` 是刻意区分的**：用户点了一个旧链接，
                    若一律回"内容不存在"，他会以为平台在偷偷删东西；
                    回"内容已删除"才是事实。这与 3.4.5"已销毁返回 `20002` 而不是 404"
                    是同一个原则 —— **给出正确的语义，用户才不会觉得平台不可信。**
                    """)
    @RequireLogin
    @DeleteMapping("/{id}")
    public Result<Void> deletePost(@PathVariable Long id) {
        postService.deletePost(id);
        return Result.success();
    }

    /**
     * 首页右栏「热门帖子」—— {@code GET /posts/hot}（3.4.7）。
     *
     * <p><b>⭐ 热度 = 点赞×3 + 评论×2 + 收藏×1</b>，只看**最近 7 天**的公开内容。
     * 与首页列表共用同一套可见性过滤（围墙 + 状态白名单 + 已销毁 + 服务层兜底）。
     */
    @Operation(summary = "热门帖子（首页右栏）",
            description = """
                    按互动量加权排序的公开帖子：`like_count*3 + comment_count*2 + favorite_count` 倒序。

                    **⭐ 时间窗 7 天**：不加窗口的话，热门会被几个月前的老帖永久占据。
                    **⭐ 与列表同一套可见性**：屏蔽 / 待审 / 已销毁 / 已删除都不会出现。

                    **参数**：`size` 默认 5、最大 20；未登录时必须传 `school`。

                    **错误码**：`10001`（未登录且未传 `school`）。
                    """)
    @GetMapping("/hot")
    public Result<java.util.List<com.campus.treehole.dto.response.HotPostItemResponse>> hotPosts(
            @RequestParam(required = false) String school,
            @RequestParam(required = false) Integer size) {
        Long viewerUserId = UserContext.getUserIdOrNull();
        return Result.success(postService.listHotPosts(viewerUserId, school, size));
    }

    /**
     * 首页右栏「热门话题」—— {@code GET /posts/topics}（3.4.8）。
     *
     * <p><b>⭐ 本项目里"话题"就是情绪标签</b>：每帖都有、可点、可筛；
     * 不需要为它新增话题表/话题页。排除 {@code none}（未标注不是一个话题）。
     */
    @Operation(summary = "热门话题（首页右栏）",
            description = """
                    最近 7 天本校各情绪标签的帖子数倒序（**排除"未标注"**），最多 6 个。

                    返回 `tag` + `label` + `count`：前端拿 `tag` 直接调 `GET /posts?emotionTag=xxx` 即可筛选。

                    **参数**：`size` 默认 6、最大 20；未登录时必须传 `school`。

                    **错误码**：`10001`（未登录且未传 `school`）。
                    """)
    @GetMapping("/topics")
    public Result<java.util.List<com.campus.treehole.dto.response.TopicItemResponse>> topics(
            @RequestParam(required = false) String school,
            @RequestParam(required = false) Integer size) {
        // ⭐ 话题榜来自 topic 表（启用 + 排序），计数 = 最近 7 天该标签的帖子数
        return Result.success(topicService.listPublic(UserContext.getUserIdOrNull(), school, size));
    }

    /**
     * 帖子详情 —— {@code GET /posts/{id}}（3.4.5）。
     *
     * <p><b>⭐⭐ 已销毁返回 {@code 20002} 而不是 {@code 10004} / 404（BR-062）</b>：
     * 404 会让用户以为"链接坏了 / 被删了"，而"内容已销毁"是产品的**预期行为**
     * （用户自己设的 TTL）。**给出正确的语义，用户才不会觉得平台在偷偷删东西。**
     *
     * <p><b>⭐ 可见性规则</b>：
     * <table border="1">
     *   <caption>详情页可见性</caption>
     *   <tr><th>状态</th><th>作者</th><th>他人 / 游客</th></tr>
     *   <tr><td>{@code published}</td><td>✅</td><td>✅</td></tr>
     *   <tr><td>{@code self_only}</td><td>✅</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>{@code pending} 待审</td><td>✅（+ 状态提示）</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>{@code blocked} 已屏蔽</td><td>✅（+ 状态提示）</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>{@code destroyed} 已销毁</td><td>❌ {@code 20002}</td><td>❌ {@code 20002}</td></tr>
     * </table>
     * <b>核心原则：作者总是能看到自己的内容（含其状态），别人只能看到已发布的。</b>
     * 作者访问自己的 {@code blocked} / {@code pending} 内容时拿到内容 + {@code status}，
     * 前端展示"该内容因 XX 已被限制展示" ——
     * <b>不返回 404 是必要的，用户需要知道"我的东西去哪了、为什么"。</b>
     *
     * <p><b>ⓘ 为什么非作者访问待审内容返回 {@code 20002} 而非 {@code 10003}</b>：
     * 返回"无权限"等于承认"这条内容存在"，而待审内容的存在本身就不该被外人知道。
     */
    @Operation(summary = "帖子详情",
            description = """
                    获取帖子完整内容（正文、图片、互动数）与作者匿名身份。

                    **⭐⭐ 已销毁返回 `20002` 而不是 `10004` / 404**（BR-062）：
                    404 会让用户以为"链接坏了 / 被删了"，而"内容已销毁"是产品的**预期行为**
                    （用户自己设的 TTL）。**给出正确的语义，用户才不会觉得平台在偷偷删东西。**

                    **⭐ 可见性规则**：

                    | 状态 | 作者 | 他人 / 游客 |
                    |---|---|---|
                    | `published` | ✅ | ✅ |
                    | `self_only` | ✅ | ❌ `20002` |
                    | `pending` 待审 | ✅（+ 状态提示） | ❌ `20002` |
                    | `blocked` 已屏蔽 | ✅（+ 状态提示） | ❌ `20002` |
                    | `destroyed` 已销毁 | ❌ `20002` | ❌ `20002` |

                    作者访问自己的 `blocked` / `pending` 内容时会拿到内容 + `status` 字段，
                    前端据此展示"该内容因 XX 已被限制展示"。

                    **`isAuthor`**：供前端决定是否显示编辑/删除入口。
                    ⚠️ **服务端仍会独立校验归属** —— 这个字段不能作为权限依据。

                    **⭐⭐ `aiReply` 内嵌返回，且必带标识字段**：
                    只要 `aiReply` 不为 `null`，`isAiGenerated`（恒 `true`）与
                    `aiDisclosureText`（标识文案）就**必然非空**。前端**必须**展示标识文案 ——
                    这是法定义务（《互联网信息服务深度合成管理规定》第 17 条）。
                    把标识放在响应里而不是前端写死，是为了让"漏标"**在接口层就能被发现**。

                    ⚠️ **只有 `review_status = 'passed'` 的 AI 回复才会返回** ——
                    AI 生成的内容本身也须过审，未过审的绝不展示。

                    **出参安全**：绝不含 `anonymousIdentityId` / `userId` / `phone` / `ip`
                    （由 `NoIdentityLeakTest` 自动断言）。

                    **错误码**：`10004`（帖子 ID 查无记录）·
                    `20002`（已删除 / 已销毁 / 无权查看该状态的内容）。
                    """)

    @GetMapping("/{id}")
    public Result<PostDetailResponse> getPostDetail(@PathVariable Long id) {
        // ⭐ 公开接口：用 getUserIdOrNull（游客为 null → isAuthor / liked / favorited 恒 false）
        Long viewerUserId = UserContext.getUserIdOrNull();
        return Result.success(postService.getPostDetail(id, viewerUserId));
    }

    /**
     * 点赞 / 取消点赞 —— {@code POST /posts/{id}/like}（3.5.4）。
     *
     * <p><b>⭐⭐ 去重键是 {@code user_id} 而不是匿名身份</b>（BR-024）：
     * 若按匿名身份去重，用户只要<b>重新发一个帖子拿到新身份</b>，
     * 就能对同一条内容重复点赞 —— <b>热度排序立刻失真，而且这是刷赞最省力的路径</b>。
     *
     * <p><b>⭐ 重复点赞返回幂等成功而不是 {@code 20004}</b>：
     * 用户连点两次是常见误操作（网络慢时尤其），报错会让人困惑。
     * 幂等语义下第二次请求只是"返回当前状态、计数不变"。
     *
     * <p><b>⭐⭐ 计数用数据库原子自增</b>（{@code SET like_count = like_count + 1}）：
     * "先查后写"在并发下会<b>丢更新</b>。
     */
    @Operation(summary = "点赞 / 取消点赞",
            description = """
                    点赞或取消点赞（同一接口用 `cancel` 参数区分），返回最新点赞数与状态。

                    **⭐⭐ 去重键是 `user_id`，不是匿名身份**（BR-024）：
                    若按匿名身份去重，用户只要**重新发一个帖子拿到新身份**，
                    就能对同一条内容重复点赞 —— **热度排序立刻失真**，
                    而且这是刷赞最省力的路径。实现靠唯一索引
                    `uk_user_target_type (user_id, target_type, target_id, type)`。

                    **⭐ 幂等语义：重复请求返回成功而非 `20004`**：
                    用户连点两次是常见误操作。第二次请求返回**当前状态、计数不变**。

                    **⭐ 返回权威计数**：响应里的 `likeCount` 是数据库中的真实值，
                    前端不必自己 `+1`（那样在别人同时点赞时会显示错误数字）。

                    **错误码**：`10004`（帖子不存在）·
                    `20002`（已删除 / 已销毁 / 不可见）。
                    """)
    @RequireLogin
    @PostMapping("/{id}/like")
    public Result<PostInteractionResponse> toggleLike(
            @PathVariable Long id,
            @RequestBody(required = false) InteractionRequest request) {
        Long userId = UserContext.requireUserId();
        boolean cancel = request != null && request.isCancel();
        return Result.success(postService.toggleLike(id, userId, cancel));
    }

    /**
     * 收藏 / 取消收藏 —— {@code POST /posts/{id}/favorite}（3.5.5）。
     *
     * <p>与点赞<b>完全同构</b>（共用 {@code like_record} 表，靠 {@code type} 区分），
     * 因此行为、幂等语义、并发处理都一致。
     *
     * <p><b>⚠️ 收藏列表仅本人可见</b>（FR-INT-002）。
     */
    @Operation(summary = "收藏 / 取消收藏",
            description = """
                    收藏或取消收藏，逻辑与点赞同构。

                    **⭐ 收藏与点赞共用 `like_record` 表**，靠 `type` 区分（`like` / `favorite`）——
                    两张表字段完全一样，合并可少维护一张表、少写一套 Mapper。
                    唯一索引把 `type` 纳入去重键，两者互不干扰。

                    **⭐ 幂等语义与并发处理与点赞一致**（见 3.5.4）。

                    **⚠️ 收藏列表仅本人可见**（FR-INT-002）。

                    **错误码**：`10004`（帖子不存在）· `20002`（已删除 / 已销毁 / 不可见）。
                    """)
    @RequireLogin
    @PostMapping("/{id}/favorite")
    public Result<PostInteractionResponse> toggleFavorite(
            @PathVariable Long id,
            @RequestBody(required = false) InteractionRequest request) {
        Long userId = UserContext.requireUserId();
        boolean cancel = request != null && request.isCancel();
        return Result.success(postService.toggleFavorite(id, userId, cancel));
    }

    /**
     * 关键词搜索 —— {@code GET /posts/search}（3.4.6）。
     *
     * <p><b>⚠️ 路由冲突提醒</b>：本类还有 {@code GET /posts/{id}}。
     * Spring 的路径匹配里**精确路径优先于路径变量**，
     * 因此 {@code /posts/search} 会命中本方法而不是 {@code /{id}}。
     * <b>但这个"优先"不是靠代码顺序保证的</b> —— 它由 Spring 的
     * {@code PatternsRequestCondition} 排序决定（字面量段优先级更高）。
     * 若哪天有人给 {@code /{id}} 加了正则约束，这个结论可能改变 ——
     * 因此测试里专门有一条"搜索不会被 /{id} 抢走"的用例。
     *
     * <p><b>⭐⭐ 走与信息流完全相同的四层过滤链</b>（文档要求）：
     * 口径不一致会让搜索能搜到已屏蔽 / 待审 / 别校内容，
     * 等于开了绕过内容治理的后门，且从界面上完全看不出来。
     *
     * <p><b>⭐⭐ 全文索引 vs LIKE 按关键词长度自动选择</b>：
     * ngram 分词器按 {@code ngram_token_size}（本项目为 2）切词，
     * <b>短于它的查询词不在索引里</b>，用 {@code MATCH} 查必然 0 条。
     * 而文档规定关键词 1-32 字 —— 因此单字搜索会自动降级为 {@code LIKE}。
     */
    @Operation(summary = "关键词搜索",
            description = """
                    按关键词搜索帖子正文，结果限定本校，已屏蔽内容不返回（FR-SEARCH-002/003）。

                    **⭐⭐ 搜索结果走与首页列表完全相同的四层过滤链**：
                    校园围墙 → 已屏蔽用户 → 限流内容 → 已销毁内容。
                    **共用同一套查询条件**（不允许搜索单独写一套 SQL，否则两处过滤口径必然不一致）。

                    **⭐⭐ ngram 全文索引 + 单字自动降级**：

                    MySQL 默认全文索引按空格分词，**中文整段会被当成一个词** ——
                    搜"期末"匹配不到"期末周真的好累"。必须用
                    `FULLTEXT KEY ... WITH PARSER ngram`（本项目已建 `ft_content` 索引）。

                    ⚠️ 但 ngram 按 `ngram_token_size`（本项目为 **2**）切词，
                    **单字查询词不在索引里**，用 `MATCH` 查必然返回 0 条。
                    而关键词允许 1-32 字 —— 因此：

                    | 关键词长度 | 实际查询方式 |
                    |---|---|
                    | ≥ 2 字 | `MATCH ... AGAINST`（走全文索引） |
                    | 1 字 | **自动降级 `LIKE '%词%'`** |

                    本项目**实测确认**了这一行为（单字 0 命中 / 双字正常命中）。
                    **"能搜到"比"用上索引"更重要** —— 用户搜"累"得到空结果会以为功能坏了。

                    **⭐ 分页与响应结构**：同 `GET /posts`（3.4.4，游标分页 + 帖子卡片字段）。

                    **⭐ 限流**：**30 次/分钟**（按登录用户）。
                    搜索是最容易被脚本批量抓取的接口（`keyword` 枚举 + 翻页），
                    不限流则整个内容库可以被"用字典跑一遍"拖走。
                    ⚠️ 游客不限流 —— 按 IP 限流在校园网下会误伤（整栋宿舍楼共享出口 IP）。

                    **错误码**：`10001`（关键词为空或超 32 字、`size`/`cursor` 非法）·
                    `20001`（搜索频率超限）。
                    """)
    @GetMapping("/search")
    public Result<CursorResult<FeedItemResponse>> searchPosts(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String school,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer size) {
        // ⭐ 公开接口：与首页列表同理，游客可搜索（但必须显式传 school）
        Long viewerUserId = UserContext.getUserIdOrNull();
        return Result.success(postService.searchPosts(viewerUserId, school, keyword, cursor, size));
    }
}
