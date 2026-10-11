package com.campus.treehole.service;

import com.campus.treehole.dto.request.PostCreateRequest;
import com.campus.treehole.dto.request.PostUpdateRequest;
import com.campus.treehole.dto.response.PostCreateResponse;
import com.campus.treehole.dto.response.PostUpdateResponse;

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
}
