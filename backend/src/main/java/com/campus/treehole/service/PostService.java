package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.request.PostCreateRequest;
import com.campus.treehole.dto.request.PostUpdateRequest;
import com.campus.treehole.dto.response.FeedItemResponse;
import com.campus.treehole.dto.response.HotPostItemResponse;
import com.campus.treehole.dto.response.PostCreateResponse;
import com.campus.treehole.dto.response.PostDetailResponse;
import com.campus.treehole.dto.response.PostInteractionResponse;
import com.campus.treehole.dto.response.PostUpdateResponse;
import java.util.List;

/**
 * 帖子服务（《接口文档.md》3.4）—— 本项目的核心业务。
 *
 * <p><b>当前实现范围</b>：发布树洞 3.4.1。
 * 编辑 / 删除 / 详情 / 首页列表 / 搜索在后续任务中补充。
 */
public interface PostService {

    /**
     * 发布树洞 —— 对应 {@code POST /posts}（3.4.1）。
     *
     * <p><b>⭐⭐ 四档检测结果的语义（BR-010 / BR-016）</b>：
     * <table border="1">
     *   <caption>四档结果</caption>
     *   <tr><th>动作</th><th>返回</th><th>状态</th></tr>
     *   <tr><td>{@code log}</td><td>{@code code=0}</td><td>{@code published}</td></tr>
     *   <tr><td>{@code replace}</td><td>{@code code=0}</td><td>{@code published}</td></tr>
     *   <tr><td>{@code intercept}</td><td><b>{@code code=0}</b></td><td><b>{@code pending}</b></td></tr>
     *   <tr><td>{@code reject}</td><td>{@code 10001}</td><td>不落库</td></tr>
     * </table>
     *
     * <p><b>⭐ 事务边界</b>：{@code anonymous_identity}（若无则插入）+ {@code post}
     * + {@code post_image} + {@code audit_task}（若 {@code intercept}）
     * 必须在<b>同一事务</b>内。若身份插入成功而帖子插入失败，事务回滚，
     * <b>不留孤儿身份</b>——否则用户下次发帖会复用到"没有对应帖子"的身份。
     *
     * <p><b>⭐ 为什么主链路不调 AI</b>：敏感词检测是同步的（AC 自动机，与词库规模无关）；
     * AI 识别是异步的（1-5 秒）。若把 AI 放进主链路，发帖要等 5 秒，且 AI 一挂就无法发帖。
     * <b>当前设计下 AI 挂掉只损失识别能力，不损失可用性</b>（FR-AI-007）。
     *
     * @param request 发帖请求
     * @return 新帖 ID、状态、匿名昵称、销毁时间
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 命中 reject 级词条 / 参数非法 ·
     *         {@code 10007} 账号被禁言 ·
     *         {@code 20001} 超过发帖频率限制 ·
     *         {@code 20005} 引用了无效的图片路径
     */
    PostCreateResponse createPost(PostCreateRequest request);

    /**
     * 编辑树洞 —— 对应 {@code PUT /posts/{id}}（3.4.2）。
     *
     * <p><b>⭐ 三个硬约束（文档明确要求）</b>：
     * <ol>
     *   <li><b>编辑后必须重跑敏感词检测</b> —— 否则存在"先发正常内容、
     *       审核通过后再改成违规内容"的绕过路径。<b>这是内容治理的常识性漏洞，很多学生项目会漏。</b></li>
     *   <li><b>{@code pending} 状态不可编辑</b> → {@code 20003} ——
     *       待审时编辑会让审核员看到的内容与最终内容不一致，导致误判</li>
     *   <li><b>{@code ttl} 不可编辑</b> —— 请求结构里根本没有这个字段。
     *       一旦发布，"什么时候销毁"就应是确定的事实；允许改 TTL 会产生
     *       "临到期前延长"的规避行为。想改就删除重发。</li>
     * </ol>
     *
     * <p><b>⭐⭐ 修改命中 {@code reject} / {@code intercept} 档时的行为（本项目补定的规则）</b>
     *
     * <p>《接口文档.md》3.4.2 与《需求规约书.md》FR-POST-006 都只写了
     * "编辑后重新过检测"，<b>没有规定命中后怎么办</b> —— 这是文档的一处空白。
     * 本项目补定的规则是：
     *
     * <table border="1">
     *   <caption>编辑的检测结果处理</caption>
     *   <tr><th>命中动作</th><th>返回</th><th>修改是否生效</th><th>帖子状态</th></tr>
     *   <tr><td>无命中 / {@code log}</td><td>{@code 0}</td><td>是</td><td>{@code published}</td></tr>
     *   <tr><td>{@code replace}</td><td>{@code 0}</td><td>是（命中处已打码）</td><td>{@code published}</td></tr>
     *   <tr><td>{@code intercept}</td><td><b>{@code 0}</b></td><td><b>否</b></td>
     *       <td><b>保持 {@code published}</b>（原内容不变）</td></tr>
     *   <tr><td>{@code reject}</td><td><b>{@code 0}</b></td><td><b>否</b></td>
     *       <td><b>保持 {@code published}</b>（原内容不变）</td></tr>
     * </table>
     *
     * <p><b>⭐ 为什么 {@code intercept} 在"编辑"时是拒绝、在"发帖"时是转待审</b>：
     * 两者的<b>起点不同</b>，因此正确的处置也不同：
     * <ul>
     *   <li><b>发帖</b>时内容还不存在，转待审只是"先别公开"，<b>不改变任何已存在的事实</b>，
     *       且审核通过后用户能正常拿到帖子（所以必须返回成功码，见 3.4.1）</li>
     *   <li><b>编辑</b>时帖子<b>已经对外可见</b>。若把修改应用上去并转待审：
     *       ① 会把这帖<b>从所有人的列表里临时撤下</b>，
     *       而它此前是基于"原内容"通过检测才发布的 ——
     *       <b>等于用"新内容"的检测结果去否定"已通过审核的原内容"</b>；
     *       ② 会产生"帖子被编辑后突然消失"的观感，破坏浏览体验；
     *       ③ 需要在"同一帖子同一来源只有一个审核任务"的约束下额外处理重审任务</li>
     * </ul>
     *
     * <p><b>⭐⭐ 而且"拒绝 + 保持原内容"本身就完整防住了绕过</b>：
     * FR-POST-006 担心的绕过路径是"把违规内容发出去"。
     * 拒绝修改意味着<b>违规内容从未进入数据库</b>，而原内容仍是它本来通过检测的样子 ——
     * <b>绕过的目的完全没有达到</b>。这是比"转待审"更彻底的防法。
     *
     * <p><b>⭐ 为什么这种情况返回 {@code code=0} 而不是错误码</b>：
     * 它与"发帖被 reject"是同一类情况 —— 内容不合规，用户需要改的是<b>内容</b>。
     * 前端通过 {@code applied=false} + {@code rejectReason} 展示一句明确的提示
     * （"修改内容不合规，未生效"），这比抛一个 {@code 10001} 让前端
     * 与"参数校验失败"混在一起处理要清晰。
     *
     * <p><b>⚠️ 一个副作用需要知晓</b>：用户被拒后又<b>删除该帖再重发</b>违规内容时，
     * 那条内容会走发帖链路（{@code intercept} → 待审 / {@code reject} → 拒绝），
     * 仍然进不了公开列表。<b>因此"拒绝编辑"不会把用户推向一条能绕过治理的路径。</b>
     *
     * @param postId  帖子 ID
     * @param request 编辑请求（部分更新语义，见 {@code PostUpdateRequest}）
     * @return 编辑结果（含是否生效、当前正文与图片）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10003} 非楼主本人（横向越权）·
     *         {@code 20002} 帖子已销毁 / 已删除 / 状态不支持 ·
     *         {@code 20003} 帖子处于待审 ·
     *         {@code 20005} 引用了无效或不属于本人的图片 ·
     *         {@code 10007} 账号被禁言 · {@code 10001} 参数非法
     */
    PostUpdateResponse updatePost(Long postId, PostUpdateRequest request);

    /**
     * 删除树洞 —— 对应 {@code DELETE /posts/{id}}（3.4.3）。
     *
     * <p><b>⭐ 软删除而非物理删除</b>（置 {@code deleted_at}，并同步置
     * {@code status = 'deleted'} 让行自身自洽）。理由：
     * <ol>
     *   <li><b>审核证据需要留存</b> —— 若该帖正在被举报，
     *       物理删除会让举报失去可核查的对象</li>
     *   <li><b>通知里指向该帖的跳转链接能给出"内容已删除"而非 404</b> ——
     *       用户收到"有人评论了你的树洞"点进去却看到 404，会以为平台出了问题</li>
     * </ol>
     *
     * <p><b>⭐ 与 TTL 销毁的区别（两者语义不同，实现也不同）</b>：
     * <table border="1">
     *   <caption>删除 vs 销毁</caption>
     *   <tr><th></th><th>删除（本节）</th><th>TTL 销毁</th></tr>
     *   <tr><td>触发者</td><td>作者主动</td><td>到期自动</td></tr>
     *   <tr><td>正文</td><td><b>保留</b>（软删除）</td><td><b>物理删除</b></td></tr>
     *   <tr><td>图片文件</td><td>释放（可回收）</td><td>物理删除</td></tr>
     *   <tr><td>状态列</td><td>{@code deleted}</td><td>{@code destroyed}</td></tr>
     * </table>
     * 删除是"作者不想要了"，销毁是"到期自动消失"。
     * <b>把两者混为一谈会让"内容真的消失了"与"内容还在但不显示"无法区分</b> ——
     * 而后者在审核追溯时是必需的。
     *
     * <p><b>⭐ 关联评论一并隐藏</b>：帖子删除后评论没有展示上下文，
     * 留着会形成"孤儿评论"。同时<b>保留评论记录</b>（软删除），供审核追溯。
     *
     * @param postId 帖子 ID
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 帖子 ID 查无记录 ·
     *         {@code 10003} 非楼主本人 ·
     *         {@code 20002} 帖子已删除 / 已销毁
     */
    void deletePost(Long postId);

    /**
     * 首页信息流 —— 对应 {@code GET /posts}（3.4.4）。
     *
     * <p><b>⭐⭐ 四层过滤链，顺序不可颠倒（BR-022）</b>
     * <pre>
     *   ① 校园围墙（school = ?）        ← 最先做，把数据范围从"全平台"缩到"本校"
     *   ② 已屏蔽用户（黑名单）
     *   ③ 限流内容（不进列表）
     *   ④ 已销毁内容
     * </pre>
     * <b>把围墙放第一位是性能考虑</b>：先把数据量缩到本校，后续过滤代价才小。
     * 若把已销毁过滤放前面，等于在全表上先扫一遍。
     *
     * <p><b>⭐ 为什么用游标分页而不是 {@code OFFSET}</b>：
     * 树洞是"持续有新内容插入"的信息流。{@code LIMIT 20 OFFSET 100} 在第 1 页之后
     * 每翻一页都要扫描并丢弃前面所有行；而且<b>翻页期间插入新帖会导致内容重复或漏掉</b>
     * （经典的分页漂移）。游标用"上一页最后一条的 ID"定位，
     * <b>既走主键索引又不受插入影响</b>。
     *
     * <p><b>⭐⭐ {@code liked} / {@code favorited} 必须批量查</b>：
     * 10 条帖子若逐条查点赞状态就是 10 次额外查询（N+1）。
     * 实现上一次性 {@code WHERE user_id = ? AND target_id IN (...)}。
     *
     * @param viewerUserId 当前登录用户 ID；<b>{@code null} 表示未登录</b>
     *                     （此时 {@code liked/favorited} 恒为 false，且 {@code school} 必传）
     * @param school       学校（围墙）；未登录时必传，登录时可空（取用户所属学校）
     * @param emotionTag   情绪标签筛选；空表示不筛选
     * @param cursor       游标（上一页最后一条的帖子 ID）；首页传 {@code null}
     * @param size         每页条数，默认 10、最大 20
     * @return 游标分页结果
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} size 超 20 / cursor 非正 / 未登录且未传 school
     */
    CursorResult<FeedItemResponse> getFeed(Long viewerUserId, String school, String emotionTag,
                                           Long cursor, Integer size);

    /**
     * 帖子详情 —— 对应 {@code GET /posts/{id}}（3.4.5）。
     *
     * <p><b>⭐⭐ 已销毁返回 {@code 20002} 而不是 {@code 10004}（BR-062）</b>：
     * 这是刻意的。404 会让用户以为"链接坏了 / 被删了"，
     * 而"内容已销毁"是产品的<b>预期行为</b>（用户自己设的 TTL）。
     * <b>给出正确的语义，用户才不会觉得平台在偷偷删东西。</b>
     *
     * <p><b>⭐ 可见性规则（本方法最需要小心的一处）</b>：
     * <table border="1">
     *   <caption>详情页可见性</caption>
     *   <tr><th>帖子状态</th><th>作者本人</th><th>其他人 / 游客</th></tr>
     *   <tr><td>{@code published}</td><td>✅ 可见</td><td>✅ 可见</td></tr>
     *   <tr><td>{@code self_only}</td><td>✅ 可见</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>{@code pending}（待审）</td><td>✅ 可见（+ 状态提示）</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>{@code blocked}（已屏蔽）</td><td>✅ 可见（+ 状态提示）</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>{@code destroyed}（已销毁）</td><td>❌ {@code 20002}</td><td>❌ {@code 20002}</td></tr>
     *   <tr><td>已删除（软删除）</td><td>❌ {@code 20002}</td><td>❌ {@code 20002}</td></tr>
     * </table>
     * <b>核心原则：作者总是能看到自己的内容（含其状态），别人只能看到已发布的。</b>
     *
     * <p><b>⚠️ 非作者访问待审 / 屏蔽内容返回 {@code 20002} 而不是 {@code 10003}</b>：
     * 返回"无权限"等于承认"这条内容存在"。
     * 而待审内容的存在本身就是不该被外人知道的信息 ——
     * 攻击者可以用它探测"我的某条内容是不是被拦了"。
     *
     * <p><b>⭐⭐ AI 回复必须过审才返回</b>：只有 {@code review_status = 'passed'} 的回复
     * 才会出现在 {@code aiReply} 字段里。<b>把未过审的 AI 内容展示给用户是不可接受的。</b>
     *
     * @param postId       帖子 ID
     * @param viewerUserId 当前访问者；{@code null} 表示游客（{@code isAuthor} / {@code liked} 恒 false）
     * @return 帖子详情（含 AI 回复，若有且已过审）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 帖子 ID 查无记录 ·
     *         {@code 20002} 已删除 / 已销毁 / 无权查看该状态的内容
     */
    PostDetailResponse getPostDetail(Long postId, Long viewerUserId);

    /**
     * 点赞 / 取消点赞 —— 对应 {@code POST /posts/{id}/like}（3.5.4）。
     *
     * <p><b>⭐⭐ 去重键必须是 {@code user_id}，不能是 {@code anonymousIdentityId}</b>（BR-024）：
     * 若按匿名身份去重，用户只要<b>重新发一个帖子拿到新身份</b>，
     * 就能对同一条内容重复点赞 —— <b>热度排序立刻失真，而且这是刷赞最省力的路径</b>。
     * <br>实现靠唯一索引 {@code uk_user_target_type(user_id, target_type, target_id, type)}。
     *
     * <p><b>⭐ 重复点赞返回幂等成功，不报 {@code 20004}</b>：
     * 用户连点两次是常见误操作（网络慢时尤其）。报错会让用户困惑，
     * 而幂等语义下第二次请求只是"返回当前状态、计数不变" —— 更友好也更符合直觉。
     *
     * <p><b>⭐⭐ 计数必须用数据库原子自增</b>（{@code SET like_count = like_count + 1}）：
     * 写成"查出旧值、加一、写回"在并发下会<b>丢更新</b> ——
     * 两个人同时点赞，可能只 +1。
     *
     * @param postId       帖子 ID
     * @param viewerUserId 当前登录用户（必填，接口要求登录）
     * @param cancel       {@code true} = 取消点赞
     * @return 操作后的状态与**权威计数**
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 帖子不存在 · {@code 20002} 已删除 / 已销毁 / 不可见
     */
    PostInteractionResponse toggleLike(Long postId, Long viewerUserId, boolean cancel);

    /**
     * 收藏 / 取消收藏 —— 对应 {@code POST /posts/{id}/favorite}（3.5.5）。
     *
     * <p>与点赞<b>完全同构</b>（共用 {@code like_record} 表，靠 {@code type} 区分），
     * 因此实现上与 {@link #toggleLike} 共用同一段逻辑，只是换一个 {@code type} 与计数字段。
     *
     * <p><b>⚠️ 收藏列表仅本人可见</b>（FR-INT-002）：{@code GET /user/favorites} 已鉴权。
     * 本方法只负责写入侧。
     *
     * @see #toggleLike(Long, Long, boolean)
     */
    PostInteractionResponse toggleFavorite(Long postId, Long viewerUserId, boolean cancel);

    /**
     * 关键词搜索 —— 对应 {@code GET /posts/search}（3.4.6）。
     *
     * <p><b>⭐⭐ 走的是与信息流**完全相同**的四层过滤链</b>：
     * 文档明确"不允许搜索单独写一套 SQL，否则两处过滤口径必然不一致"。
     * 口径不一致会让搜索能搜到**已屏蔽 / 待审 / 别校**的内容 ——
     * 那等于开了一个绕过内容治理的后门，且从界面上完全看不出来。
     *
     * <p><b>⭐⭐ 全文索引 vs LIKE：按关键词长度自动选择</b>
     * <ul>
     *   <li>长度 ≥ {@code ngram_token_size} → {@code MATCH ... AGAINST}（走索引）</li>
     *   <li>长度 &lt; {@code ngram_token_size} → 自动降级 {@code LIKE}</li>
     * </ul>
     * <b>为什么必须处理这个边界</b>：ngram 分词器按词长切词，
     * <b>短于它的查询词根本不在索引里</b>，用 {@code MATCH} 查必然返回 0 条。
     * 而文档规定关键词是 <b>1-32 字</b> —— 用户搜单字会得到空结果，
     * 会以为功能坏了（而它其实"正确地"执行了一个永远匹配不到的查询）。
     * 本项目<b>实测确认</b>了这一行为（单字 0 命中 / 双字正常命中）。
     *
     * @param viewerUserId 当前访问者；{@code null} 表示游客（不限流，见实现说明）
     * @param school       学校（围墙）；未登录时必传
     * @param keyword      关键词，1-32 字（必填）
     * @param cursor       游标；首页传 {@code null}
     * @param size         每页条数，默认 10、最大 20
     * @return 游标分页结果（结构同 3.4.4）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 关键词为空 / 超 32 字 / size 或 cursor 非法 ·
     *         {@code 20001} 搜索频率超限（30 次/分钟）
     */
    CursorResult<FeedItemResponse> searchPosts(Long viewerUserId, String school,
                                               String keyword, Long cursor, Integer size);

    /**
     * 首页右栏「热门帖子」—— {@code GET /posts/hot}（3.4.7）。
     *
     * <p><b>⭐ 热度 = 点赞×3 + 评论×2 + 收藏×1</b>，且只统计<b>最近 7 天</b>的公开内容。
     * 权重不同是因为三种互动的成本不同：点赞几乎零成本，评论要打字，收藏代表"想回看"。
     * <b>不加时间窗的话，热门会被几个月前的老帖永久占据</b> —— 右栏就成了"历史总榜"。
     *
     * <p><b>⭐ 与列表共用同一套可见性过滤</b>（围墙 + 状态白名单 + 未销毁 + 服务层兜底），
     * 不允许热门另写一套 SQL —— 否则被屏蔽的内容会从右栏漏出来。
     *
     * @param viewerUserId 访问者；{@code null} 为游客
     * @param school       学校；未登录时必传
     * @param size         条数，默认 5、最大 20
     */
    List<HotPostItemResponse> listHotPosts(Long viewerUserId, String school, Integer size);
}
