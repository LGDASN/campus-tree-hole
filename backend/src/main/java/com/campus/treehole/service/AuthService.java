package com.campus.treehole.service;

import com.campus.treehole.dto.request.LoginRequest;
import com.campus.treehole.dto.request.RegisterRequest;
import com.campus.treehole.dto.response.LoginResponse;

/**
 * 认证与账号服务（《接口文档.md》3.1）。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）</b>：Controller 只做参数接收与返回，
 * 业务规则全在本层；本层抛 {@code BizException}，Controller 不写 try-catch。
 *
 * <p><b>⭐ 本接口还承担一项全项目唯一的职责（跨模块硬约束第 4 条）</b>：
 * 匿名身份生成 {@code getOrCreateIdentity(postId, userId)} ——
 * 任何需要匿名身份的地方都只能调它，<b>不允许在 Post/Comment Service 里自己随机昵称</b>。
 * 三条硬规则（贴内稳定、跨贴重随机、贴内不撞名）只允许在本接口的实现类里写一处。
 * （该方法将在阶段二「匿名身份」任务中补充。）
 */
public interface AuthService {

    /**
     * 注册 —— 对应 {@code POST /auth/register}（3.1.1）。
     *
     * <p><b>注册即登录</b>：成功直接返回 token，省掉"注册成功请登录"这一步 ——
     * 校园产品首次使用必须足够短，多一步就多一批流失。
     *
     * @param request 注册请求（已通过 {@code @Valid} 格式校验）
     * @return 登录态（token / userId / role / school / status）
     * @throws com.campus.treehole.common.exception.BizException
     *         手机号已注册、学校不在启用列表、未同意公约 → {@code 10001}
     */
    LoginResponse register(RegisterRequest request);

    /**
     * 登录 —— 对应 {@code POST /auth/login}（3.1.2）。
     *
     * <p><b>⭐ 防账号枚举是本方法的核心设计</b>：手机号不存在、密码错误、
     * 以及"因失败次数过多被锁定"，对<b>未注册手机号</b>一律返回同一个码与文案。
     *
     * <p><b>错误码的返回条件（顺序即优先级）</b>：
     * <table border="1">
     *   <caption>登录的三个错误码</caption>
     *   <tr><th>条件</th><th>返回</th><th>为什么</th></tr>
     *   <tr><td>手机号不存在 或 密码错误</td><td>{@code 10005}</td>
     *       <td><b>不区分</b>，否则可枚举出哪些手机号已注册</td></tr>
     *   <tr><td>手机号存在 且 失败次数达阈值</td><td>{@code 10008}</td>
     *       <td>该号确实存在，告知锁定不会泄露新信息</td></tr>
     *   <tr><td>手机号存在 且 密码正确 但已被封禁</td><td>{@code 10006}</td>
     *       <td><b>放在密码校验之后</b>：封禁账号输错密码也只返回 10005，
     *           不提前暴露"此账号被封"</td></tr>
     * </table>
     *
     * @param request 登录请求
     * @return 登录态（token / userId / role / school / status）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10005} 认证失败 · {@code 10008} 失败过多被锁定 · {@code 10006} 账号已封禁
     */
    LoginResponse login(LoginRequest request);

    /**
     * 退出登录 —— 对应 {@code POST /auth/logout}（3.1.3）。
     *
     * <p><b>为什么 JWT 还需要服务端退出</b>：JWT 是<b>无状态</b>的，
     * 签发后在有效期内无法作废。若退出只在前端清 localStorage，
     * <b>被截获或复制走的 token 在剩余 7 天内仍然可用</b>。
     * 本方法把该 token 的摘要写入 Redis 黑名单（TTL = token 剩余有效期），
     * 之后携带它的请求会在鉴权阶段被拒 —— 成本极低，但堵住了这个洞。
     *
     * <p><b>⭐ 幂等</b>：对同一个 token 重复调用不会报错（黑名单是覆盖写）。
     *
     * <p><b>⭐ Redis 不可用时降级</b>：{@code CacheUtil} 内部已 try-catch，
     * 此时等于"仅前端清除"。<b>退出功能不可因缓存故障而失败</b>
     * （《开发流程文档.md》5.7 降级铁律）—— 用户可以退出，只是该 token 在服务端仍有效。
     *
     * @param authorizationHeader 原始 {@code Authorization} 请求头（含 {@code Bearer } 前缀），
     *                            由 Controller 原样传入，<b>前缀剥离在黑名单那一层统一做</b>
     */
    void logout(String authorizationHeader);

    /**
     * ⭐⭐ 获取或创建匿名身份 —— <b>全项目匿名机制的唯一起点</b>（3.3.1 / 3.3.2）。
     *
     * <p><b>三条硬规则只允许实现在本方法内（《开发流程文档.md》阶段二）</b>：
     *
     * <table border="1">
     *   <caption>匿名身份三条硬规则</caption>
     *   <tr><th>#</th><th>规则</th><th>为什么</th></tr>
     *   <tr><td>①</td><td><b>贴内稳定</b></td>
     *       <td>同一帖子内同一用户必须复用同一昵称，否则"楼主回复自己的帖子"
     *           这类对话会散架（靠 {@code uk_post_user} 唯一索引兜底并发）</td></tr>
     *   <tr><td>②</td><td><b>跨贴重随机</b></td>
     *       <td><b>最关键的一条</b>：若不同帖子间昵称稳定，
     *           搜索一次昵称就能聚合出这个人的全部发言 —— 匿名当场失效，等同实名</td></tr>
     *   <tr><td>③</td><td><b>贴内不撞名</b></td>
     *       <td>一个热帖几百人评论，词表仅 72,000 组合，重名概率不低。
     *           重名会让读者误以为是同一人（靠 {@code uk_post_name} 兜底）</td></tr>
     * </table>
     *
     * <p><b>⚠️ 任何需要匿名身份的地方都必须调本方法</b>
     * （《项目结构文档.md》第四章第 4 条硬约束）：
     * <b>不允许在 Post/Comment Service 里自己随机昵称</b> ——
     * 一旦有两处实现，规则就会慢慢漂移，而这类 bug 只在"跨贴搜索"时才暴露，
     * 开发期几乎不可能发现。
     *
     * @param postId 帖子 ID。
     *               <ul>
     *                 <li><b>有值</b>：编辑已有帖子 / 在帖子下评论 → 走规则 ①（贴内稳定）</li>
     *                 <li><b>为 {@code null}</b>：发布新帖前预览（此时帖子还没有 ID）→
     *                     <b>只生成候选身份、不落库</b></li>
     *               </ul>
     * @param userId 真实用户 ID（来自 {@code UserContext}，<b>不会出现在返回值里</b>）
     * @return 身份视图（见 {@link IdentityView}，物理上不含 {@code userId}）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 指定帖子不存在
     */
    IdentityView getOrCreateIdentity(Long postId, Long userId);

    /**
     * 为**新帖**创建并落库一个贴抛匿名身份（供 {@code POST /posts} 使用）。
     *
     * <p><b>⭐ 与 {@link #getOrCreateIdentity} 的区别，以及为什么必须分开</b>：
     * <ul>
     *   <li>{@code getOrCreateIdentity(null, userId)} 是"**发布前预览**"语义 ——
     *       它刻意<b>不落库</b>，因为用户反复点"换一个"不应产生垃圾身份记录</li>
     *   <li>本方法是"**真的要发帖了**"语义 —— 身份必须真实存在，
     *       因为 {@code post.anonymous_identity_id} 要指向它</li>
     * </ul>
     *
     * <p><b>⚠️ 但昵称生成规则不重复实现</b>：本方法内部仍复用同一套词表与三条硬规则
     * （贴内稳定 / 跨贴重随机 / 贴内不撞名）——
     * 《项目结构文档.md》第四章第 4 条要求这三条规则**只允许有一处实现**。
     *
     * <p><b>⚠️ 返回的身份 {@code postId} 为 {@code null}</b>：
     * 调用方（PostService）在插入帖子之后必须**回填 post_id**，
     * 否则该帖在"我的树洞"里查不到（那里按 {@code post_id IS NOT NULL} 过滤身份）。
     *
     * @param userId 当前登录用户
     * @return 已落库的身份（{@code postId} 待调用方回填）
     */
    IdentityView createIdentityForNewPost(Long userId);

    /**
     * 反查"某个帖子属于哪个用户"—— <b>本项目唯一允许的匿名身份反查入口</b>。
     *
     * <p><b>⭐⭐ 为什么这个反查必须收口在这里</b>：
     * 匿名隔离的核心是"内容表不存 user_id"，要判断归属就必须走
     * {@code post.anonymous_identity_id → anonymous_identity.user_id} 这条链路。
     * 若允许各 Service 自己写这个 JOIN：
     * <ul>
     *   <li><b>反查逻辑会散落在多个模块</b>，隔离设计的审查面成倍扩大</li>
     *   <li>更难发现"有人顺手把 {@code user_id} 也 select 出来放进 DTO"这类泄露</li>
     * </ul>
     * 收口成这一个方法后，<b>"谁能反查身份"变成一处可审计的代码</b>。
     *
     * <p><b>⚠️ 返回 {@code null} 的三种情况必须由调用方区分</b>：
     * <ol>
     *   <li>帖子不存在</li>
     *   <li>帖子引用的身份不存在（数据不一致）</li>
     *   <li>帖子从未绑定身份（理论上不会发生）</li>
     * </ol>
     * 因此调用方<b>不要用 {@code null} 直接回"无权限"</b>，
     * 而应先确认帖子存在、再判归属 —— 否则帖子不存在时会误报 `10003`（无权限）
     * 而不是 `20002`（内容状态非法），前端提示会让人困惑。
     *
     * <p><b>⚠️ 本方法只返回 ID，不返回手机号或昵称</b>：
     * 它服务于"鉴权判断"，不是"身份展示"。要展示匿名昵称请用 {@code IdentityView}。
     *
     * @param postId 帖子 ID
     * @return 该帖所属用户 ID；无法确定时返回 {@code null}
     */
    Long ownerIdOfPost(Long postId);

    /**
     * 反查某条**评论**的作者用户 ID。
     *
     * <p><b>⭐ 为什么需要它、且必须走这里</b>：
     * 审核处置要给作者发通知，就必须知道"通知谁"；
     * 而 {@code comment} 表里只有 {@code anonymous_identity_id}，没有 {@code user_id}
     * （匿名隔离的设计要求）。因此必须经身份表反查。
     *
     * <p><b>⭐⭐ 这与 {@link #ownerIdOfPost} 是同一条纪律的延伸</b>：
     * 「匿名身份 → 真实用户」的反查<b>只允许在两个受控入口里发生</b>，
     * 其他任何地方都不该自己写"identity → user"的查询。
     * 理由：<b>反查是匿名性的唯一出口</b>，出口越多越难守；
     * 只有一处/两处受控入口时，代码评审只需要看这两个方法。
     *
     * <p><b>⚠️ 它只用于"处置流程"（发通知、执行封禁），
     * 绝不用于"展示"</b> —— 审核员看到的内容里没有 userId，
     * 这是 {@code AuditPostVO} 用结构保证的。
     *
     * <p><b>⚠️ 已知边界</b>：返回 {@code null} 表示无法确定（评论已逻辑删除、
     * 身份记录缺失、数据不一致）。调用方应<b>照常完成处置</b>，
     * 只是把通知标记为未发送（{@code notified=false}）——
     * <b>不能因为"通知不到"就放弃处置</b>，那会让违规内容留在线上。
     *
     * @param commentId 评论 ID
     * @return 评论所属用户 ID；无法确定时返回 {@code null}
     */
    Long ownerIdOfComment(Long commentId);
}
