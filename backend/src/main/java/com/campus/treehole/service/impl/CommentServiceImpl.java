package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.CommentDeleteResponse;
import com.campus.treehole.dto.response.CommentItemResponse;
import com.campus.treehole.dto.response.CommentReplyResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.LikeRecordMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import com.campus.treehole.service.NotificationService;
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
    private final AnonymousIdentityMapper identityMapper;
    private final LikeRecordMapper likeRecordMapper;
    private final PostMapper postMapper;
    private final NotificationService notificationService;
    private final com.campus.treehole.config.SystemParams systemParams;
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

        // ---- 7.1 ⭐ 通知：评论帖子 → 通知帖子作者；回复评论 → 通知该评论作者 ----
        //    ⚠️ 通知文案**不含任何身份**（写「有人回复了你的树洞」，不给昵称）——
        //       通知是最容易被忽略的泄露通道：昵称 + 时间序列能推断出活跃规律。
        //    ⚠️ 也不通知自己（自己回复自己的帖子不该收到通知）。
        //    ⚠️ 通知失败绝不影响评论：失败在 NotificationService 内部被吞掉并记 warn。
        notificationService.notifyComment(postId, comment.getId(), parentId, userId);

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
    //  评论列表 3.5.2
    // ==================================================================================

    /** 每个一级评论内嵌的回复数上限（文档规定：最近 3 条） */
    private static final int MAX_REPLIES_PER_COMMENT = 3;

    /** 每页默认 / 最大条数（文档规定 size 默认 10） */
    private static final int COMMENT_PAGE_DEFAULT_SIZE = 10;
    private static final int COMMENT_PAGE_MAX_SIZE = 20;

    /** {@code like_record} 的取值（评论点赞） */
    private static final String TARGET_COMMENT = "comment";
    private static final String TYPE_LIKE = "like";

    /**
     * 评论列表 —— {@code GET /posts/{id}/comments}（3.5.2）。
     *
     * <p><b>⭐⭐ 查询次数与页大小无关（本实现的核心目标）</b>：
     * 一次请求只做 <b>4 次查询</b>：
     * <ol>
     *   <li>一级评论（游标分页，多取 1 条判 hasMore）</li>
     *   <li>这些一级评论的全部回复（一次 {@code IN}，不是每条评论查一次）</li>
     *   <li>评论点赞数（一次 {@code IN} 聚合，**只查评论类点赞**）</li>
     *   <li>匿名身份（一次 {@code IN}）</li>
     * </ol>
     * <b>逐条查回复的话，10 条一级评论就是 10 次额外查询</b> —— 评论区是热路径，
     * 这个放大倍数在并发下会直接打垮数据库。
     *
     * <p><b>⭐ 回复为什么"全查后在内存里截取前 3 条"，而不是 SQL 里 LIMIT</b>：
     * MySQL <b>没有</b> "分组后每组取 N 条"的直接写法（需要窗口函数或复杂自连接）。
     * 用窗口函数能一次搞定，但它绕不开"每个父评论取 N 条"的语义复杂度，
     * 且手写 SQL 会失去 {@code @TableLogic} 的自动过滤（要自己写 {@code deleted_at IS NULL}）。
     * <b>用可接受的传输量换取实现的可读与正确性，是划算的</b> ——
     * 评论数在校园场景下是可控量级。
     */
    @Override
    public CursorResult<CommentItemResponse> listComments(Long postId, Long viewerUserId,
                                                          Long cursor, Integer size) {
        // ---- 0. 参数校验 ----
        int pageSize = validatePageSize(size);
        Long cursorId = validateCursor(cursor);

        // ---- 1. 帖子存在性与可见性（与 3.4.5 详情页同一套口径）----
        Post post = requireViewablePost(postId, viewerUserId);

        // ---- 2. 查一级评论（游标分页，按时间正序）----
        //    ⭐ 正序：评论区是对话，正序才读得通（与首页信息流的倒序相反）
        LambdaQueryWrapper<Comment> wrapper = new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postId)
                .isNull(Comment::getParentId)          // 只要一级评论
                .in(Comment::getStatus, visibleCommentStatuses());
        applyCommentOwnerVisibility(wrapper, viewerUserId);
        if (cursorId != null) {
            // ⭐ 游标语义是"从这条之后"，因此用 gt（正序）
            wrapper.gt(Comment::getId, cursorId);
        }
        wrapper.orderByAsc(Comment::getId);
        // ⭐ 多取一条用于判断 hasMore（CursorResult.of 要求传入**未截断**的列表）
        wrapper.last("LIMIT " + (pageSize + 1));

        List<Comment> topComments = commentMapper.selectList(wrapper);
        if (topComments.isEmpty()) {
            return CursorResult.empty();
        }

        // 先按页大小截断（后面组装只针对这一页的评论）
        List<Comment> pageComments = topComments.size() > pageSize
                ? new ArrayList<>(topComments.subList(0, pageSize))
                : topComments;

        // ---- 3. 批量查这些一级评论的**全部**回复（一次 IN）----
        List<Long> topIds = new ArrayList<>(pageComments.size());
        for (Comment c : pageComments) {
            topIds.add(c.getId());
        }
        List<Comment> allReplies = commentMapper.selectList(new LambdaQueryWrapper<Comment>()
                .in(Comment::getParentId, topIds)
                .in(Comment::getStatus, visibleCommentStatuses())
                .orderByAsc(Comment::getId));

        // ---- 3.1 回复的可见性过滤（在内存里做，但**复用同一个判断方法**）----
        //    ⚠️ 只有存在待审回复时才去查"评论→所属用户"映射（那需要一次额外查询）；
        //       绝大多数情况下这一页全是已发布内容，不必付这个代价。
        List<Comment> pendingCandidates = new ArrayList<>(allReplies);
        pendingCandidates.addAll(pageComments);
        Map<Long, Long> ownerIdByCommentId = hasPendingComment(pendingCandidates)
                ? loadCommentOwnerIds(pendingCandidates)
                : Map.of();
        allReplies.removeIf(r -> !isCommentVisible(r, viewerUserId, ownerIdByCommentId));

        // ---- 4. 批量查点赞数（评论类，一次 IN 聚合）----
        Map<Long, Integer> likeCounts = loadCommentLikeCounts(pageComments, allReplies);

        // ---- 5. 批量查匿名身份（一次 IN）----
        //    ⚠️ 必须把回复的身份也一起查 —— 否则回复的昵称会是 null
        Set<Long> identityIds = new HashSet<>();
        for (Comment c : pageComments) {
            identityIds.add(c.getAnonymousIdentityId());
        }
        for (Comment c : allReplies) {
            identityIds.add(c.getAnonymousIdentityId());
        }
        Map<Long, AnonymousIdentity> identityMap = loadIdentities(identityIds);

        // ---- 6. 组装（回复按 parentId 分组，每组取前 3 条）----
        //    ⭐ 按 parentId 分组后用 LinkedHashMap 保持顺序，再逐组截取
        Map<Long, List<Comment>> repliesByParent = new HashMap<>();
        for (Comment r : allReplies) {
            repliesByParent.computeIfAbsent(r.getParentId(), k -> new ArrayList<>()).add(r);
        }

        // ⭐ 楼主身份 ID —— 用于标记 isAuthor（比较身份是否相同，不做 userId 反查）
        Long authorIdentityId = post.getAnonymousIdentityId();

        List<CommentItemResponse> items = new ArrayList<>(pageComments.size());
        for (Comment c : pageComments) {
            CommentItemResponse item = new CommentItemResponse();
            item.setCommentId(c.getId());
            fillIdentity(item, c.getAnonymousIdentityId(), identityMap);
            item.setContent(c.getContent());
            item.setIsAuthor(authorIdentityId != null
                    && authorIdentityId.equals(c.getAnonymousIdentityId()));
            item.setLikeCount(likeCounts.getOrDefault(c.getId(), 0));
            item.setCreatedAt(c.getCreatedAt());

            // ⭐ 回复：按 id 正序，取前 3 条
            List<Comment> replies = repliesByParent.getOrDefault(c.getId(), List.of());
            List<CommentReplyResponse> replyVOs = new ArrayList<>();
            for (int i = 0; i < Math.min(replies.size(), MAX_REPLIES_PER_COMMENT); i++) {
                Comment r = replies.get(i);
                CommentReplyResponse vo = new CommentReplyResponse();
                vo.setCommentId(r.getId());
                fillIdentity(vo, r.getAnonymousIdentityId(), identityMap);
                vo.setContent(r.getContent());
                // ⭐ replyToName：被回复者的昵称（即父评论的昵称）。
                //    ⚠️ 父评论在**本页**里一定存在（回复是按 parentId ∈ pageComments 查的），
                //       因此这里总能拿到名字 —— 不会出现 null。
                vo.setReplyToName(displayNameOf(c.getAnonymousIdentityId(), identityMap));
                vo.setLikeCount(likeCounts.getOrDefault(r.getId(), 0));
                vo.setCreatedAt(r.getCreatedAt());
                replyVOs.add(vo);
            }
            item.setReplies(replyVOs);
            items.add(item);
        }

        return buildCursor(topComments, items, pageSize);
    }

    /**
     * 构造评论列表的游标分页结果。
     *
     * <p><b>⭐⭐ 为什么不能直接把 {@code items} 交给 {@link CursorResult#of}</b>
     *
     * <p>本方法的组装过程是：<b>查出 {@code size+1} 条 → 截断到 {@code size} → 再逐条组装</b>
     * （因为"批量查回复 / 点赞 / 身份"都只应针对这一页的评论）。
     * 而 {@code CursorResult.of} 的契约是"<b>传入未截断的完整列表</b>，
     * 由它自己切片并计算 {@code hasMore} / {@code nextCursor}"。
     *
     * <p>若把已经截断的 {@code items} 传给它，{@code fullList.size() > size}
     * <b>永远为 false</b> —— 表现为 <b>{@code hasMore} 恒为 false、{@code nextCursor} 恒为 null，
     * 前端永远翻不到第二页</b>。
     *
     * <p><b>⚠️ 本项目在 3.1.6 的 {@code MyPostsApiTest} 踩过一次同类问题</b>
     * （那次是"先按 SQL LIMIT 截断、再 {@code subList}"，双重截断），
     * 这次是"截断之后再判断"。<b>同一个陷阱的两面</b>，
     * 因此这里显式构造并留下记录，避免第三次。
     *
     * <p>做法：<b>判断依据换成未截断的 {@code topComments}</b>，
     * 再由本方法手工构造结果 —— "数据用截断后的、判断用未截断的"，两者各取所需。
     *
     * @param topComments 未截断的查询结果（{@code size+1} 条）
     * @param items       已组装好的当前页（至多 {@code size} 条）
     */
    private CursorResult<CommentItemResponse> buildCursor(List<Comment> topComments,
                                                          List<CommentItemResponse> items,
                                                          int pageSize) {
        boolean hasMore = topComments.size() > pageSize;
        Long nextCursor = hasMore && !items.isEmpty()
                ? items.get(items.size() - 1).getCommentId()
                : null;
        return CursorResult.ofPage(items, hasMore, nextCursor);
    }

    /**
     * 校验帖子存在且对当前访问者**可见**（与 3.4.5 详情页同一套口径）。
     *
     * <p><b>⭐ 为什么评论列表要复用详情页的可见性，而不是只看"帖子存在"</b>：
     * 若只看存在性，<b>待审（{@code pending}）/ 仅自己可见（{@code self_only}）的帖子
     * 会被任何人翻出评论</b> —— 而帖子本身是看不到的。
     * 那等于用一个"侧门"绕过了详情页的可见性控制。
     *
     * @return 帖子实体（组装 {@code isAuthor} 需要读它的 {@code anonymousIdentityId}）
     */
    private Post requireViewablePost(Long postId, Long viewerUserId) {
        if (postMapper.existsIgnoringLogicDelete(postId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在");
        }
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已删除");
        }
        if (post.getDestroyedAt() != null
                || PostStatus.DESTROYED.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已销毁");
        }

        String status = post.getStatus();
        if (!PostStatus.PUBLISHED.getCode().equals(status)) {
            Long ownerId = authService.ownerIdOfPost(postId);
            boolean isAuthor = viewerUserId != null && ownerId != null && ownerId.equals(viewerUserId);
            if (!isAuthor) {
                throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容不可见");
            }
        }
        return post;
    }

    /**
     * 客户评论可见的状态白名单。
     *
     * <p><b>⭐⭐ 与帖子列表同理，用"白名单"而不是"排除 {@code deleted}"</b>：
     * 排除法会让 {@code pending}（待审评论）、{@code blocked} 一起漏进公开列表 ——
     * <b>待审评论提前曝光与待审帖子同理严重</b>。
     *
     * <p>{@code deleted} 本来就查不到（{@code @TableLogic} 自动追加
     * {@code deleted_at IS NULL}），但把它列进来的意义是<b>明确表达意图</b> ——
     * 读代码的人不必去确认"逻辑删除是否生效"。
     */
    private List<String> visibleCommentStatuses() {
        return List.of(PostStatus.PUBLISHED.getCode(), PostStatus.PENDING.getCode());
    }

    /**
     * 对一级评论应用"作者可见自己的待审评论"的约束。
     *
     * <p><b>⭐ 与 3.4.5 详情页的 {@code self_only} 处理完全同构</b>：
     * 游客 / 他人只能看 {@code published}；
     * 作者本人还能看到自己的 {@code pending}（评论）。
     *
     * <p><b>⭐ 为什么作者要看得到自己的待审评论</b>：
     * 他在评论区刚发完，界面上必须能看到"我这条评论正在审核中" ——
     * 否则用户会以为评论发丢了，<b>反复重发</b>。
     */
    private void applyCommentOwnerVisibility(LambdaQueryWrapper<Comment> wrapper, Long viewerUserId) {
        if (viewerUserId == null) {
            wrapper.eq(Comment::getStatus, PostStatus.PUBLISHED.getCode());
            return;
        }
        String published = PostStatus.PUBLISHED.getCode();
        String pending = PostStatus.PENDING.getCode();
        // published ∪ (pending ∩ 我的)
        wrapper.and(w -> w
                .eq(Comment::getStatus, published)
                .or(o -> o
                        .eq(Comment::getStatus, pending)
                        .inSql(Comment::getAnonymousIdentityId,
                                "SELECT id FROM anonymous_identity WHERE user_id = " + viewerUserId)));
    }

    /**
     * 单条回复是否对访问者可见。
     *
     * <p><b>⭐⭐ 为什么抽成一个方法、且一级与二级共用同一套规则</b>：
     * 一级评论的可见性写在 SQL 里、二级回复的在内存里 ——
     * 若各写一份判断，两处迟早会不一致（"列表能看到的评论，它的回复却看不到"）。
     * <b>共用这个方法后，"什么评论能看"只有一处定义。</b>
     *
     * <p><b>⚠️ 为什么需要 {@code ownerIdByCommentId}</b>：
     * {@code Comment} 实体里**没有 {@code userId}**（匿名隔离的设计要求）——
     * 它只有 {@code anonymousIdentityId}。因此要判断"这条待审评论是不是我发的"，
     * 必须先由身份反查出 userId。调用方**一次性批量**查好这个映射传进来，
     * 而不是在这里逐条查（那就是 N+1）。
     *
     * @param ownerIdByCommentId 评论 ID → 该评论所属用户 ID
     */
    private boolean isCommentVisible(Comment comment, Long viewerUserId,
                                     Map<Long, Long> ownerIdByCommentId) {
        String status = comment.getStatus();
        if (PostStatus.PUBLISHED.getCode().equals(status)) {
            return true;   // 已发布：所有人可见
        }
        if (!PostStatus.PENDING.getCode().equals(status)) {
            // 其它状态（blocked / destroyed / 未知）一律不可见。
            // ⚠️ 用"白名单"思路：将来新增状态默认不可见（少显示），而不是默认可见（泄露）
            return false;
        }
        // 待审：**只有作者本人可见**
        if (viewerUserId == null) {
            return false;
        }
        Long ownerId = ownerIdByCommentId.get(comment.getId());
        return viewerUserId.equals(ownerId);
    }

    /**
     * 批量建立"评论 ID → 所属用户 ID"映射（供待审评论的可见性判断使用）。
     *
     * <p><b>⭐ 两次查询搞定，与评论条数无关</b>：
     * <ol>
     *   <li>收集这批评论的 {@code anonymousIdentityId}</li>
     *   <li>一次 {@code IN} 查出身份 → userId</li>
     * </ol>
     * 逐条查的话，40 条评论就是 40 次查询。
     *
     * <p><b>⚠️ 只在确实存在待审评论时才查</b>（调用方先判断）——
     * 绝大多数情况下这一页全是已发布评论，那次查询是纯浪费。
     */
    private Map<Long, Long> loadCommentOwnerIds(List<Comment> comments) {
        Map<Long, Long> result = new HashMap<>();
        Set<Long> identityIds = new HashSet<>();
        for (Comment c : comments) {
            if (c.getAnonymousIdentityId() != null) {
                identityIds.add(c.getAnonymousIdentityId());
            }
        }
        if (identityIds.isEmpty()) {
            return result;
        }
        Map<Long, Long> userIdByIdentityId = new HashMap<>();
        for (AnonymousIdentity ai : identityMapper.selectBatchIds(identityIds)) {
            userIdByIdentityId.put(ai.getId(), ai.getUserId());
        }
        for (Comment c : comments) {
            Long uid = userIdByIdentityId.get(c.getAnonymousIdentityId());
            if (uid != null) {
                result.put(c.getId(), uid);
            }
        }
        return result;
    }

    /** 这批评论里是否有待审的（决定是否需要去查 ownerId 映射） */
    private boolean hasPendingComment(List<Comment> comments) {
        for (Comment c : comments) {
            if (PostStatus.PENDING.getCode().equals(c.getStatus())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 批量查评论点赞数（{@code target_type = 'comment'}）。
     *
     * <p><b>⭐ 一次查出这一页所有评论 + 回复的点赞数</b>：
     * 逐条查的话，10 条一级评论 + 每条 3 条回复 = 40 次查询。
     */
    private Map<Long, Integer> loadCommentLikeCounts(List<Comment> topComments,
                                                     List<Comment> replies) {
        List<Long> ids = new ArrayList<>();
        for (Comment c : topComments) {
            ids.add(c.getId());
        }
        for (Comment c : replies) {
            ids.add(c.getId());
        }
        Map<Long, Integer> counts = new HashMap<>();
        if (ids.isEmpty()) {
            return counts;
        }
        List<LikeRecord> records = likeRecordMapper.selectList(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getTargetType, TARGET_COMMENT)
                .eq(LikeRecord::getType, TYPE_LIKE)
                .in(LikeRecord::getTargetId, ids));
        for (LikeRecord r : records) {
            counts.merge(r.getTargetId(), 1, Integer::sum);
        }
        return counts;
    }

    /** 批量查匿名身份 */
    private Map<Long, AnonymousIdentity> loadIdentities(Set<Long> identityIds) {
        Map<Long, AnonymousIdentity> map = new HashMap<>();
        if (identityIds.isEmpty()) {
            return map;
        }
        for (AnonymousIdentity ai : identityMapper.selectBatchIds(identityIds)) {
            map.put(ai.getId(), ai);
        }
        return map;
    }

    /** 把身份信息填进"一级评论"VO */
    private void fillIdentity(CommentItemResponse item, Long identityId,
                              Map<Long, AnonymousIdentity> identityMap) {
        AnonymousIdentity ai = identityMap.get(identityId);
        if (ai != null) {
            item.setDisplayName(ai.getDisplayName());
            item.setAvatarSeed(ai.getAvatarSeed());
        }
    }

    /** 把身份信息填进"二级回复"VO */
    private void fillIdentity(CommentReplyResponse item, Long identityId,
                              Map<Long, AnonymousIdentity> identityMap) {
        AnonymousIdentity ai = identityMap.get(identityId);
        if (ai != null) {
            item.setDisplayName(ai.getDisplayName());
            item.setAvatarSeed(ai.getAvatarSeed());
        }
    }

    /** 取某身份的昵称（{@code replyToName} 用） */
    private String displayNameOf(Long identityId, Map<Long, AnonymousIdentity> identityMap) {
        AnonymousIdentity ai = identityMap.get(identityId);
        return ai == null ? null : ai.getDisplayName();
    }

    /** 校验并归一化分页大小（默认 10、最大 20） */
    private int validatePageSize(Integer size) {
        if (size == null) {
            return COMMENT_PAGE_DEFAULT_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > COMMENT_PAGE_MAX_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + COMMENT_PAGE_MAX_SIZE);
        }
        return size;
    }

    /** 校验游标（必须是正整数；{@code null} 表示第一页） */
    private Long validateCursor(Long cursor) {
        if (cursor == null) {
            return null;
        }
        if (cursor <= 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "cursor 必须为正整数");
        }
        return cursor;
    }

    // ==================================================================================
    //  删除评论 3.5.3
    // ==================================================================================

    /**
     * 删除评论 —— {@code DELETE /comments/{id}}（3.5.3）。
     *
     * <p><b>⭐ 执行顺序</b>：
     * <ol>
     *   <li>查评论（{@code @TableLogic} 自动过滤已删除 → 已删的走到"不存在"分支）</li>
     *   <li>校验归属（只能删自己的）</li>
     *   <li>若是一级评论：<b>先级联软删回复并拿到条数</b></li>
     *   <li>软删评论本身（拿到真实影响行数）</li>
     *   <li>按"1 + 回复数"扣减 {@code post.comment_count}</li>
     * </ol>
     *
     * <p><b>⭐⭐ 第 3 步必须在第 4 步之前</b>：级联删除靠 {@code parent_id} 定位回复，
     * 而父评论一旦被标记删除，虽然 {@code parent_id} 字段还在、
     * 但<b>若先查后删的中间有并发写入，顺序颠倒会让"新插入的回复"逃过级联</b>。
     * 先删子再删父，能保证"父被删时，其下不存在未处理的回复"。
     *
     * <p><b>⚠️ 扣减用真实影响行数，不用"预先计算的数量"</b>：
     * {@code UPDATE} 的返回值是数据库给出的权威结果；
     * 若先查出数量再扣减，两次操作之间被并发穿插就会对不上。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CommentDeleteResponse deleteComment(Long commentId, Long userId) {
        // ---- 1. 查评论（已删除的查不到 → 走到"不存在"分支，这正是我们要的）----
        Comment comment = commentMapper.selectById(commentId);
        if (comment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "评论不存在或已被删除");
        }

        // ---- 2. 归属校验：只能删自己的评论 ----
        if (!isCommentOwner(comment, userId)) {
            log.warn("⭐ 试图删除他人的评论：commentId={}, 操作人={}", commentId, userId);
            // ⚠️ 返回 10003 而不是 10004：这里**承认评论存在**，
            //    因为评论是公开可见的，用户本来就能看到它 ——
            //    谎称"不存在"没有意义，反而让前端无法给出准确提示。
            throw new BizException(ErrorCode.FORBIDDEN, "只能删除自己的评论");
        }

        // ---- 3. 若是一级评论：级联软删其二级回复（先删子，见方法注释）----
        int deletedReplies = 0;
        if (comment.getParentId() == null) {
            deletedReplies = commentMapper.softDeleteRepliesByParentId(commentId);
            if (deletedReplies > 0) {
                log.info("删除一级评论时级联删除了 {} 条回复：commentId={}", deletedReplies, commentId);
            }
        }

        // ---- 4. 软删评论本身 ----
        int affected = commentMapper.softDeleteById(commentId);
        if (affected == 0) {
            // ⚠️ 能走到这里说明：查出来时还在、删除时已被删（并发）。
            //    此时**不能**继续扣减计数 —— 那次删除已经扣过了，再扣就是重复扣减。
            log.warn("⭐ 并发删除：评论在查询与删除之间已被删除，本次不扣减计数：commentId={}", commentId);
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "评论已被删除");
        }

        // ---- 5. 扣减帖子评论数（1 条评论 + 级联删除的回复数）----
        //    ⭐⭐⭐ 必须用 CASE 而不是 GREATEST(..., 0)，原因很反直觉：
        //       comment_count 是 **INT UNSIGNED**。MySQL 在无符号列上做减法时，
        //       只要结果会变成负数，**在"计算"阶段就抛错**：
        //         ERROR 1690: BIGINT UNSIGNED value is out of range in '(`post`.`comment_count` - 1)'
        //       GREATEST 是之后才求值的，**根本来不及兜底** ——
        //       结果就是"想防的负数没防住，反而把一个原本能完成的删除变成了 500"。
        //       实测三种写法（计数为 0 时）：GREATEST ❌1690 / CAST 成有符号 ❌1264 / CASE ✅0。
        //       CASE 在**做减法之前**就判断，因此不会触发无符号溢出。
        int total = 1 + deletedReplies;
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, comment.getPostId())
                .setSql("comment_count = CASE WHEN comment_count >= " + total
                        + " THEN comment_count - " + total + " ELSE 0 END"));

        log.info("删除评论成功：commentId={}, postId={}, userId={}, 级联回复={}",
                commentId, comment.getPostId(), userId, deletedReplies);

        CommentDeleteResponse resp = new CommentDeleteResponse();
        resp.setCommentId(commentId);
        resp.setDeletedReplyCount(deletedReplies);
        resp.setDeletedAt(LocalDateTime.now());
        return resp;
    }

    /**
     * 判断评论是否属于该用户。
     *
     * <p><b>⚠️ 必须经身份反查</b>：{@code Comment} 实体里**没有 {@code userId}**
     * （匿名隔离的设计要求），只有 {@code anonymousIdentityId}。
     *
     * <p><b>⭐ 为什么不复用 {@code AuthService.ownerIdOfPost}</b>：
     * 那个方法只服务"帖子"（先查 post 拿 identity，再查 identity 拿 userId）。
     * 评论需要**同一个两步逻辑但起点不同** —— 强行复用会让那个方法的语义变模糊
     * （它现在明确叫"ownerIdOfPost"）。
     * <b>宁可多写一个私有方法，也不要让一个方法开始"什么都查"。</b>
     */
    private boolean isCommentOwner(Comment comment, Long userId) {
        if (userId == null || comment.getAnonymousIdentityId() == null) {
            return false;
        }
        AnonymousIdentity identity = identityMapper.selectById(comment.getAnonymousIdentityId());
        return identity != null && userId.equals(identity.getUserId());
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
        if (used > systemParams.getCommentRateLimit().getPerHour()) {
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
