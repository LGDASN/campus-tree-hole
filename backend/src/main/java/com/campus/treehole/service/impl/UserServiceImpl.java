package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.util.MaskUtil;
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
import org.springframework.stereotype.Service;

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
}
