package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.dto.request.CommentCreateRequest;
import com.campus.treehole.dto.response.CommentCreateResponse;
import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.enums.UserStatus;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.AuthService;
import com.campus.treehole.service.CommentService;
import com.campus.treehole.service.IdentityView;
import com.campus.treehole.service.WordFilterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 评论服务实现（《接口文档.md》3.5）。
 *
 * <p><b>当前实现范围</b>：发表评论 3.5.1。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    private final CommentMapper commentMapper;
    private final PostMapper postMapper;
    private final UserMapper userMapper;
    private final WordFilterService wordFilterService;
    private final AuthService authService;
    private final CacheUtil cacheUtil;

    /** 评论频率限制（BR-044）：30 条/小时 */
    private static final int COMMENT_LIMIT_PER_HOUR = 30;

    /**
     * 发表评论 / 回复 —— {@code POST /posts/{id}/comments}（3.5.1）。
     *
     * <p><b>⭐ 执行顺序即设计</b>：
     * <ol>
     *   <li>账号状态校验（禁言不能评论）</li>
     *   <li><b>帖子可评论性校验</b>（与详情页 / 点赞的可见性口径一致）</li>
     *   <li>频率限制</li>
     *   <li><b>父评论层级校验</b>（只能指向一级评论）</li>
     *   <li>敏感词检测（同步）</li>
     *   <li>复用 / 创建该帖内的匿名身份</li>
     *   <li>插入评论 + 帖子评论数原子自增</li>
     * </ol>
     *
     * <p><b>⭐⭐ 第 4 步是本接口最关键的一处</b>：
     * 层级约束必须在<b>写库之前</b>校验，且<b>不能只信前端</b> ——
     * 前端不展示"回复二级评论"的按钮，但脚本可以直接构造请求。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CommentCreateResponse createComment(Long postId, Long userId,
                                               CommentCreateRequest request) {
        // ---- 1. 账号状态校验 ----
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已注销");
        }
        if (UserStatus.MUTED.getCode().equals(user.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_MUTED, buildMutedMessage(user));
        }
        if (UserStatus.BANNED.getCode().equals(user.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }

        // ---- 2. 帖子可评论性（口径与详情页 / 点赞一致："能看到的才能评论"）----
        requireCommentable(postId, userId);

        // ---- 3. 频率限制 ----
        checkCommentRateLimit(userId);

        // ---- 4. ⭐⭐ 父评论层级校验（只允许两级）----
        Long parentId = validateParentComment(request.getParentId(), postId);

        // ---- 5. 敏感词检测（同步，与发帖一致）----
        WordCheckResult checkResult = wordFilterService.check(request.getContent());
        String action = checkResult.getAction();

        if ("reject".equals(action)) {
            // reject 档：不落库
            log.warn("评论被拒（命中 reject 级词条）：userId={}, postId={}, 命中={}",
                    userId, postId, checkResult.getMatches().stream()
                            .filter(m -> "reject".equals(m.action()))
                            .map(m -> m.category() + ":" + m.word())
                            .limit(3).toList());
            throw new BizException(ErrorCode.PARAM_ERROR, "评论包含违规信息，请修改后重试");
        }

        // intercept 档：**返回成功码**，状态置为 pending（受理成功、等待审核）。
        // 若返回错误码，用户会以为评论失败而反复重试，产生大量重复待审评论。
        boolean needAudit = "intercept".equals(action);

        // ---- 6. ⭐⭐ 复用 / 创建该帖内的匿名身份（BR-041）----
        //    复用 getOrCreateIdentity：
        //      · 楼主 → 查到发帖时创建的那个身份 → 复用（楼主用自己的身份评论）
        //      · 其他人 → 查不到 → 新建（与楼主身份不同）
        //    因此"评论者身份必须与楼主不同"是**结构上自然满足**的，不需额外判断。
        IdentityView identity = authService.getOrCreateIdentity(postId, userId);

        // ---- 7. 插入评论 ----
        LocalDateTime now = LocalDateTime.now();
        Comment comment = new Comment();
        comment.setPostId(postId);
        comment.setParentId(parentId);
        comment.setAnonymousIdentityId(identity.getId());
        // ⭐ 用检测处置后的文本（replace 档命中处已打码）
        comment.setContent(checkResult.getText());
        comment.setStatus(needAudit ? PostStatus.PENDING.getCode() : PostStatus.PUBLISHED.getCode());
        comment.setCreatedAt(now);
        commentMapper.insert(comment);

        // ---- 8. 帖子评论数原子自增 ----
        //    ⚠️ 待审评论也计入 comment_count：
        //       comment_count 是"评论数"的展示值，而待审评论对作者可见（3.5.2 的可见性规则），
        //       若不计入会出现"我发了 3 条评论但显示只有 2 条"的矛盾。
        //       审核不通过时再减 —— 那是审核处置的职责（阶段五）。
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postId)
                .setSql("comment_count = comment_count + 1"));

        log.info("发表评论成功：commentId={}, postId={}, userId={}, parentId={}, status={}, 检测动作={}",
                comment.getId(), postId, userId, parentId, comment.getStatus(),
                action == null ? "无命中" : action);

        CommentCreateResponse resp = new CommentCreateResponse();
        resp.setCommentId(comment.getId());
        resp.setDisplayName(identity.getDisplayName());
        resp.setStatus(comment.getStatus());
        resp.setCreatedAt(comment.getCreatedAt());
        return resp;
    }

    // ==================================================================================
    //  各步骤实现
    // ==================================================================================

    /**
     * 校验帖子存在且**可以评论**。
     *
     * <p><b>⭐ 口径与详情页（3.4.5）/ 点赞（3.5.4）保持一致</b>：能看到的才能评论。
     * 若三处口径不一致，会出现"看不到但能评论"这种荒谬情况
     * （前端不展示评论框，但脚本可以直接调接口）——
     * <b>而评论是公开可见的内容，比点赞更严重。</b>
     */
    private void requireCommentable(Long postId, Long userId) {
        if (postMapper.existsIgnoringLogicDelete(postId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在");
        }
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已删除");
        }
        if (post.getDestroyedAt() != null
                || PostStatus.DESTROYED.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已销毁，无法评论");
        }

        // 非公开状态只有作者可评论（与详情页可见性一致）
        String status = post.getStatus();
        if (!PostStatus.PUBLISHED.getCode().equals(status)) {
            Long ownerId = authService.ownerIdOfPost(postId);
            boolean isAuthor = userId != null && ownerId != null && ownerId.equals(userId);
            if (!isAuthor) {
                // ⚠️ 同样返回 20002 而不是 10003：不承认"这条内容存在"
                throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容不可见，无法评论");
            }
        }
    }

    /**
     * ⭐⭐ **父评论层级校验：只允许两级**（本接口的核心约束）。
     *
     * <p><b>规则</b>：{@code parentId} 必须指向一条<b>一级评论</b>
     * （即该评论自身的 {@code parent_id} 为 {@code null}）。
     *
     * <p><b>⭐⭐ 为什么必须限制为两级</b>：
     * 若允许指向二级评论，会出现"回复的回复的回复"，后果是连锁的：
     * <ul>
     *   <li><b>前端渲染要递归</b> —— 每一层都要缩进、连线、处理折叠，
     *       而手机屏幕宽度根本放不下第 3 层缩进</li>
     *   <li><b>后端查询要递归</b> —— 3.5.2 的"每个父评论只返回最近 3 条回复"
     *       在多层结构下无法表达</li>
     *   <li><b>"被删了怎么显示"的组合爆炸</b> —— 一层被删、中间层被删、
     *       叶子被删，处理方式各不相同</li>
     * </ul>
     * <b>两个层级足以表达"评论 + 回复"，这是绝大多数社区产品的共同选择。</b>
     *
     * <p><b>⚠️ 为什么不能只信前端</b>：前端不展示"回复二级评论"的按钮，
     * 但脚本可以直接构造请求。<b>层级约束必须由服务端强制。</b>
     *
     * @return 校验通过的父评论 ID；无父评论时返回 {@code null}
     * @throws BizException {@code 10004} 父评论不存在 ·
     *                      {@code 10003} 父评论不属于本帖 ·
     *                      {@code 10001} 父评论本身是二级评论
     */
    private Long validateParentComment(Long parentId, Long postId) {
        if (parentId == null) {
            return null;   // 一级评论
        }

        // ⚠️ selectById 会自动过滤已删除评论（@TableLogic），
        //    因此"回复一条已被删除的评论"会走到"不存在"分支 —— 这是正确的：
        //    用户界面上那条评论已经不在了，回复它没有意义。
        Comment parent = commentMapper.selectById(parentId);
        if (parent == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "要回复的评论不存在或已被删除");
        }

        // ⭐ 父评论必须属于同一个帖子 —— 否则可以把 A 帖的回复挂到 B 帖下，
        //    造成"评论出现在错误的帖子里"（跨帖串评论）
        if (!postId.equals(parent.getPostId())) {
            log.warn("⭐ 父评论不属于当前帖子：postId={}, parentId={}, 父评论所属={}",
                    postId, parentId, parent.getPostId());
            throw new BizException(ErrorCode.FORBIDDEN, "要回复的评论不属于该帖子");
        }

        // ⭐⭐ 核心：父评论本身必须是一级评论
        if (parent.getParentId() != null) {
            log.warn("⭐ 试图回复二级评论（层级限制为两级）：postId={}, parentId={}, 父评论的parentId={}",
                    postId, parentId, parent.getParentId());
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "只支持两级评论，不能回复他人的回复");
        }

        return parentId;
    }

    /**
     * 评论频率限制（30 条/小时，BR-044）。
     *
     * <p><b>⭐ 为什么评论的限流比发帖（10 帖/小时）宽松</b>：
     * 评论是**互动**行为，一次浏览中回复多个人是正常的；
     * 而发帖是**创作**行为，高频发帖基本等同于刷屏。
     *
     * <p><b>⚠️ Redis 不可用时降级放行</b>：与发帖、搜索同理 ——
     * 不能因为限流组件故障而让用户评论不了。
     */
    private void checkCommentRateLimit(Long userId) {
        long used = cacheUtil.increment(CacheKeys.rateComment(userId), Duration.ofHours(1));
        if (used == -1) {
            log.warn("[降级] 评论限流不可用（Redis 异常），本次放行：userId={}", userId);
            return;
        }
        if (used > COMMENT_LIMIT_PER_HOUR) {
            throw new BizException(ErrorCode.RATE_LIMITED, "评论太频繁了，请稍后再试");
        }
    }

    /** 禁言提示带上解禁时间（只给原因不给期限，用户会反复回来试） */
    private String buildMutedMessage(User user) {
        if (user.getBanUntil() == null) {
            return "你的账号已被禁言，暂时无法发表评论";
        }
        return "你的账号已被禁言，将于 " + user.getBanUntil() + " 解除";
    }
}
