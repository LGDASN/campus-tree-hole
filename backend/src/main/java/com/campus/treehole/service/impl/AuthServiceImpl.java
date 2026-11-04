package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.common.util.NicknameGenerator;
import com.campus.treehole.dto.request.LoginRequest;
import com.campus.treehole.dto.request.RegisterRequest;
import com.campus.treehole.dto.response.LoginResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.UserRole;
import com.campus.treehole.enums.UserStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.JwtUtil;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.service.AuthService;
import com.campus.treehole.service.IdentityView;
import com.campus.treehole.service.SchoolService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 认证与账号服务实现（《接口文档.md》3.1）。
 *
 * <p><b>当前实现范围</b>：注册 3.1.1、登录 3.1.2。退出 / 改密 / 资料将在后续任务中补充。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    /** 连续登录失败达此次数即锁定（FR-ACC-008） */
    private static final int LOGIN_MAX_FAIL = 5;

    /** 锁定时长与失败计数窗口（一致：窗口内不再失败就自动清零） */
    private static final Duration LOGIN_LOCK_DURATION = Duration.ofMinutes(10);

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final CacheUtil cacheUtil;

    /**
     * ⭐ 学校校验走 {@link SchoolService} 而**不是** {@code SchoolConfig}：
     * 学校白名单现在是数据库中的 {@code school} 表（管理端可增删启停），
     * <b>数据源必须唯一</b> —— 否则会出现"管理端停用了某校，但注册依然能用它"。
     * {@code SchoolConfig} 已降级为"首次启动的初始值"。
     */
    private final SchoolService schoolService;

    /** ⭐ 匿名身份相关 —— 只在 {@link #getOrCreateIdentity} 里使用（三条硬规则的唯一实现处） */
    private final AnonymousIdentityMapper identityMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;

    /**
     * 注册 —— 对应 {@code POST /auth/register}（3.1.1）。
     *
     * <p><b>执行顺序（顺序本身是设计的一部分，不要重排）</b>：
     * <ol>
     *   <li><b>同意公约校验</b> —— 放在最前。未同意时不应读取或写入任何用户数据，
     *       这是合规要求（BR-004）而非普通字段校验</li>
     *   <li><b>学校校验</b> —— 在查库之前做。学校非法是"参数问题"，
     *       不该产生一次数据库查询；同时也避免用它去探测手机号是否存在</li>
     *   <li><b>手机号判重（SELECT）</b> —— 目的是给出友好提示</li>
     *   <li><b>落库（INSERT）</b> —— <b>真正的唯一性保证</b>，靠 {@code uk_phone}</li>
     *   <li>签发 token 返回</li>
     * </ol>
     *
     * <p><b>⭐ 为什么第 3 步和第 4 步都要做（不是重复劳动）</b>：
     * 第 3 步的 SELECT 在并发下<b>必然会漏</b> —— 两个请求可能同时查到"未注册"。
     * 但它能把 99% 的重复注册拦在写库前，给出明确提示；
     * 第 4 步的唯一索引才是最终防线，负责那 1% 的并发情形。
     * 两者职责不同：一个管体验，一个管正确性。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse register(RegisterRequest request) {
        // ---- 1. 必须显式同意公约（BR-004：不得默认勾选）----
        if (!Boolean.TRUE.equals(request.getAgreed())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请先阅读并同意社区公约与隐私政策");
        }

        String phone = request.getPhone().trim();
        String school = request.getSchool().trim();

        // ---- 2. 学校必须存在且已启用（内容围墙，FR-ACC-003）----
        // ⭐ 走 SchoolService（数据库 school 表）而不是静态配置 ——
        //    这样管理端停用某校后，注册立刻不能再选它
        if (!schoolService.isAllowed(school)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "暂不支持该学校，请从列表中选择");
        }

        // ---- 3. 手机号判重（体验层：给出明确提示）----
        // 注意用 selectCount 而非 selectOne：不把整个 User 对象（含 passwordHash）取进内存
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getPhone, phone));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "该手机号已注册，请直接登录");
        }

        // ---- 4. 落库（正确性层：uk_phone 唯一索引兜底并发）----
        User user = new User();
        user.setPhone(phone);
        // ⭐ BCrypt 加盐哈希：同一密码每次结果不同，彩虹表失效
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setSchool(school);
        user.setRole(UserRole.USER.getCode());          // 注册一律普通用户；管理端账号不开放注册
        user.setStatus(UserStatus.NORMAL.getCode());

        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // 并发重复注册：两个请求同时通过了第 3 步，这里由唯一索引拦住。
            // 对外与第 3 步返回同一个码和同一句文案 ——
            // 用户不应该感知到"我是被 SELECT 拦的还是被索引拦的"。
            log.warn("并发重复注册被唯一索引拦截：phone={}", MaskUtil.maskPhone(phone));
            throw new BizException(ErrorCode.PARAM_ERROR, "该手机号已注册，请直接登录");
        }

        // ---- 5. 注册即登录：直接签发 token ----
        String token = jwtUtil.generate(user.getId(), user.getRole(), user.getSchool());

        log.info("新用户注册成功：userId={}, school={}", user.getId(), school);

        return buildLoginResponse(user, token);
    }

    // ==================================================================================
    //  登录（3.1.2）
    // ==================================================================================

    /**
     * 登录 —— 对应 {@code POST /auth/login}（3.1.2）。
     *
     * <p><b>⭐ 执行顺序即安全设计，不要重排</b>：
     * <ol>
     *   <li><b>查用户</b> —— 只查一次，后续分支都基于它判断</li>
     *   <li><b>锁定检查（仅当用户存在）</b> —— 用户不存在时<b>不返回锁定码</b>，
     *       否则攻击者可反复试错、通过"是否被锁"反推手机号是否注册</li>
     *   <li><b>密码校验</b> —— 失败则累加计数，<b>统一返回 10005</b></li>
     *   <li><b>封禁校验（在密码校验之后）</b> —— 封禁账号输错密码也只返回 10005，
     *       不提前暴露"此账号被封"</li>
     * </ol>
     *
     * <p><b>⚠️ 用户不存在时也要走一次 BCrypt 比对</b>：见 {@link #fakePasswordCheck()} 的说明。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse login(LoginRequest request) {
        String phone = request.getPhone().trim();
        String phoneDigest = MaskUtil.digestPhone(phone);
        String failKey = CacheKeys.loginFail(phoneDigest);
        String lockKey = CacheKeys.loginLock(phoneDigest);

        // ---- 1. 查用户 ----
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, phone));

        // ---- 2. 锁定检查（仅当用户确实存在）----
        if (user != null && cacheUtil.hasKey(lockKey)) {
            log.warn("账号处于锁定期，拒绝登录：phone={}", MaskUtil.maskPhone(phone));
            throw new BizException(ErrorCode.ACCOUNT_LOCKED);
        }

        // ---- 3. 密码校验 ----
        boolean passwordOk;
        if (user == null) {
            // ⭐ 用户不存在时**仍执行一次 BCrypt 比对**，只为让响应耗时与"密码错误"一致。
            //    否则"未注册"会明显更快返回，攻击者用响应时间即可枚举手机号 ——
            //    这是时序侧信道（timing side channel），比错误码差异更隐蔽。
            fakePasswordCheck();
            passwordOk = false;
        } else {
            passwordOk = passwordEncoder.matches(request.getPassword(), user.getPasswordHash());
        }

        if (!passwordOk) {
            onLoginFailure(MaskUtil.maskPhone(phone), failKey, lockKey, user != null);
            // ⭐ 统一返回：手机号不存在与密码错误用同一个码、同一句文案
            throw new BizException(ErrorCode.LOGIN_FAILED);
        }

        // ---- 4. 封禁校验（刻意放在密码校验之后）----
        if (UserStatus.BANNED.getCode().equals(user.getStatus())) {
            log.warn("封禁账号尝试登录：userId={}", user.getId());
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }

        // ---- 5. 登录成功：清理失败计数、更新最后登录时间、签发 token ----
        cacheUtil.delete(failKey);
        cacheUtil.delete(lockKey);

        User update = new User();
        update.setId(user.getId());
        update.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(update);

        String token = jwtUtil.generate(user.getId(), user.getRole(), user.getSchool());
        log.info("登录成功：userId={}, role={}, school={}", user.getId(), user.getRole(), user.getSchool());

        return buildLoginResponse(user, token);
    }

    /**
     * 登录失败时的计数与锁定处理（FR-ACC-008）。
     *
     * <p><b>⭐ {@code recordFailure} 的含义</b>：只有"该手机号确实注册过"时才累计失败次数。
     * 未注册的手机号不计数 —— 否则攻击者可以随意填 5 个不存在的号码把它们的计数刷满，
     * 而这些计数毫无意义（那些号永远不会来登录），只是白白占用 Redis。
     *
     * <p><b>Redis 不可用时整体降级</b>：{@code CacheUtil} 内部已 try-catch，
     * {@code increment} 失败返回 -1，此时不锁定 —— <b>宁可暂时放松防爆破，也不能让登录功能本身不可用</b>
     * （《开发流程文档.md》5.6 节：Redis 故障不得影响核心链路）。
     */
    private void onLoginFailure(String maskedPhone, String failKey, String lockKey, boolean userExists) {
        if (!userExists) {
            log.warn("登录失败（手机号未注册）：phone={}", maskedPhone);
            return;   // 未注册不计数，见方法注释
        }

        long fails = cacheUtil.increment(failKey, LOGIN_LOCK_DURATION);
        if (fails == -1) {
            // Redis 不可用：降级放行，不锁定
            log.warn("[降级] 登录失败计数不可用（Redis 异常），本次不计数、不锁定");
            return;
        }

        log.warn("登录失败：phone={}, 本次为第 {} 次失败", maskedPhone, fails);

        if (fails >= LOGIN_MAX_FAIL) {
            cacheUtil.set(lockKey, "1", LOGIN_LOCK_DURATION);
            log.warn("登录失败达 {} 次，账号锁定 {} 分钟", LOGIN_MAX_FAIL, LOGIN_LOCK_DURATION.toMinutes());
        }
    }

    /**
     * 对固定假哈希做一次 BCrypt 比对，用于抹平"用户不存在"的响应时间差。
     *
     * <p><b>为什么需要它</b>：BCrypt 单次比对约几十毫秒，而"查不到用户"几乎瞬间返回。
     * 攻击者只要测量响应时间，就能区分"手机号已注册（走了 BCrypt）"与"未注册（没走）"，
     * 从而绕过错误码防枚举的设计。<b>增加这一次无用计算，是为了让两种情况的耗时接近。</b>
     *
     * <p>该哈希是 {@code "dummy-password-for-timing"} 的 BCrypt 值，与本项目任何真实密码无关，
     * 仅用于消耗与真实比对相当的计算量。
     */
    private void fakePasswordCheck() {
        passwordEncoder.matches("dummy-password-for-timing",
                "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
    }

    /** 组装登录态响应 —— 注册与登录共用，避免两处字段不同步 */
    private LoginResponse buildLoginResponse(User user, String token) {
        LoginResponse response = new LoginResponse();
        response.setToken(token);
        response.setUserId(user.getId());
        response.setRole(user.getRole());
        response.setSchool(user.getSchool());
        response.setStatus(user.getStatus());
        return response;
    }

    /**
     * 退出登录 —— 对应 {@code POST /auth/logout}（3.1.3）。
     *
     * <p><b>实现只有一行核心逻辑</b>：把 token 摘要写入 Redis 黑名单。
     * 真正的作废动作发生在 <b>下一次请求的鉴权阶段</b> ——
     * {@code JwtUtil.parse()} 会查黑名单，命中则返回 {@code null}，
     * 于是过滤器视为"未登录"，受保护接口返回 {@code 10002}。
     *
     * <p><b>⭐ 这里不需要（也不能）删除任何数据库数据</b>：
     * JWT 是无状态的，token 本身不落库，所以"退出"只能是"把它记进黑名单"。
     *
     * <p><b>前端职责</b>：拿到 {@code code=0} 后清除本地的 token 与用户信息。
     * 服务端黑名单与前端清除<b>两者都要做</b>——前者防 Token 复用，后者是体验。
     */
    @Override
    public void logout(String authorizationHeader) {
        // 剥离 "Bearer " 前缀；Controller 已保证本接口带 @RequireLogin，
        // 因此走到这里必然有合法 token（此处仍做一次剥离的容错，见 JwtUtil.stripPrefix）
        String token = JwtUtil.stripPrefix(authorizationHeader);
        if (token == null || token.isBlank()) {
            // 理论上不可达（@RequireLogin 已拦截无 token 的请求）。
            // 真出现了说明拦截器配置有变动，记录 warn 便于发现，但不报错——
            // 退出的语义是"让当前会话失效"，无 token 时前端清除本地即可。
            log.warn("退出登录时未取到 token（拦截器配置可能有变动）");
            return;
        }

        // invalidate 内部会：
        //   ① 计算 token 剩余有效期作为黑名单 TTL（已过期则直接跳过，不浪费 Redis 空间）
        //   ② 存 SHA-256 摘要而非 token 原文（Redis 被读取也无法用于伪造）
        //   ③ Redis 异常时降级为仅记 warn，不抛异常
        jwtUtil.invalidate(token);

        log.info("退出登录：userId={}", UserContext.getUserIdOrNull());
    }

    // ==================================================================================
    //  ⭐⭐ 匿名身份 —— 三条硬规则的唯一实现处
    // ==================================================================================

    /** 贴内昵称冲突时的重试上限（《开发流程文档.md》规定 5 次） */
    private static final int NAME_RETRY = 5;

    /**
     * 为**新帖**创建并落库一个贴抛身份（供 {@code POST /posts} 使用）。
     *
     * <p><b>⭐ 实现要点</b>：直接复用 {@link #createIdentity} 的核心逻辑
     * （词表 + 重试 + 后缀兜底），因此三条硬规则**仍然只有一处实现**。
     *
     * <p><b>⚠️ 与"预览"路径的关键差异</b>：{@code getOrCreateIdentity(null, userId)}
     * 返回未落库的候选身份（避免反复预览产生垃圾记录）；
     * 本方法**必须落库**，因为 {@code post.anonymous_identity_id} 要指向一个真实存在的行。
     *
     * <p><b>⚠️ 落库时 {@code post_id} 为 {@code null}</b>：此时帖子还没插入（拿不到 ID）。
     * 调用方插入帖子后必须回填 post_id ——
     * 否则该帖在"我的树洞"里查不到（那两个接口都按 {@code post_id IS NOT NULL} 过滤身份）。
     *
     * <p><b>⭐ 为什么不传一个"临时正数 postId"来占位</b>：
     * {@code post_id} 是 {@code BIGINT UNSIGNED}，传负数会直接报错；
     * 而传一个假的正数更糟 —— 那会让 {@code uk_post_user} 与 {@code uk_post_name}
     * 在一个不存在的帖子下生效，造成难以理解的唯一键冲突。
     * <b>用 NULL 是唯一语义正确且类型安全的选择。</b>
     *
     * <p><b>⚠️ {@code uk_post_name} 在 {@code post_id} 为 NULL 时不生效</b>：
     * MySQL 的唯一索引不约束 NULL，因此并发发帖时同一用户可能拿到同名身份。
     * <b>这可以接受</b>：身份只在同一个帖子内被一起展示，
     * 跨帖同名不影响任何展示逻辑（反而符合"跨贴重随机"的独立性）。
     */
    @Override
    public IdentityView createIdentityForNewPost(Long userId) {
        return createIdentity(null, userId, IdentityScope.POST);
    }

    /**
     * 反查"某个帖子属于哪个用户" —— 本项目唯一允许的匿名身份反查入口。
     *
     * <p><b>⭐⭐ 为什么必须收口在这里（而不是各 Service 自己 JOIN）</b>：
     * 匿名隔离的核心是"内容表不存 {@code user_id}"，判断归属必须走
     * {@code post.anonymous_identity_id → anonymous_identity.user_id}。
     * 若让每个模块自己写这段 JOIN：
     * <ul>
     *   <li>反查逻辑散落各处，<b>隔离设计的审查面成倍扩大</b> ——
     *       将来审计"哪些地方能反查出作者"时，得翻遍所有 Service</li>
     *   <li>更难发现"有人顺手把 {@code user_id} 也带进了出参 DTO"这类泄露</li>
     * </ul>
     * 收口成一个方法后，<b>"谁能反查身份"就是一处可审计的代码</b>。
     *
     * <p><b>⭐ 两次查询而不是一次 JOIN</b>：本项目只允许在这个方法里反查，
     * 且两次查询都是主键查询（命中索引、走缓存概率高）。
     * 用 JOIN 虽然少一次往返，但会让"反查"这件事看起来像普通的表关联查询，
     * <b>反而淡化了它是一次敏感操作的事实</b>。
     */
    @Override
    public Long ownerIdOfPost(Long postId) {
        if (postId == null) {
            return null;
        }
        Post post = postMapper.selectById(postId);
        if (post == null || post.getAnonymousIdentityId() == null) {
            return null;
        }
        AnonymousIdentity identity = identityMapper.selectById(post.getAnonymousIdentityId());
        return identity == null ? null : identity.getUserId();
    }

    /**
     * 反查某条评论的作者用户 ID —— 「匿名身份 → 真实用户」的**第二个受控入口**。
     *
     * <p><b>⭐⭐ 为什么与 {@link #ownerIdOfPost} 一样坚持"两次主键查询"而不用 JOIN</b>：
     * 用 JOIN 虽然少一次往返，但会让"反查"看起来像一次普通的表关联查询，
     * <b>反而淡化了它是一次敏感操作的事实</b>。
     * 反查是匿名性的<b>唯一出口</b>，出口越少、越显眼越好。
     *
     * <p><b>⚠️ 只服务处置流程</b>（审核处置要给作者发通知 / 执行封禁），
     * 绝不用于展示 —— 审核出参里没有 {@code userId}，那由 {@code AuditPostVO} 结构保证。
     *
     * <p><b>⚠️ 返回 {@code null} 不是错误</b>：评论可能已被逻辑删除
     * （{@code @TableLogic} 会让 {@code selectById} 查不到），
     * 此时处置仍应继续，只是通知发不出去（{@code notified=false}）。
     */
    @Override
    public Long ownerIdOfComment(Long commentId) {
        if (commentId == null) {
            return null;
        }
        Comment comment = commentMapper.selectById(commentId);
        if (comment == null || comment.getAnonymousIdentityId() == null) {
            return null;
        }
        AnonymousIdentity identity = identityMapper.selectById(comment.getAnonymousIdentityId());
        return identity == null ? null : identity.getUserId();
    }

    /**
     * ⭐⭐ 获取或创建匿名身份 —— 三条硬规则的唯一实现处（3.3.1 / 3.3.2）。
     *
     * <p><b>三条规则如何落地</b>：
     * <ol>
     *   <li><b>贴内稳定</b>：第一步按 {@code (post_id, user_id)} 查，命中直接返回。
     *       并发下靠 {@code uk_post_user} 唯一索引兜底 ——
     *       两个请求同时插入必有一个失败，捕获后<b>改为查回已存在的那条</b>（而不是报错）。</li>
     *   <li><b>跨贴重随机</b>：每次调用都<b>重新生成</b>候选昵称，从不复用别的帖子的昵称。
     *       这条不需要额外代码，而是"查库只用 {@code (post_id, user_id)} 这一个条件"的必然结果 ——
     *       <b>⚠️ 绝不能为了"省一次随机"去按 {@code user_id} 查已有昵称</b>，
     *       那正好会破坏这条最关键的安全属性。</li>
     *   <li><b>贴内不撞名</b>：插入前查一次 {@code (post_id, display_name)}，冲突则重试；
     *       重试耗尽后加随机后缀兜底（否则用户会"发不出评论"且无法自行解决）。
     *       并发下靠 {@code uk_post_name} 兜底。</li>
     * </ol>
     *
     * <p><b>⚠️ 顺序很关键</b>：<b>必须先查 {@code (post_id, user_id)} 复用</b>，
     * 再考虑生成新昵称。若反过来，同一用户在同一帖子的每次评论都会换昵称，
     * 规则 ① 直接失效，而且这种 bug 只在"同一人多次评论同一帖"时才看得出来。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public IdentityView getOrCreateIdentity(Long postId, Long userId) {
        if (postId == null) {
            // 发布新帖前预览：帖子还没有 ID，无法绑定身份。
            // 只返回候选（不落库），避免"反复点换一个"产生垃圾记录（接口文档 3.3.1）。
            return newCandidate(IdentityScope.POST);
        }

        // 校验帖子存在（避免为不存在的帖子造出身份记录）
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在或已删除");
        }

        // ---- 规则 ①：贴内稳定。按 (post_id, user_id) 查，命中即复用 ----
        AnonymousIdentity existing = identityMapper.selectOne(
                new LambdaQueryWrapper<AnonymousIdentity>()
                        .eq(AnonymousIdentity::getPostId, postId)
                        .eq(AnonymousIdentity::getUserId, userId));
        if (existing != null) {
            log.debug("复用已有贴抛身份：identityId={}, postId={}", existing.getId(), postId);
            return IdentityView.from(existing);
        }

        // ---- 规则 ②③：为新帖生成昵称（重新随机 + 避重名）----
        return createIdentity(postId, userId, IdentityScope.POST);
    }

    /**
     * 生成一个候选身份（不落库）。
     *
     * <p>用于"发布新帖前预览"与"换一个"两个场景。日抛身份会用当天 23:59:59 作为失效时间。
     */
    private IdentityView newCandidate(IdentityScope scope) {
        String name = NicknameGenerator.randomNickname();
        String seed = NicknameGenerator.randomAvatarSeed(name);
        return IdentityView.candidate(name, seed, scope.getCode());
    }

    /**
     * 在指定帖子下创建并落库一个新身份（规则 ②③ 的实现）。
     *
     * <p><b>为什么只查 {@code (post_id, display_name)} 而不查 {@code user_id}</b>：
     * 按 {@code post_id} 限定就足够了 —— 重名只在同一帖子内才有意义
     * （跨帖重名完全正常，正是规则 ② 期望的结果）。
     */
    private IdentityView createIdentity(Long postId, Long userId, IdentityScope scope) {
        for (int attempt = 1; attempt <= NAME_RETRY; attempt++) {
            String name = NicknameGenerator.randomNickname();
            String seed = NicknameGenerator.randomAvatarSeed(name);

            // 规则 ③：贴内不撞名
            Long nameTaken = identityMapper.selectCount(new LambdaQueryWrapper<AnonymousIdentity>()
                    .eq(AnonymousIdentity::getPostId, postId)
                    .eq(AnonymousIdentity::getDisplayName, name));
            if (nameTaken != null && nameTaken > 0) {
                log.debug("昵称在贴内已被占用（第 {} 次尝试）：postId={}, name={}", attempt, postId, name);
                continue;
            }

            AnonymousIdentity entity = new AnonymousIdentity();
            entity.setUserId(userId);
            entity.setPostId(postId);
            entity.setDisplayName(withSuffixIfRetryExhausted(name, attempt));
            entity.setAvatarSeed(seed);
            entity.setScope(scope.getCode());
            entity.setExpireAt(expireAtFor(scope));

            try {
                identityMapper.insert(entity);
                log.info("新建匿名身份：identityId={}, postId={}, scope={}, name={}（第 {} 次尝试）",
                        entity.getId(), postId, scope.getCode(), entity.getDisplayName(), attempt);
                return IdentityView.from(entity);
            } catch (DuplicateKeyException e) {
                // ⭐ 并发兜底。两种唯一索引都可能命中，处理方式不同：
                //    - uk_post_user：另一请求已为同一用户在同一帖建好身份 → 直接查回来复用（规则 ①）
                //    - uk_post_name：昵称被抢 → 继续循环换一个昵称（规则 ③）
                AnonymousIdentity raced = identityMapper.selectOne(
                        new LambdaQueryWrapper<AnonymousIdentity>()
                                .eq(AnonymousIdentity::getPostId, postId)
                                .eq(AnonymousIdentity::getUserId, userId));
                if (raced != null) {
                    log.debug("并发冲突：另一请求已建好身份，直接复用 identityId={}", raced.getId());
                    return IdentityView.from(raced);
                }
                log.debug("并发冲突：昵称被抢占（第 {} 次尝试），换一个重试", attempt);
            }
        }

        // ---- 重试耗尽：加随机后缀兜底 ----
        // ⭐ 走到这里说明 5 次随机都撞名了（热帖高并发下可能发生）。
        //    必须有确定性兜底，否则用户会"发不出评论"且无法自行解决。
        String name = NicknameGenerator.randomNickname() + NicknameGenerator.randomSuffix();
        AnonymousIdentity entity = new AnonymousIdentity();
        entity.setUserId(userId);
        entity.setPostId(postId);
        entity.setDisplayName(name);
        entity.setAvatarSeed(NicknameGenerator.randomAvatarSeed(name));
        entity.setScope(scope.getCode());
        entity.setExpireAt(expireAtFor(scope));
        identityMapper.insert(entity);

        log.warn("昵称重试 {} 次仍冲突，已使用随机后缀兜底：identityId={}, postId={}, name={}",
                NAME_RETRY, entity.getId(), postId, name);
        return IdentityView.from(entity);
    }

    /**
     * 只在"最后一次尝试"时才加后缀。
     *
     * <p>这样正常路径（绝大多数请求）拿到的是干净的"今晚的橘猫"，
     * 只有真正撞名 5 次才会出现"今晚的橘猫a7k" —— <b>把不美观的兜底限制在极端情况</b>。
     */
    private String withSuffixIfRetryExhausted(String name, int attempt) {
        return attempt < NAME_RETRY ? name : name + NicknameGenerator.randomSuffix();
    }

    /**
     * 日抛身份的失效时间：<b>当天 23:59:59</b>（《数据库设计.md》anonymous_identity 表）。
     *
     * <p>贴抛身份返回 {@code null}（随帖子生命周期，不单独过期）。
     */
    private LocalDateTime expireAtFor(IdentityScope scope) {
        return scope == IdentityScope.DAILY
                ? LocalDate.now().atTime(LocalTime.of(23, 59, 59))
                : null;
    }
}
