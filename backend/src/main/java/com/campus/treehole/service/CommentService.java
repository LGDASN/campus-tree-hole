package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.request.CommentCreateRequest;
import com.campus.treehole.dto.response.CommentCreateResponse;
import com.campus.treehole.dto.response.CommentDeleteResponse;
import com.campus.treehole.dto.response.CommentItemResponse;

/**
 * 评论服务（《接口文档.md》3.5）—— 互动模块的核心。
 *
 * <p><b>当前实现范围</b>：发表评论 3.5.1。
 * 评论列表 3.5.2 与删除评论 3.5.3 在后续任务中补充。
 */
public interface CommentService {

    /**
     * 发表评论 / 回复 —— 对应 {@code POST /posts/{id}/comments}（3.5.1）。
     *
     * <p><b>⭐⭐ 层级只允许两级（本接口最关键的约束）</b>：
     * {@code parentId} <b>只能指向一级评论</b>。若允许指向二级评论，
     * 会出现"回复的回复的回复"，<b>前端渲染与后端查询都会失控</b> ——
     * 渲染要递归、查询要递归，且每一层都要考虑"被删了怎么显示"。
     *
     * <p>服务端校验：查出 {@code parentId} 对应评论，
     * <b>若它的 {@code parent_id} 不为 NULL 就拒绝</b>（{@code 10001}）。
     * <b>不能只信前端传参</b> —— 前端不展示"回复二级评论"的按钮，
     * 但脚本可以直接构造请求。
     *
     * <p><b>⭐⭐ 评论者身份：复用该帖内已有的身份</b>（BR-041）
     *
     * <p>规则是"同一帖子内身份稳定"：同一个人多次评论必须用同一个昵称，
     * 否则用户会发现"我每次评论都换个名字"，对身份机制失去信任。
     *
     * <p>实现上复用 {@code AuthService.getOrCreateIdentity(postId, userId)} ——
     * 它先按 {@code uk_post_user(post_id, user_id)} 查已有身份，
     * 查不到才创建。<b>因此"贴内稳定"是唯一索引在结构上保证的，不靠代码自觉。</b>
     *
     * <p><b>⭐ "与楼主不同的身份"是怎么实现的</b>：
     * 楼主已经有身份了（发帖时创建并回填了 {@code post_id}），
     * 他评论时 {@code getOrCreateIdentity} 会**查到并复用那一个**；
     * 其他人查不到自己的身份，于是各自新建。
     * <b>两者自然分离，不需要额外判断"你是不是楼主"。</b>
     *
     * <p><b>⭐ 评论走同步敏感词检测，与发帖一致</b>：
     * 命中 {@code intercept} → 状态为 {@code pending}（仍返回 {@code code=0}）；
     * 命中 {@code reject} → 拒绝（{@code 10001}，不落库）。
     *
     * @param postId  帖子 ID
     * @param userId  当前登录用户
     * @param request 评论内容与父评论 ID
     * @return 新评论 ID、使用的昵称、状态
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10007} 账号被禁言 ·
     *         {@code 20001} 超过评论频率限制（30 条/小时，BR-044）·
     *         {@code 20002} 帖子已删除 / 已销毁 / 不可见 ·
     *         {@code 10004} {@code parentId} 对应的评论不存在 ·
     *         {@code 10003} 父评论不属于本帖 ·
     *         {@code 10001} 内容为空或超 1000 字、
     *         **{@code parentId} 指向二级评论**、命中 reject 级词条
     */
    CommentCreateResponse createComment(Long postId, Long userId, CommentCreateRequest request);

    /**
     * 评论列表 —— 对应 {@code GET /posts/{id}/comments}（3.5.2）。
     *
     * <p><b>⭐ 结构：一级评论 + 各自内嵌的二级回复，按时间**正序**</b>
     * （评论区是对话，正序才读得通；与首页信息流的倒序相反）。
     *
     * <p><b>⭐⭐ 每个一级评论只内嵌最近 3 条回复</b>：
     * 内嵌的代价是单页数据量偏大 —— 一页 10 条一级评论，
     * 若每条带 50 条回复，单次响应就有 500 条。限制 3 条让响应体大小可预期。
     *
     * <p><b>⚠️ "最近 3 条"指按创建时间<b>正序</b>的前 3 条</b>（即最早的 3 条）——
     * 这样前端看到的是"这条评论下对话的开头"，读起来是连贯的；
     * 若取时间上最后 3 条，用户会看到一段没有前文的对话。
     *
     * <p><b>⚠️ 文档提到的"展开更多（带 {@code parentId} 参数）"未实现</b>：
     * 3.5.2 的请求参数表里<b>没有定义 {@code parentId}</b>。
     * 契约里没写的参数不应凭空实现 —— 那样前端无从得知它的存在与语义。
     * <b>若将来要做，需要先把它写进请求参数表。</b>
     *
     * <p><b>⭐⭐ 可见性规则（与 3.4.5 详情页同一套思路）</b>：
     * <table border="1">
     *   <caption>评论可见性</caption>
     *   <tr><th>评论状态</th><th>作者本人</th><th>其他人 / 游客</th></tr>
     *   <tr><td>{@code published}</td><td>✅</td><td>✅</td></tr>
     *   <tr><td>{@code pending}（待审）</td><td>✅（+ 状态由前端标注）</td><td>❌ 不出现</td></tr>
     *   <tr><td>{@code blocked} / {@code deleted}</td><td>❌ 不出现</td><td>❌ 不出现</td></tr>
     * </table>
     *
     * <p><b>⭐ 已删除的回复会被隐藏，且不影响兄弟回复的展示</b>：
     * 每个一级评论下的回复列表是**独立过滤**的 ——
     * 删掉其中一条，其余的照常显示，不会出现"回复悬空"或整段消失。
     *
     * <p><b>⚠️ 本接口对"被删除的一级评论下的回复"不做上移</b>：
     * 文档提到"子回复上移到父评论位置展示"，但**上移后的回复归属于谁、如何分页、
     * {@code @} 谁都不清楚**（父评论已删，{@code replyToName} 无解）。
     * 在契约未明确的情况下贸然实现，风险大于收益 ——
     * 当前的实现保证"删一条回复不影响其它回复"，这已覆盖绝大多数实际场景。
     * 这条差异<b>已如实记录在接口文档中</b>。
     *
     * @param postId       帖子 ID
     * @param viewerUserId 当前访问者；{@code null} 表示游客
     * @param cursor       游标（上一页最后一条一级评论的 ID）；首页传 {@code null}
     * @param size         每页条数，默认 10、最大 20
     * @return 游标分页的一级评论列表（每条内嵌最多 3 条回复）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 帖子不存在 · {@code 20002} 帖子已删除 / 已销毁 / 不可见 ·
     *         {@code 10001} size / cursor 非法
     */
    CursorResult<CommentItemResponse> listComments(Long postId, Long viewerUserId,
                                                    Long cursor, Integer size);

    /**
     * 删除评论 —— 对应 {@code DELETE /comments/{id}}（3.5.3）。
     *
     * <p><b>⭐ 只有评论者本人能删</b>（FR-INT-005）。
     * 楼主删除他人评论（FR-INT-006）属 P1，本接口<b>不做</b> ——
     * 它需要单独的路径（{@code DELETE /posts/{postId}/comments/{id}}）与
     * 不同的权限模型，且<b>必须记入操作日志</b>
     * （否则会成为"楼主随意删差评"的滥用通道）。
     *
     * <p><b>⭐⭐ 删一级评论会级联软删它的二级回复</b>（本项目在契约未明确处的取舍）：
     * <ul>
     *   <li><b>对话完整性</b>：删掉提问却留下回答，读者看到的是断裂的对话</li>
     *   <li><b>{@code comment_count} 能保持精确</b>：一次 {@code UPDATE} 拿到真实条数</li>
     *   <li><b>"上移"方案在契约里同样说不清</b>：归谁、{@code @} 谁、如何分页都没有答案</li>
     * </ul>
     *
     * <p><b>⭐ 软删除保留记录</b>：与帖子删除同理，供审核追溯。
     *
     * <p><b>⚠️ 本方法会使 {@code post.comment_count} 递减</b>
     * （减 1 + 被级联删除的回复数），且<b>用 {@code CASE} 兜底防止无符号下溢</b> ——
     * ⚠️ <b>不能用 {@code GREATEST(count - N, 0)}</b>：{@code comment_count} 是
     * {@code INT UNSIGNED}，MySQL 在无符号列上减到负数会<b>在计算阶段直接报错 1690</b>，
     * {@code GREATEST} 来不及兜底（详见实现类的说明与实测对比）。
     *
     * @param commentId 评论 ID
     * @param userId    当前登录用户（必须与评论作者一致）
     * @return 被删评论 ID 与连带删除的回复数（供操作日志记快照、供前端给诚实提示）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 评论不存在或已被删除 ·
     *         {@code 10003} 不是本人发表的评论
     */
    CommentDeleteResponse deleteComment(Long commentId, Long userId);
}
