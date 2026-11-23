package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.common.validation.PasswordPolicy;
import com.campus.treehole.dto.request.ChangePasswordRequest;
import com.campus.treehole.dto.request.PrivacySettingRequest;
import com.campus.treehole.dto.response.MyPostItemResponse;
import com.campus.treehole.dto.response.UserInfoResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostImageMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.dto.response.MyCommentItemResponse;
import com.campus.treehole.dto.response.FeedItemResponse;
import java.util.HashMap;
import java.util.ArrayList;
import com.campus.treehole.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 用户个人中心服务实现（《接口文档.md》3.1 的 {@code /user/*} 部分）。
 *
 * <p><b>当前实现范围</b>：当前用户信息 3.1.4。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;
    private final AnonymousIdentityMapper identityMapper;
    private final PostMapper postMapper;
    private final PostImageMapper postImageMapper;
    private final CommentMapper commentMapper;
    private final LikeRecordMapper likeRecordMapper;
    private final PasswordEncoder passwordEncoder;

    /**
     * 当前用户信息 —— 对应 {@code GET /user/me}（3.1.4）。
     *
     * <p><b>⭐ 为什么计数要单独绕一圈（不能直接 `post.user_id`）</b>：
     * {@code post} 表按设计**没有 `user_id`**，只存 {@code anonymous_identity_id}
     * （《数据库设计.md》第五章第 1 条，本项目最重要的设计决策）。
     * 所以"我的帖子数"必须经身份表中转，和 3.1.6「我的树洞」是同一套两步思路。
     */
    @Override
    public UserInfoResponse getCurrentUser() {
        // 未登录会抛 10002；这里从上下文取而非由 Controller 传参，
        // 使"只能查自己"成为实现的固有性质
        Long userId = UserContext.requireUserId();

        User user = userMapper.selectById(userId);
        if (user == null) {
            // 边界情形：token 有效但账号已被删除（将来的注销功能）。
            // 返回 10004 而非 10002 —— token 本身是合法的，是目标资源不存在了。
            log.warn("token 有效但用户不存在（可能已注销）：userId={}", userId);
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已注销");
        }

        UserInfoResponse response = new UserInfoResponse();
        response.setUserId(user.getId());
        // ⭐ 脱敏：即使是本人信息也脱敏，口径统一在 MaskUtil，前端不做二次处理
        response.setPhone(MaskUtil.maskPhone(user.getPhone()));
        response.setSchool(user.getSchool());
        response.setRole(user.getRole());
        response.setStatus(user.getStatus());
        response.setBanUntil(user.getBanUntil());
        response.setBanReason(user.getBanReason());

        response.setPostCount(countMyPosts(userId));
        response.setCommentCount(countMyComments(userId));
        response.setFavoriteCount(countMyFavorites(userId));

        // ⭐ 个人主页的三个统计（3.1.4 补充）
        //   likeReceived：我收到的赞（自己帖子 like_count 之和）——"获赞"
        //   likedCount：我点出的赞（like_record 条数）——"点赞"Tab 的角标
        //   joinedAt：加入时间 —— 主页显示"加入 X 天"
        response.setLikeReceived(postMapper.sumLikeCountByOwner(userId));
        response.setLikedCount(likeRecordMapper.countVisibleByType(userId, "like"));
        response.setJoinedAt(user.getCreatedAt());

        // ⭐ 通知偏好回显（3.1.4 补充）：设置页用它做初值，前端不再维护本地镜像。
        //    审核类通知不在这里 —— 它恒开，且 user 表根本没有该列（FR-NOTI-005）。
        response.setLikeNotify(isOn(user.getLikeNotify()));
        response.setFavoriteNotify(isOn(user.getFavoriteNotify()));
        response.setCommentNotify(isOn(user.getCommentNotify()));

        log.debug("查询当前用户信息：userId={}, postCount={}, commentCount={}, favoriteCount={}",
                userId, response.getPostCount(), response.getCommentCount(), response.getFavoriteCount());
        return response;
    }

    /**
     * 统计"我的树洞"数量。
     *
     * <p><b>⭐ {@code post_id IS NOT NULL} 这个条件不能漏</b>：
     * 日抛身份（{@code scope = 'daily'}）在绑定到具体帖子之前 {@code post_id} 为 NULL。
     * 若不过滤，用户只要在别处预览过一次日抛身份，"我的树洞"计数就会凭空 +1，
     * 点进去却发现是空的 —— <b>计数与列表条目数不一致是最容易被用户发现的 bug</b>。
     *
     * <p>实现上先查身份 ID 列表再 `count`，与 3.1.6 列表接口的口径完全一致
     * （同样刻意不写 JOIN，保持"身份表被访问"这件事在代码里可见）。
     */
    private Long countMyPosts(Long userId) {
        List<Long> identityIds = identityMapper.selectList(
                        new LambdaQueryWrapper<AnonymousIdentity>()
                                .select(AnonymousIdentity::getId)
                                .eq(AnonymousIdentity::getUserId, userId)
                                .isNotNull(AnonymousIdentity::getPostId))
                .stream()
                .map(AnonymousIdentity::getId)
                .toList();

        if (identityIds.isEmpty()) {
            return 0L;
        }
        return postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .in(Post::getAnonymousIdentityId, identityIds));
    }

    /**
     * 统计"我的评论"数量。
     *
     * <p>与帖子不同，评论必然绑定在某个帖子下，因此 {@code comment} 表里
     * 不存在"未绑帖"的身份 —— <b>不需要 {@code post_id IS NOT NULL} 那层过滤</b>。
     * 但仍然要经身份表中转（评论表同样只存 {@code anonymous_identity_id}）。
     *
     * <p><b>注意：这里统计的是"我发的评论总条数"，包含二级回复</b>。
     * 与 3.1.7 列表口径一致。
     */
    private Long countMyComments(Long userId) {
        List<Long> identityIds = identityMapper.selectList(
                        new LambdaQueryWrapper<AnonymousIdentity>()
                                .select(AnonymousIdentity::getId)
                                .eq(AnonymousIdentity::getUserId, userId))
                .stream()
                .map(AnonymousIdentity::getId)
                .toList();

        if (identityIds.isEmpty()) {
            return 0L;
        }
        return commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .in(Comment::getAnonymousIdentityId, identityIds));
    }

    /**
     * 统计"我的收藏"数量。
     *
     * <p><b>⭐ 这里用的是 {@code user_id} 而不是匿名身份</b> ——
     * 与点赞/收藏的去重键保持一致（BR-024：{@code like_record} 按真实用户去重，
     * 否则换个帖子拿到新身份就能重复收藏）。
     */
    private Long countMyFavorites(Long userId) {
        // ⭐ 与列表用同一套可见性条件：否则会出现"收藏 3 条、列表是空的"
        return likeRecordMapper.countVisibleByType(userId, "favorite");
    }

    // ==================================================================================
    //  修改密码（3.1.5）
    // ==================================================================================

    /**
     * 修改密码 —— 对应 {@code PUT /user/password}（3.1.5）。
     *
     * <p><b>⭐ 执行顺序即安全设计</b>：
     * <ol>
     *   <li>取当前用户（未登录抛 {@code 10002}）</li>
     *   <li><b>先验原密码</b> —— 失败立刻返回 {@code 10005}，<b>不泄露新密码是否合法</b>。
     *       若把新密码校验放前面，攻击者就能在不通过原密码验证的情况下，
     *       用错误码差异探测"这个账号的新密码规则是否被改动过"（信息量虽小，但没有理由给）</li>
     *   <li><b>再校新密码强度</b> —— 见下方"为什么强度校验必须在业务层"</li>
     *   <li>校验新旧密码不同</li>
     *   <li>BCrypt 哈希后落库</li>
     * </ol>
     *
     * <p><b>⭐⭐ 为什么强度校验必须在业务层、不能只靠 {@code @Valid}</b>：
     * 注解校验在进入 Controller 方法体<b>之前</b>执行，
     * 因此 {@code ChangePasswordRequest} 上的强度约束会抢在原密码比对之前生效 ——
     * "原密码错 + 新密码纯字母"会返回 {@code 10001} 而不是 {@code 10005}，
     * 攻击者无需知道原密码就能探测密码规则（错误码差异就是信噪比很高的信号）。
     * 因此强度校验下移到本方法第 2 步，规则实现在
     * {@link PasswordPolicy#validateNewPassword(String)}（与注册同一份，不会漂移）。
     *
     * <p><b>⚠️ 不更新 token，也不拉黑现有 token</b>：见接口注释的取舍说明。
     * 前端在改密成功后应引导用户沿用当前会话或重新登录，两种都可用。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changePassword(ChangePasswordRequest request) {
        Long userId = UserContext.requireUserId();

        User user = userMapper.selectById(userId);
        if (user == null) {
            log.warn("改密时用户不存在（可能已注销）：userId={}", userId);
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已注销");
        }

        // ---- 1. 先验原密码（顺序不能提前，见方法注释）----
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            log.warn("修改密码失败（原密码错误）：userId={}", userId);
            // 用 10005（账号或密码错误），与登录失败同码 —— 语义一致：都是"密码不对"
            throw new BizException(ErrorCode.LOGIN_FAILED, "原密码错误");
        }

        // ---- 2. 再校新密码强度（⭐ 位置即安全：必须在原密码通过之后）----
        //    规则与注册同一份实现，见 PasswordPolicy（文档 3.1.5 的口径：8-20、含字母与数字）
        PasswordPolicy.validateNewPassword(request.getNewPassword());

        // ---- 3. 新旧密码不能相同 ----
        // 注意：这里比对的是**明文入参**，不比对哈希。BCrypt 每次加盐，同一密码的哈希也不同，
        // 用哈希比对永远不相等，会漏掉"改成了同一个密码"这种情况。
        if (request.getOldPassword().equals(request.getNewPassword())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "新密码不能与原密码相同");
        }

        // ---- 4. 落库 ----
        User update = new User();
        update.setId(userId);
        update.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userMapper.updateById(update);

        log.info("修改密码成功：userId={}（不强制下线，现有 token 在有效期内继续可用）", userId);
    }

    // ==================================================================================
    //  我的树洞（3.1.6）
    // ==================================================================================

    /** 每页条数上限（与《接口文档.md》1.1 节"默认 10，最大 20"一致） */
    private static final int MAX_PAGE_SIZE = 20;
    private static final int DEFAULT_PAGE_SIZE = 10;

    /**
     * 我的树洞 —— 对应 {@code GET /user/posts}（3.1.6）。
     *
     * <p><b>执行步骤</b>：
     * <ol>
     *   <li>查我的全部贴抛身份（{@code post_id IS NOT NULL}）——
     *       <b>与 3.1.4 的 postCount 用完全相同的条件</b>，保证计数与列表一致</li>
     *   <li>按身份 ID 查帖子（可选状态筛选 + 游标分页）</li>
     *   <li>批量取匿名昵称（一次查完，避免 N+1）</li>
     * </ol>
     *
     * <p><b>⭐ 为什么第 3 步要"批量"而不是在循环里查</b>：
     * 一页 10 条帖子若逐个查昵称，就是 10 次数据库往返。
     * 批量查一次（{@code IN (...)}）—— <b>N+1 查询是最常见的性能问题</b>，
     * 在列表接口里尤其要避免。
     */
    @Override
    public CursorResult<MyPostItemResponse> getMyPosts(String status, Long cursor, Integer size) {
        Long userId = UserContext.requireUserId();

        int pageSize = normalizeSize(size);

        // ---- 1. 第一步查询：我的贴抛身份 ----
        List<Long> identityIds = identityMapper.selectList(
                        new LambdaQueryWrapper<AnonymousIdentity>()
                                .select(AnonymousIdentity::getId)
                                .eq(AnonymousIdentity::getUserId, userId)
                                .isNotNull(AnonymousIdentity::getPostId))
                .stream()
                .map(AnonymousIdentity::getId)
                .toList();

        if (identityIds.isEmpty()) {
            // 没有任何帖子时直接返回空，不再查库（新用户常见路径）
            return CursorResult.empty();
        }

        // ---- 2. 第二步查询：按身份查帖子（分页下推到数据库）----
        //
        // ⭐ 只取 size+1 条：这就是 CursorResult.of() 约定的"多取一条判断 hasMore"。
        //    早期版本在这里**不写 LIMIT**，有两个问题：
        //      ① 发帖多的用户每次翻页都会把全部帖子读进内存（"分页"只发生在 Java 侧）；
        //      ② 注释写着"多取一条"而代码是全量取，注释与实现不一致。
        //    另一种错法（上一版踩过）是"加了 LIMIT size+1 又在 Java 侧手工 subList 截断"，
        //    与 CursorResult.of() 内部的截断重复 → hasMore 永远为 false，只能翻一页。
        //    ✅ 正确分工：**SQL 只负责"多取一条"**（LIMIT size+1），
        //       **截断 / hasMore / nextCursor 全部交给 CursorResult.of()**（传未截断列表）。
        //
        // ⚠️ 这里的 last() 拼接是安全可控的：pageSize 已被 normalizeSize() 收敛到
        //    1..MAX_PAGE_SIZE，不是用户原样传入的字符串，不存在注入面。
        //    其余条件仍全部参数化（LambdaQueryWrapper 生成的都是 #{} 占位符）。
        LambdaQueryWrapper<Post> wrapper = new LambdaQueryWrapper<Post>()
                .in(Post::getAnonymousIdentityId, identityIds)
                .orderByDesc(Post::getId);

        if (status != null && !status.isBlank()) {
            wrapper.eq(Post::getStatus, status.trim());
        }
        if (cursor != null) {
            // 游标分页：取比游标更早的（ID 更小的）记录
            wrapper.lt(Post::getId, cursor);
        }

        int limit = pageSize + 1;   // 多取一条用于判断 hasMore（CursorResult.of 会把它截掉）
        wrapper.last("LIMIT " + limit);

        List<Post> posts = postMapper.selectList(wrapper);
        if (posts.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 3. 批量取匿名昵称与图片数（避免 N+1）----
        //
        // 查询已在 SQL 侧限制为 size+1 条，这里的 subList 只是把"多取的那条"排除在
        // 批量查询的 IN 条件之外（少传一个 id），**不是**分页截断 ——
        // 分页截断仍然只由 CursorResult.of() 负责（见下方 return）。
        List<Post> fetchScope = posts.subList(0, Math.min(posts.size(), pageSize));
        Map<Long, String> nameByIdentity = loadDisplayNames(fetchScope);
        Map<Long, Integer> imageCountByPost = loadImageCounts(fetchScope);

        List<MyPostItemResponse> all = posts.stream()
                .map(p -> toItem(p, nameByIdentity, imageCountByPost))
                .toList();

        // ⭐ 契约要求：传"未截断的完整列表"（含多取的那一条）给 of()，
        //    由它负责截断、算 hasMore、生成 nextCursor。
        //    不要传已截断的列表 —— 那样 hasMore 永远为 false，只能翻一页。
        return CursorResult.of(all, pageSize, MyPostItemResponse::getPostId);
    }

    /** 归一化每页条数：防止前端传 0 / 负数 / 超大值把库拖垮 */
    private int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    /**
     * 批量取匿名昵称。
     *
     * <p><b>只查 id 与 displayName 两列</b>（{@code select} 限定列）——
     * {@code anonymous_identity} 表里有 {@code user_id}，是全项目最敏感的字段。
     * 即使这个 Map 只在方法内部流转，也<b>不把它查进内存</b>，
     * 从源头上消除"不小心把它传递出去"的可能。
     */
    private Map<Long, String> loadDisplayNames(List<Post> posts) {
        List<Long> ids = posts.stream().map(Post::getAnonymousIdentityId).distinct().toList();
        return identityMapper.selectList(new LambdaQueryWrapper<AnonymousIdentity>()
                        .select(AnonymousIdentity::getId, AnonymousIdentity::getDisplayName)
                        .in(AnonymousIdentity::getId, ids))
                .stream()
                .collect(Collectors.toMap(AnonymousIdentity::getId, AnonymousIdentity::getDisplayName,
                        (a, b) -> a));
    }

    /**
     * 批量取每个帖子的图片数量。
     *
     * <p>列表页只需知道"有几张图"来决定是否渲染九宫格，不需要每张图的 URL ——
     * 因此这里只取 {@code post_id} 一列做分组计数，而不是查出全部图片记录。
     */
    private Map<Long, Integer> loadImageCounts(List<Post> posts) {
        List<Long> postIds = posts.stream().map(Post::getId).toList();
        return postImageMapper.selectList(new LambdaQueryWrapper<PostImage>()
                        .select(PostImage::getPostId)
                        .in(PostImage::getPostId, postIds))
                .stream()
                .collect(Collectors.groupingBy(PostImage::getPostId,
                        Collectors.summingInt(x -> 1)));
    }

    /** 组装列表项 */
    private MyPostItemResponse toItem(Post p, Map<Long, String> nameByIdentity,
                                      Map<Long, Integer> imageCountByPost) {
        MyPostItemResponse item = new MyPostItemResponse();
        item.setTitle(p.getTitle());
        item.setPostId(p.getId());
        item.setDisplayName(nameByIdentity.getOrDefault(p.getAnonymousIdentityId(), "匿名用户"));
        item.setContent(p.getContent());
        item.setEmotionTag(p.getEmotionTag());
        item.setStatus(p.getStatus());
        item.setImageCount(imageCountByPost.getOrDefault(p.getId(), 0));
        item.setLikeCount(p.getLikeCount());
        item.setCommentCount(p.getCommentCount());
        item.setFavoriteCount(p.getFavoriteCount());
        item.setDestroyAt(p.getDestroyAt());
        item.setCreatedAt(p.getCreatedAt());
        return item;
    }

    // ==================================================================================
    //  隐私与通知偏好设置（3.1.9）
    // ==================================================================================

    /**
     * 隐私与通知偏好设置 —— 对应 {@code PUT /user/privacy}（3.1.9）。
     *
     * <p><b>⭐ 两条关键语义，都容易写错</b>：
     *
     * <p><b>① 审核类通知不可关闭（{@code FR-NOTI-005}）</b>：
     * {@code auditNotify} <b>根本不参与落库</b> —— 它恒为 {@code true}。
     * 因此不需要"传 false 就改回 true"这类补救逻辑，而是<b>从数据模型上就不给它存在的可能</b>
     * （{@code user} 表刻意没有 {@code audit_notify} 列）。
     * <b>这比"存了再强制改回"更可靠</b>：后者一旦有别的代码路径直接写库就会破防。
     *
     * <p><b>② 部分更新语义（{@code null} = 不改）</b>：
     * 请求里没出现的字段保持原值，<b>不重置为默认值</b>。
     * 若按"未传即 false"处理，前端只想关掉点赞通知时会连带把收藏、评论通知一起关掉 ——
     * 用户没做过的操作却产生了效果，这是最让人困惑的一类 bug。
     * （接口文档 3.1.9 的示例 {@code { "likeNotify": false, "favoriteNotify": true }}
     * 也只传了两个字段，与此语义一致。）
     *
     * <p><b>③ 只更新传了值的列</b>：MyBatis-Plus 的 {@code updateById} 默认忽略 null 字段，
     * 正好与部分更新语义吻合，因此只需把"要改的字段"塞进实体即可。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePrivacy(PrivacySettingRequest request) {
        Long userId = UserContext.requireUserId();

        // 确认用户存在（token 有效但账号已注销的边界情形）
        User exist = userMapper.selectById(userId);
        if (exist == null) {
            log.warn("更新通知偏好时用户不存在（可能已注销）：userId={}", userId);
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已注销");
        }

        User update = new User();
        update.setId(userId);

        int changed = 0;
        if (request.getLikeNotify() != null) {
            update.setLikeNotify(toFlag(request.getLikeNotify()));
            changed++;
        }
        if (request.getFavoriteNotify() != null) {
            update.setFavoriteNotify(toFlag(request.getFavoriteNotify()));
            changed++;
        }
        if (request.getCommentNotify() != null) {
            update.setCommentNotify(toFlag(request.getCommentNotify()));
            changed++;
        }

        // ⚠️ 刻意不处理 request.getAuditNotify()：
        //    审核类通知恒为开启（FR-NOTI-005），无论传什么都不改变任何状态。
        //    这里不写"if (auditNotify == false) 就怎样"的分支 —— 没有分支才是最强的保证。

        if (changed == 0) {
            // 一个可改字段都没传（例如只传了 auditNotify，或传了空对象）。
            // 不视为错误：调用方可能只是想"确保审计通知是开的"，此时无需任何写入。
            log.info("通知偏好未发生变化（请求中无可改字段）：userId={}", userId);
            return;
        }

        userMapper.updateById(update);
        log.info("更新通知偏好：userId={}, 变更字段数={}（审核通知恒定开启，不参与更新）", userId, changed);
    }
    /**
     * {@code Boolean} → 数据库 {@code TINYINT(1)}（{@code 1}/{@code 0}）。
     *
     * <p>显式转换而不是直接塞 {@code Boolean}：实体字段是 {@code Integer}，
     * 让"存进库的到底是什么"在代码里可见，避免依赖框架的隐式类型转换。
     */
    private Integer toFlag(Boolean value) {
        return Boolean.TRUE.equals(value) ? 1 : 0;
    }

    /** {@code TINYINT(1)} → {@code Boolean}：读侧与写侧的 {@link #toFlag} 对称 */
    private Boolean isOn(Integer flag) {
        return flag != null && flag == 1;
    }
    // ==================================================================================
    //  3.1.7 我的评论
    // ==================================================================================

    @Override
    public CursorResult<MyCommentItemResponse> getMyComments(Long cursor, Integer size) {
        Long userId = UserContext.requireUserId();
        int pageSize = normalizeSize(size);

        // ---- 1. 我的全部身份（评论用的身份没有 post_id，所以这里**不能**加 post_id 条件）----
        // ⚠️ 这是与 3.1.6 的唯一区别：我的树洞查的是"帖子身份"（post_id IS NOT NULL），
        //    而评论身份在 `anonymous_identity` 里同样有行，但 post_id 为 NULL。
        //    若照抄 3.1.6 的条件，**结果是永远空列表**，而且不会报错。
        List<Long> identityIds = identityMapper.selectList(
                        new LambdaQueryWrapper<AnonymousIdentity>()
                                .select(AnonymousIdentity::getId)
                                .eq(AnonymousIdentity::getUserId, userId))
                .stream()
                .map(AnonymousIdentity::getId)
                .toList();
        if (identityIds.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 2. 按身份查评论（游标 = comment.id，倒序）----
        LambdaQueryWrapper<Comment> wrapper = new LambdaQueryWrapper<Comment>()
                .in(Comment::getAnonymousIdentityId, identityIds)
                .orderByDesc(Comment::getId);
        if (cursor != null) {
            wrapper.lt(Comment::getId, cursor);
        }
        wrapper.last("LIMIT " + (pageSize + 1));

        List<Comment> comments = commentMapper.selectList(wrapper);
        if (comments.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 3. 批量取昵称 + 所属帖子摘要（避免 N+1）----
        List<Comment> scope = comments.subList(0, Math.min(comments.size(), pageSize));
        Map<Long, String> nameByIdentity = loadIdentityNames(scope);
        Map<Long, Post> postById = loadPostsForComments(scope);

        List<MyCommentItemResponse> items = new ArrayList<>(comments.size());
        for (Comment c : comments) {
            MyCommentItemResponse item = new MyCommentItemResponse();
            item.setCommentId(c.getId());
            item.setContent(c.getContent());
            item.setDisplayName(nameByIdentity.get(c.getAnonymousIdentityId()));
            item.setParentId(c.getParentId());
            item.setStatus(c.getStatus());
            item.setCreatedAt(c.getCreatedAt());
            Post post = postById.get(c.getPostId());
            if (post == null) {
                // ⭐⭐ 帖子已被删除（@TableLogic 过滤掉）→ post 为 null，
                //    **不伪造空对象**：前端要能区分「帖子还在但内容为空」与「帖子没了」
                item.setPost(null);
            } else {
                MyCommentItemResponse.PostBrief brief = new MyCommentItemResponse.PostBrief();
                brief.setPostId(post.getId());
                // ⭐⭐ 只有 published 才下发摘要：**摘要就是正文**（截断 30 字）。
                //    帖子被"屏蔽 / 待审"后若还能从「我的评论」读到正文，
                //    等于给可见性控制开了个侧门 —— 审核员刚屏蔽的内容，
                //    所有评论过它的人仍能在自己的评论列表里看到开头 30 字。
                //    非公开状态只给 status，前端据此置灰并提示"原帖已不可见"。
                brief.setTitle(post.getTitle());
        brief.setContentSnippet(PostStatus.PUBLISHED.getCode().equals(post.getStatus())
                        ? snippet(post.getContent(), 30)
                        : null);
                // ⭐ 状态一定要给：published 以外（destroyed / blocked / pending）前端都要置灰且不可跳转
                brief.setStatus(post.getStatus());
                item.setPost(brief);
            }
            items.add(item);
        }
        return CursorResult.of(items, pageSize, MyCommentItemResponse::getCommentId);
    }

    // ==================================================================================
    //  3.1.8 我的收藏 / 3.1.11 我点赞的帖子
    // ==================================================================================

    @Override
    public CursorResult<FeedItemResponse> getMyFavorites(Long cursor, Integer size) {
        return listByLikeType("favorite", cursor, size);
    }

    @Override
    public CursorResult<FeedItemResponse> getMyLikedPosts(Long cursor, Integer size) {
        return listByLikeType("like", cursor, size);
    }

    /**
     * 按 {@code like_record.type} 列出"我收藏 / 我点赞"的帖子。
     *
     * <p><b>⭐⭐ 两个列表共用一份实现</b>：收藏与点赞的数据形状完全一样（同表、同游标语义、
     * 同一套可见性过滤）。复制一份只会让"屏蔽内容过滤"这类规则在两边慢慢分叉 ——
     * 而那正是最容易漏的地方。
     *
     * <p><b>⚠️ 游标用 {@code like_record.id} 而不是 {@code post.id}</b>：
     * 列表按"收藏/点赞时间倒序"，若用帖子 ID 当游标，翻页会出现重复或漏项
     * （这种 bug 只在翻页时暴露，最难发现）。
     */
    private CursorResult<FeedItemResponse> listByLikeType(String type, Long cursor, Integer size) {
        Long userId = UserContext.requireUserId();
        int pageSize = normalizeSize(size);

        // ---- 1. 先查收藏记录（⭐⭐ 游标是 like_record.id，按收藏时间倒序）----
        LambdaQueryWrapper<LikeRecord> favWrapper = new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getUserId, userId)
                .eq(LikeRecord::getTargetType, "post")
                .eq(LikeRecord::getType, type)
                .orderByDesc(LikeRecord::getId);
        if (cursor != null) {
            // ⚠️ 用收藏记录的 id 作游标：若用 post.id，"收藏时间顺序"与"游标顺序"不一致，
            //    翻页会**重复或漏项** —— 而这种 bug 只在翻页时出现，极难发现
            favWrapper.lt(LikeRecord::getId, cursor);
        }
        // ⭐ 多取一些：因为后面要过滤掉不可见的帖子，一次只取 size+1 条，
        //    可能过滤完不够一页 → 会出现"明明有更多却返回空页"。
        //    这里取 4 倍冗余（上限 200），足够覆盖常见的"删了但没清收藏"的情况。
        int rawLimit = Math.min((pageSize + 1) * 4, 200);
        favWrapper.last("LIMIT " + rawLimit);

        List<LikeRecord> favs = likeRecordMapper.selectList(favWrapper);
        if (favs.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 2. 批量取帖子（MP 会自动过滤 deleted_at）----
        List<Long> postIds = favs.stream().map(LikeRecord::getTargetId).distinct().toList();
        Map<Long, Post> postById = postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, p -> p));

        // ---- 3. ⭐⭐ 过滤掉不可见的帖子（销毁 / 屏蔽）----
        //    直接返回会让用户点进去看到空白页
        List<LikeRecord> visible = favs.stream()
                .filter(f -> {
                    Post p = postById.get(f.getTargetId());
                    return p != null && isVisibleInFavorites(p);
                })
                .toList();
        if (visible.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 4. 批量取昵称 + 图片（与首页卡片结构一致）----
        List<Post> posts = visible.stream().map(f -> postById.get(f.getTargetId())).toList();
        List<Post> scope = posts.subList(0, Math.min(posts.size(), pageSize));
        Map<Long, String> nameByIdentity = loadDisplayNames(scope);
        Map<Long, Integer> imageCountByPost = loadImageCounts(scope);
        Map<Long, List<String>> imagesByPost = loadImages(scope);

        List<FeedItemResponse> items = new ArrayList<>(visible.size());
        for (LikeRecord f : visible) {
            Post p = postById.get(f.getTargetId());
            FeedItemResponse item = new FeedItemResponse();
            item.setPostId(p.getId());
            item.setDisplayName(nameByIdentity.get(p.getAnonymousIdentityId()));
            item.setTitle(p.getTitle());
            item.setContent(p.getContent());
            item.setImages(imagesByPost.getOrDefault(p.getId(), List.of()));
            item.setEmotionTag(p.getEmotionTag());
            item.setLikeCount(p.getLikeCount());
            item.setCommentCount(p.getCommentCount());
            item.setFavoriteCount(p.getFavoriteCount());
            // ⭐ 能出现在这个列表里就说明已收藏；liked 是否也为 true 取决于是否点过赞
            item.setFavorited(true);
            item.setLiked(hasLiked(p.getId(), userId));
            item.setDestroyAt(p.getDestroyAt());
            item.setCreatedAt(p.getCreatedAt());
            items.add(item);
        }
        // ⭐ 游标取**收藏记录**的 id（不是帖子 id）
        Map<Long, Long> favRecordIdByPost = visible.stream()
                .collect(Collectors.toMap(LikeRecord::getTargetId, LikeRecord::getId, (a, b) -> a));
        return CursorResult.of(items, pageSize,
                item -> favRecordIdByPost.get(item.getPostId()));
    }

    // ==================================================================================
    //  新增的批量辅助
    // ==================================================================================

    /** 批量取评论所属身份昵称（只查 id + displayName，**不查 user_id**） */
    private Map<Long, String> loadIdentityNames(List<Comment> comments) {
        List<Long> ids = comments.stream().map(Comment::getAnonymousIdentityId).distinct().toList();
        Map<Long, String> map = new HashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        identityMapper.selectList(new LambdaQueryWrapper<AnonymousIdentity>()
                        .select(AnonymousIdentity::getId, AnonymousIdentity::getDisplayName)
                        .in(AnonymousIdentity::getId, ids))
                .forEach(i -> map.put(i.getId(), i.getDisplayName()));
        return map;
    }

    /** 批量取评论所属帖子 */
    private Map<Long, Post> loadPostsForComments(List<Comment> comments) {
        List<Long> postIds = comments.stream().map(Comment::getPostId).distinct().toList();
        if (postIds.isEmpty()) {
            return new HashMap<>();
        }
        return postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, p -> p));
    }

    /** 批量取帖子图片（收藏列表要复用首页卡片，含图） */
    private Map<Long, List<String>> loadImages(List<Post> posts) {
        List<Long> postIds = posts.stream().map(Post::getId).toList();
        Map<Long, List<String>> map = new HashMap<>();
        if (postIds.isEmpty()) {
            return map;
        }
        postImageMapper.selectList(new LambdaQueryWrapper<PostImage>()
                        .in(PostImage::getPostId, postIds)
                        .orderByAsc(PostImage::getSortOrder))
                .forEach(img -> map.computeIfAbsent(img.getPostId(), k -> new ArrayList<>())
                        .add(img.getUrl()));
        return map;
    }

    /** 我是否赞过这条帖子（收藏列表里有可能是"收藏了但没点赞"） */
    private boolean hasLiked(Long postId, Long userId) {
        Long c = likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getUserId, userId)
                .eq(LikeRecord::getTargetType, "post")
                .eq(LikeRecord::getTargetId, postId)
                .eq(LikeRecord::getType, "like"));
        return c != null && c > 0;
    }

    /**
     * 收藏列表里这条帖子是否应显示。
     *
     * <p><b>⭐⭐ 只显示 {@code published}</b>：
     * <ul>
     *   <li>{@code destroyed}（TTL 到期）—— 内容已不可访问</li>
     *   <li>{@code blocked}（审核屏蔽）—— 不该再传播</li>
     *   <li>{@code pending}（待审）—— 别人的帖子，还没通过审核</li>
     * </ul>
     * 文档建议"实现为过滤掉，前端无需特殊处理"。
     */
    private boolean isVisibleInFavorites(Post post) {
        if (!"published".equals(post.getStatus())) {
            return false;
        }
        // ⭐ 到期即不可见（与首页同一口径；不依赖销毁任务是否跑过）
        if (post.getDestroyAt() != null
                && post.getDestroyAt().isBefore(java.time.LocalDateTime.now())) {
            return false;
        }
        return post.getDestroyedAt() == null;
    }

    /** 截断正文为摘要（避免把整篇内容塞进列表） */
    private String snippet(String content, int max) {
        if (content == null) {
            return "";
        }
        String s = content.replaceAll("\\s+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}