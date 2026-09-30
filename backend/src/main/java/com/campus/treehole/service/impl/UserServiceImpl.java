package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.dto.request.ChangePasswordRequest;
import com.campus.treehole.dto.response.UserInfoResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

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
        return likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getUserId, userId)
                .eq(LikeRecord::getType, "favorite"));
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
     *   <li>校验新旧密码不同</li>
     *   <li>BCrypt 哈希后落库</li>
     * </ol>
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

        // ---- 2. 新旧密码不能相同 ----
        // 注意：这里比对的是**明文入参**，不比对哈希。BCrypt 每次加盐，同一密码的哈希也不同，
        // 用哈希比对永远不相等，会漏掉"改成了同一个密码"这种情况。
        if (request.getOldPassword().equals(request.getNewPassword())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "新密码不能与原密码相同");
        }

        // ---- 3. 落库 ----
        User update = new User();
        update.setId(userId);
        update.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userMapper.updateById(update);

        log.info("修改密码成功：userId={}（不强制下线，现有 token 在有效期内继续可用）", userId);
    }
}
