package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.dto.request.PostCreateRequest;
import com.campus.treehole.dto.request.PostUpdateRequest;
import com.campus.treehole.dto.response.PostCreateResponse;
import com.campus.treehole.dto.response.PostUpdateResponse;
import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.AuditPriority;
import com.campus.treehole.enums.AuditSource;
import com.campus.treehole.enums.EmotionTag;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.enums.UserStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.AuditTaskMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.PostImageMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UploadRecordMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.service.AuthService;
import com.campus.treehole.service.IdentityView;
import com.campus.treehole.service.PostService;
import com.campus.treehole.service.WordFilterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 帖子服务实现（《接口文档.md》3.4）。
 *
 * <p><b>当前实现范围</b>：发布树洞 3.4.1。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PostServiceImpl implements PostService {

    private final PostMapper postMapper;
    private final PostImageMapper postImageMapper;
    private final CommentMapper commentMapper;
    private final AuditTaskMapper auditTaskMapper;
    private final UploadRecordMapper uploadRecordMapper;
    private final AnonymousIdentityMapper anonymousIdentityMapper;
    private final UserMapper userMapper;
    private final WordFilterService wordFilterService;
    private final AuthService authService;
    private final CacheUtil cacheUtil;

    /** 发帖频率限制（BR-015）：10 帖/小时、30 帖/天 */
    private static final int POST_LIMIT_PER_HOUR = 10;
    private static final int POST_LIMIT_PER_DAY = 30;

    /** 允许的 TTL 档位（秒）。{@code 0} 表示永久 */
    private static final Set<Integer> ALLOWED_TTL = Set.of(0, 3600, 21600, 86400, 604800);
    private static final int DEFAULT_TTL = 86400;

    /** 单帖最多图片数 */
    private static final int MAX_IMAGES = 9;

    /**
     * 发布树洞 —— {@code POST /posts}（3.4.1）。
     *
     * <p><b>⭐ 执行顺序即设计，不要重排</b>：
     * <ol>
     *   <li>取登录用户 + <b>账号状态校验</b>（禁言/封禁不能发帖）</li>
     *   <li>参数校验（TTL 档位、图片数量与去重）</li>
     *   <li><b>频率限制</b>（小时 + 天，双窗口）</li>
     *   <li><b>敏感词检测</b> —— {@code reject} 直接抛错不落库；
     *       {@code intercept} 转待审；其余正常发布</li>
     *   <li>解析/创建匿名身份</li>
     *   <li>插入帖子（正文用检测<b>处置后</b>的文本）+ 回填身份的 post_id</li>
     *   <li>插入图片（归属校验 + 元数据补全）</li>
     *   <li>{@code intercept} 时插入审核任务</li>
     * </ol>
     *
     * <p><b>⭐⭐ 为什么检测要在"插帖子"之前</b>：{@code reject} 档必须<b>不落库</b>
     * （文档明确要求）。若先插帖子再检测，就得再删掉它 —— 既浪费又可能留下痕迹。
     * 而检测是纯内存计算（AC 自动机），放前面没有任何代价。
     *
     * <p><b>⚠️ 事务边界（方法级 {@code @Transactional}）</b>：
     * 身份 + 帖子 + 图片 + 审核任务在同一事务内。
     * 若图片校验失败，<b>帖子与身份一起回滚</b> ——
     * 不留"有帖子没图"或"有身份没帖子"的中间态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PostCreateResponse createPost(PostCreateRequest request) {
        Long userId = UserContext.requireUserId();

        // ---- 1. 账号状态校验 ----
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已注销");
        }
        if (UserStatus.MUTED.getCode().equals(user.getStatus())) {
            // ⭐ 禁言（10007）与封禁（10006）分开：禁言是"暂时不能发言"，
            //    前端应展示"你被禁言至 X 时间"，而不是"账号被封禁"
            throw new BizException(ErrorCode.ACCOUNT_MUTED, buildMutedMessage(user));
        }
        if (UserStatus.BANNED.getCode().equals(user.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }

        // ---- 2. 参数校验 ----
        int ttl = validateTtl(request.getTtl());
        List<String> imageUrls = normalizeImages(request.getImages());

        // ---- 3. 频率限制（双窗口）----
        checkRateLimit(userId);

        // ---- 4. 敏感词检测（同步，AC 自动机）----
        //    ⭐ 主链路**不调 AI**：AI 是异步的（1-5 秒），放进主链路会让发帖等 5 秒，
        //       且 AI 一挂就无法发帖。当前设计下 AI 挂掉只损失识别能力，不损失可用性（FR-AI-007）。
        WordCheckResult checkResult = wordFilterService.check(request.getContent());
        String action = checkResult.getAction();

        if ("reject".equals(action)) {
            // ⭐ reject 档：不落库，返回 10001
            log.warn("发帖被拒（命中 reject 级词条）：userId={}, 命中={}",
                    userId, checkResult.getMatches().stream()
                            .filter(m -> "reject".equals(m.action()))
                            .map(m -> m.category() + ":" + m.word())
                            .limit(3).toList());
            throw new BizException(ErrorCode.PARAM_ERROR, "内容包含违规信息，请修改后重试");
        }

        // ⭐ intercept 档：**返回成功码**，帖子置为 pending（受理成功、等待审核）。
        //    若返回错误码，用户会以为发帖失败而反复重试，产生大量重复待审内容。
        boolean needAudit = "intercept".equals(action);

        // ---- 5. 解析匿名身份 ----
        IdentityView identity = resolveIdentity(request.getAnonymousIdentityId(), userId);

        // ---- 6. 插入帖子（正文用检测处置后的文本）----
        LocalDateTime now = LocalDateTime.now();
        Post post = new Post();
        // ⭐ 学校取自用户账号，不从前端传 —— 否则用户可以传别的学校把内容投进他人的树洞
        post.setSchool(user.getSchool());
        post.setAnonymousIdentityId(identity.getId());
        // ⭐ 用 checkResult.getText() 而不是 request.getContent()：
        //    replace 档的命中处必须已替换为 *，否则"词库说要替换、结果原样存了"
        post.setContent(checkResult.getText());
        post.setEmotionTag(normalizeEmotionTag(request.getEmotionTag()));
        post.setStatus(needAudit ? PostStatus.PENDING.getCode() : PostStatus.PUBLISHED.getCode());
        post.setTtlSeconds(ttl);
        post.setDestroyAt(ttl == 0 ? null : now.plusSeconds(ttl));
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setFavoriteCount(0);
        post.setReportCount(0);
        // IP 归属地只应落到省级（精确 IP 属于可定位到个人的信息）。
        // 当前阶段不接入 IP 库，因此留空而不是存完整 IP。
        post.setIpRegion(null);
        post.setCreatedAt(now);

        postMapper.insert(post);

        // ---- 6.1 回填身份绑定的帖子 ID ----
        updateIdentityPostId(identity.getId(), post.getId());

        // ---- 7. 插入图片（归属校验 + 元数据补全）----
        insertImages(post.getId(), imageUrls, userId);

        // ---- 8. intercept 档：创建审核任务 ----
        if (needAudit) {
            createAuditTask(post.getId(), checkResult);
        }

        log.info("发帖成功：postId={}, userId={}, status={}, ttl={}s, 图片={}张, 检测动作={}",
                post.getId(), userId, post.getStatus(), ttl, imageUrls.size(),
                action == null ? "无命中" : action);

        PostCreateResponse resp = new PostCreateResponse();
        resp.setPostId(post.getId());
        resp.setStatus(post.getStatus());
        resp.setDisplayName(identity.getDisplayName());
        resp.setDestroyAt(post.getDestroyAt());
        resp.setNeedsAudit(needAudit);
        return resp;
    }

    // ==================================================================================
    //  编辑帖子 3.4.2
    // ==================================================================================

    /**
     * 编辑树洞 —— {@code PUT /posts/{id}}（3.4.2）。
     *
     * <p><b>⭐ 执行顺序即设计</b>：
     * <ol>
     *   <li><b>加载帖子并确认它存在且状态可编辑</b>（先判存在性，再判归属 ——
     *       顺序反了会把"帖子不存在"误报成"无权限"）</li>
     *   <li><b>归属校验</b>（横向越权防护，NFR-S-004）</li>
     *   <li>账号状态校验（禁言不能编辑）</li>
     *   <li>空请求拒绝（什么都没改就不该写库）</li>
     *   <li><b>重跑敏感词检测</b>（若改了正文）——
     *       这是防"先发正常内容、过审后改违规"的唯一手段</li>
     *   <li>按检测结果决定是否应用修改</li>
     *   <li>应用修改（正文 / 图片 / 情绪标签）</li>
     * </ol>
     *
     * <p><b>⭐⭐ 为什么不先判归属、再判状态</b>：
     * 若先判归属，一条<b>不存在</b>的帖子会因为反查不到作者而返回 `10003`（无权限），
     * 用户看到"你没有权限"会以为是自己账号的问题。
     * 先判存在性就能给出 `20002`（内容状态非法/不存在）——
     * <b>提示与真实原因一致，用户才知道该找什么。</b>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PostUpdateResponse updatePost(Long postId, PostUpdateRequest request) {
        Long userId = UserContext.requireUserId();

        // ---- 1. 加载帖子 + 状态校验 ----
        Post post = postMapper.selectById(postId);
        if (post == null) {
            // ⚠️ 已被逻辑删除的帖子在这里也查不到（@TableLogic 自动追加 deleted_at IS NULL），
            //    因此"已删除"与"不存在"共用 20002，这是有意的：
            //    对用户而言两者都是"这条内容没了"，区分反而会泄露"它存在过"
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "帖子不存在或已删除");
        }
        if (post.getDestroyedAt() != null
                || PostStatus.DESTROYED.getCode().equals(post.getStatus())
                || PostStatus.DELETED.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已销毁，无法编辑");
        }
        // ⭐ pending 不可编辑：待审时编辑会让审核员看到的内容与最终内容不一致
        if (PostStatus.PENDING.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_AUDITING,
                    "内容审核中，暂时无法编辑，请等待审核结果");
        }
        // blocked（已屏蔽）/ destroyed 等状态同样不允许编辑
        if (!PostStatus.PUBLISHED.getCode().equals(post.getStatus())
                && !PostStatus.SELF_ONLY.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "当前状态不支持编辑");
        }

        // ---- 2. 归属校验（横向越权防护）----
        Long ownerId = authService.ownerIdOfPost(postId);
        if (ownerId == null || !ownerId.equals(userId)) {
            // ⚠️ 这里刻意不告诉调用方"这条帖子属于别人" —— 那等于确认了帖子存在
            log.warn("⭐ 越权编辑尝试：操作者 userId={}, 帖子 postId={}", userId, postId);
            throw new BizException(ErrorCode.FORBIDDEN, "只能编辑自己发布的树洞");
        }

        // ---- 3. 账号状态校验（被禁言者也不该能改内容）----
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

        // ---- 4. 空请求拒绝 ----
        if (request.isEmptyRequest()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "没有需要修改的内容");
        }

        // ---- 5. 重跑敏感词检测（仅当改了正文）----
        //    ⭐⭐ 这是本节的核心：不重跑检测就存在
        //       "先发正常内容、审核通过后再改成违规内容"的绕过路径
        WordCheckResult checkResult = null;
        boolean contentChanged = request.getContent() != null;
        if (contentChanged) {
            checkResult = wordFilterService.check(request.getContent());
            String action = checkResult.getAction();

            // ⭐ reject / intercept 在"编辑"场景下都是"拒绝修改"（理由见 PostService 的方法注释）
            if ("reject".equals(action) || "intercept".equals(action)) {
                log.warn("⭐ 编辑被拒（命中 {} 级词条），原内容保持不变："
                                + "postId={}, userId={}, 命中={}",
                        action, postId, userId,
                        checkResult.getMatches().stream()
                                .filter(m -> action.equals(m.action()))
                                .map(m -> m.category() + ":" + m.word())
                                .limit(3).toList());
                return buildRejectedResponse(post, action);
            }
        }

        // ---- 6. 应用修改 ----
        LocalDateTime now = LocalDateTime.now();

        if (contentChanged) {
            // ⭐ 用检测处置后的文本（replace 档命中处已打码）
            post.setContent(checkResult.getText());
        }
        if (request.getEmotionTag() != null) {
            post.setEmotionTag(normalizeEmotionTag(request.getEmotionTag()));
        }
        post.setUpdatedAt(now);
        postMapper.updateById(post);

        // 图片：⭐ 只在用户**显式提供了** images 字段时才处理
        // （imagesPresent=false 表示"别动图片"，与"传了空数组=清空"是两回事）
        if (request.isImagesPresent()) {
            replaceImages(postId, request.getImages(), userId);
        }

        log.info("编辑成功：postId={}, userId={}, 改正文={}, 改图片={}, 改情绪={}, 检测动作={}",
                postId, userId, contentChanged, request.isImagesPresent(),
                request.getEmotionTag() != null,
                checkResult == null ? "未检测" : (checkResult.getAction() == null ? "无命中" : checkResult.getAction()));

        return buildResponse(post, true, null);
    }

    /**
     * 构造"修改被拒"的响应。
     *
     * <p><b>⭐ 关键：这里返回的正文/图片/情绪都是数据库中的**原值**</b> ——
     * 前端据此把编辑框恢复成"实际在线的内容"，
     * 避免用户以为自己的修改生效了（刷新页面才发现没有）。
     *
     * <p><b>⚠️ 为什么不直接把用户提交的内容回显</b>：那会让用户以为改成功了，
     * 但实际库里还是旧内容 —— 这种"界面与数据不一致"是最难排查的体验问题。
     */
    private PostUpdateResponse buildRejectedResponse(Post post, String action) {
        String reason = "reject".equals(action)
                ? "修改内容包含违规信息，未生效，请修改后重试"
                : "修改内容需要人工审核，为避免打断已发布的内容，本次修改未生效，请调整后重试";
        return buildResponse(post, false, reason);
    }

    /**
     * 构造编辑响应（含帖子当前的真实内容）。
     *
     * <p><b>⭐ 每次都从库里读图片列表</b>（而不是用请求里的）：
     * 响应承诺的是"帖子的当前状态"，被拒时是原图片、成功时是刚写入的图片 ——
     * 只有查库才能保证两者都对。
     */
    private PostUpdateResponse buildResponse(Post post, boolean applied, String rejectReason) {
        List<PostImage> images = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>()
                        .eq(PostImage::getPostId, post.getId())
                        .orderByAsc(PostImage::getSortOrder));
        List<String> urls = new ArrayList<>(images.size());
        for (PostImage img : images) {
            urls.add(img.getUrl());
        }

        PostUpdateResponse resp = new PostUpdateResponse();
        resp.setPostId(post.getId());
        resp.setApplied(applied);
        resp.setStatus(post.getStatus());
        resp.setCurrentContent(post.getContent());
        resp.setCurrentImages(urls);
        resp.setCurrentEmotionTag(post.getEmotionTag());
        resp.setRejectReason(rejectReason);
        return resp;
    }

    /**
     * 替换帖子的图片列表（清空 + 重建）。
     *
     * <p><b>⭐ 为什么是"清空重建"而不是"增量比对"</b>：
     * 图片列表是有序的（{@code sort_order}），用户可能删除中间一张、插入一张、
     * 或调整顺序。增量比对的复杂度远高于清空重建，而单帖最多 9 张 ——
     * 重建的总代价完全可接受。<b>用复杂度换来的正确性是划算的。</b>
     *
     * <p><b>⭐⭐ 必须同时维护 {@code upload_record.referenced}</b>：
     * 被移除的图片要把 {@code referenced} 改回 0（否则孤儿清理永远认为它还在用，
     * 文件永远不被回收）；新加入的图片要改成 1。
     * <b>漏掉这一步的后果是磁盘只增不减</b>——而且不会有任何报错。
     *
     * @param urls 新图片列表；{@code null} 或空表示清空
     */
    private void replaceImages(Long postId, List<String> urls, Long userId) {
        // ---- 1. 取出旧图片，把它们的 upload_record 标记释放 ----
        List<PostImage> oldImages = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>().eq(PostImage::getPostId, postId));
        if (!oldImages.isEmpty()) {
            List<String> oldUrls = new ArrayList<>(oldImages.size());
            for (PostImage img : oldImages) {
                oldUrls.add(img.getUrl());
            }
            // ⚠️ 每次编辑都会重新生成一批图片行，因此这里用物理删除而不是逻辑删除：
            //    post_image 没有 deleted_at 字段，它记录的是"帖子当前用哪几张图"，
            //    历史版本没有保留价值（正文才有）
            postImageMapper.delete(new LambdaQueryWrapper<PostImage>()
                    .eq(PostImage::getPostId, postId));
            uploadRecordMapper.update(null, new LambdaUpdateWrapper<UploadRecord>()
                    .in(UploadRecord::getUrl, oldUrls)
                    .set(UploadRecord::getReferenced, 0));
        }

        // ---- 2. 插入新图片（复用发帖时的归属校验 + 元数据补全逻辑）----
        //    ⭐ 复用而不是重写：归属校验与元数据补全的口径必须与发帖完全一致，
        //       否则会出现"发帖能用的图，编辑时用不了"这类不一致
        insertImages(postId, urls == null ? List.of() : urls, userId);
    }

    // ==================================================================================
    //  删除帖子 3.4.3
    // ==================================================================================

    /**
     * 删除树洞 —— {@code DELETE /posts/{id}}（3.4.3）。
     *
     * <p><b>⭐ 执行顺序即设计</b>：
     * <ol>
     *   <li><b>先判"物理上是否存在"</b>（绕过 {@code @TableLogic}）——
     *       这是 {@code 10004} 与 {@code 20002} 能区分开的前提</li>
     *   <li>再判"是否已删除 / 已销毁"</li>
     *   <li><b>归属校验</b>（横向越权防护）</li>
     *   <li>软删除帖子（同时置 {@code status='deleted'}）</li>
     *   <li><b>级联隐藏评论</b></li>
     *   <li><b>释放图片</b>（删 {@code post_image} 行 + 释放 {@code upload_record.referenced}）</li>
     * </ol>
     *
     * <p><b>⭐⭐ 为什么第 1 步必须绕过 {@code @TableLogic}</b>：
     * {@code selectById} 对已软删除的帖子返回 {@code null}，与"从未存在"无法区分。
     * 若不做这一步，就只能二选一：
     * <ul>
     *   <li>一律回 {@code 10004} → 用户点旧链接看到"内容不存在"，
     *       <b>会以为平台在偷偷删东西</b></li>
     *   <li>一律回 {@code 20002} → 随便一个乱填的 ID 都回"内容已删除"，
     *       <b>等于确认了一个不存在的帖子"存在过"</b></li>
     * </ul>
     * 两种都不对。因此必须真的去问一次数据库"这一行在不在"。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePost(Long postId) {
        Long userId = UserContext.requireUserId();

        // ---- 1. 物理存在性（绕过逻辑删除过滤）----
        if (postMapper.existsIgnoringLogicDelete(postId) == 0) {
            // 10004：这个 ID 从来没存在过（区别于"存在但已删除"）
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在");
        }

        // ---- 2. 状态校验（此刻的 selectById 能查到，说明 deleted_at 为 NULL）----
        Post post = postMapper.selectById(postId);
        if (post == null) {
            // 走到这里说明：物理存在，但 @TableLogic 过滤掉了它 → 已软删除
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已删除");
        }
        if (post.getDestroyedAt() != null
                || PostStatus.DESTROYED.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已销毁，无法删除");
        }

        // ---- 3. 归属校验（横向越权防护，NFR-S-004）----
        Long ownerId = authService.ownerIdOfPost(postId);
        if (ownerId == null || !ownerId.equals(userId)) {
            log.warn("⭐ 越权删除尝试：操作者 userId={}, 帖子 postId={}", userId, postId);
            throw new BizException(ErrorCode.FORBIDDEN, "只能删除自己发布的树洞");
        }

        // ---- 4. 软删除帖子 ----
        //    ⭐ 用自定义 SQL 而不是 deleteById：后者只改 deleted_at，
        //       会让 status 列仍写 'published' —— 同一行里两个字段互相矛盾
        int rows = postMapper.softDeleteById(postId);
        if (rows == 0) {
            // 并发下另一个请求已先删掉了（幂等护栏 deleted_at IS NULL 生效）。
            // 此时不再级联，直接按"已删除"返回 —— 结果与用户期望一致，不报错。
            log.info("帖子已被并发删除，本次不做级联：postId={}", postId);
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已删除");
        }

        // ---- 5. 级联隐藏评论（保留记录供审核追溯）----
        int hiddenComments = commentMapper.softDeleteByPostId(postId);

        // ---- 6. 释放图片 ----
        releaseImages(postId);

        log.info("删除帖子成功：postId={}, userId={}, 同时隐藏评论 {} 条",
                postId, userId, hiddenComments);
    }

    /**
     * 释放帖子的图片：删掉 {@code post_image} 行，并把 {@code upload_record.referenced} 改回 0。
     *
     * <p><b>⭐⭐ 为什么删除帖子要处理图片，而不是留着不管</b>：
     * 图片是<b>磁盘上的真实文件</b>，而 TTL 销毁的设计要求正文与图片<b>物理删除</b>。
     * 若删除帖子时不释放图片的 {@code referenced}：
     * <ol>
     *   <li>孤儿清理任务会认为这些图"仍在使用"，<b>永远不回收它们</b> ——
     *       磁盘占用只增不减</li>
     *   <li>这些图仍能通过 {@code /uploads/**} 静态路径被直接访问 ——
     *       <b>帖子删了，图还挂在公网上</b></li>
     * </ol>
     * 第 2 点尤其要紧：用户删帖的动机常常就是"不想让这张图继续存在"。
     *
     * <p><b>⚠️ 为什么删 {@code post_image} 行而不只是改 {@code referenced}</b>：
     * {@code post_image} 记录的是"这个帖子用哪几张图"。帖子已删除，
     * 这些关联行不再有任何用途；留着它们反而会让孤儿清理任务
     * （它以"是否被 {@code post_image} 引用"为准）永远认为图在用。
     *
     * <p><b>⚠️ 只删数据库行与标记，不在这里删磁盘文件</b>：
     * 磁盘删除交给孤儿清理任务（它有重试、有日志、且不会影响事务）。
     * 在事务里做 IO 是反模式 —— 事务回滚了但文件已经删了，就再也回不来。
     * <b>先让数据库反映事实，再由异步任务回收物理资源。</b>
     */
    private void releaseImages(Long postId) {
        List<PostImage> images = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>().eq(PostImage::getPostId, postId));
        if (images.isEmpty()) {
            return;
        }
        List<String> urls = new ArrayList<>(images.size());
        for (PostImage img : images) {
            urls.add(img.getUrl());
        }

        postImageMapper.delete(new LambdaQueryWrapper<PostImage>().eq(PostImage::getPostId, postId));
        uploadRecordMapper.update(null, new LambdaUpdateWrapper<UploadRecord>()
                .in(UploadRecord::getUrl, urls)
                .set(UploadRecord::getReferenced, 0));

        log.debug("已释放帖子图片：postId={}, 共 {} 张（磁盘文件由孤儿清理任务回收）",
                postId, urls.size());
    }

    // ==================================================================================
    //  参数校验
    // ==================================================================================

    /**
     * 校验 TTL 档位。
     *
     * <p><b>⚠️ 为什么必须限制为固定档位，而不是"任意秒数都行"</b>：
     * 若允许任意值，用户可以传 {@code ttl=1} —— 内容入库 1 秒后就被销毁，
     * 但<b>审核队列里还留着它的任务</b>。审核员点开时内容已经不在了，
     * 只能看到一条"内容已销毁"的任务，治理机制被打乱。
     *
     * <p><b>⚠️ {@code ttl ≤ 24 小时} 的"二次确认"由前端负责</b>（BR-013）——
     * 服务端不拦截，因为那是"提醒"而非"限制"。
     * 服务端只校验"是否是允许的档位"。
     */
    private int validateTtl(Integer ttl) {
        if (ttl == null) {
            return DEFAULT_TTL;
        }
        if (!ALLOWED_TTL.contains(ttl)) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "销毁时长只支持 1 小时 / 6 小时 / 24 小时 / 7 天 / 永久");
        }
        return ttl;
    }

    /**
     * 归一化图片列表：去空、去重、限数量。
     *
     * <p><b>⭐ 为什么要去重</b>：同一张图在帖子中出现两次没有意义，
     * 而且会让 {@code post_image} 出现两条相同 {@code url} 的记录 ——
     * 将来做孤儿清理时，"这张图被引用了几次"就说不清了。
     * 用 {@link LinkedHashSet} <b>保持用户选择的顺序</b>（那是他要的展示顺序）。
     */
    private List<String> normalizeImages(List<String> images) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String url : images) {
            if (url != null && !url.isBlank()) {
                unique.add(url.trim());
            }
        }
        if (unique.size() > MAX_IMAGES) {
            throw new BizException(ErrorCode.PARAM_ERROR, "最多只能上传 " + MAX_IMAGES + " 张图片");
        }
        return new ArrayList<>(unique);
    }

    /**
     * 情绪标签归一化：非法值回落到 {@code none}。
     *
     * <p><b>⭐ 为什么不报错</b>：情绪标签是**可选的辅助信息**（用于首页筛选与 AI 回复语气），
     * 为它让整次发帖失败，代价与收益完全不对等。
     * 且枚举值将来可能增删，前端缓存了旧版本时会传过期的值 ——
     * 那时报错会让用户完全摸不着头脑。
     */
    private String normalizeEmotionTag(String tag) {
        if (tag == null || tag.isBlank()) {
            return EmotionTag.NONE.getCode();
        }
        EmotionTag e = EmotionTag.fromCode(tag.trim());
        return e == null ? EmotionTag.NONE.getCode() : e.getCode();
    }

    // ==================================================================================
    //  频率限制
    // ==================================================================================

    /**
     * 双窗口频率限制：{@code 10 帖/小时} 与 {@code 30 帖/天}。
     *
     * <p><b>⭐ 为什么需要两个窗口</b>：只有小时限制时，用户可以"每小时发 10 帖"持续刷屏；
     * 只有天限制时，用户能在一分钟内把 30 帖全发完。
     * <b>两个窗口分别覆盖"长期刷屏"与"短时爆发"两种滥用模式。</b>
     *
     * <p><b>⭐ 按 userId 而不是 IP</b>：校园网出口 IP 共享，
     * 按 IP 限流会让"一个人刷屏，整栋宿舍楼都发不了帖"。
     *
     * <p><b>Redis 不可用时降级放行</b>：发帖是核心链路，
     * 不能因为限流组件故障而让用户发不出帖 —— 内容安全由敏感词检测兜底。
     */
    private void checkRateLimit(Long userId) {
        long hourUsed = cacheUtil.increment(CacheKeys.ratePost(userId), Duration.ofHours(1));
        if (hourUsed == -1) {
            log.warn("[降级] 发帖限流不可用（Redis 异常），本次放行：userId={}", userId);
            return;
        }
        if (hourUsed > POST_LIMIT_PER_HOUR) {
            throw new BizException(ErrorCode.RATE_LIMITED, "发帖太频繁了，请稍后再试");
        }
        long dayUsed = cacheUtil.increment(CacheKeys.ratePostDay(userId), Duration.ofDays(1));
        if (dayUsed != -1 && dayUsed > POST_LIMIT_PER_DAY) {
            throw new BizException(ErrorCode.RATE_LIMITED, "今天发帖已达上限，明天再来吧");
        }
    }

    // ==================================================================================
    //  匿名身份
    // ==================================================================================

    /**
     * 解析要使用的匿名身份。
     *
     * <p><b>⭐ 两种来源，都必须校验归属</b>：
     * <ol>
     *   <li>前端回传了 {@code anonymousIdentityId}（用户在发布页预览过身份）：
     *       <b>必须校验该身份属于当前用户</b> ——
     *       否则用户可以传别人的身份 ID，把内容算到别人头上</li>
     *   <li>未回传：生成并落库一个新身份</li>
     * </ol>
     *
     * <p><b>⚠️ 为什么不能直接用回传的 ID 而不校验</b>：
     * 身份 ID 是连续整数，猜中的成本极低。
     * 不校验就等于开放了一个"替他人发帖"的接口。
     */
    private IdentityView resolveIdentity(Long providedId, Long userId) {
        if (providedId == null) {
            // 未提供 → 生成并落库新身份（贴抛）
            return authService.createIdentityForNewPost(userId);
        }

        AnonymousIdentity existing = anonymousIdentityMapper.selectById(providedId);
        if (existing == null || !userId.equals(existing.getUserId())) {
            log.warn("⭐ 发帖引用了不属于当前用户的匿名身份，已拒绝：userId={}, identityId={}",
                    userId, providedId);
            throw new BizException(ErrorCode.FORBIDDEN, "匿名身份无效，请重新预览后再发布");
        }
        // ⭐ 该身份必须尚未绑定帖子 —— 已绑定的说明它属于别的帖子，
        //    复用它会让两个帖子共享同一身份，破坏"贴抛"语义
        if (existing.getPostId() != null) {
            log.warn("⭐ 发帖引用了已绑定其它帖子的匿名身份，已拒绝："
                            + "userId={}, identityId={}, 已绑 postId={}",
                    userId, providedId, existing.getPostId());
            throw new BizException(ErrorCode.FORBIDDEN, "匿名身份无效，请重新预览后再发布");
        }
        return IdentityView.from(existing);
    }

    /**
     * 回填匿名身份绑定的帖子 ID。
     *
     * <p><b>⚠️ 这一步不能省</b>：若不回填，{@code anonymous_identity.post_id} 始终为 null，
     * 后果有两个：
     * <ol>
     *   <li><b>"我的树洞"查不到这条帖子</b> —— 3.1.6 列表与 3.1.4 计数都按
     *       {@code post_id IS NOT NULL} 过滤身份，该帖会被漏掉</li>
     *   <li><b>同一用户再次发帖会重复建身份</b> —— 因为查不到"该帖已有身份"</li>
     * </ol>
     */
    private void updateIdentityPostId(Long identityId, Long postId) {
        anonymousIdentityMapper.update(null, new LambdaUpdateWrapper<AnonymousIdentity>()
                .eq(AnonymousIdentity::getId, identityId)
                .set(AnonymousIdentity::getPostId, postId));
    }

    // ==================================================================================
    //  图片
    // ==================================================================================

    /**
     * 插入帖子图片，并做<b>归属校验</b>与元数据补全。
     *
     * <p><b>⭐⭐ 三个关键点</b>：
     * <ol>
     *   <li><b>归属校验</b>：每个 url 必须在 {@code upload_record} 中存在
     *       <b>且属于当前用户</b>。否则任何人都能用别人上传的图片路径发帖 ——
     *       那不仅能盗用图片，还可能把他人无意上传的私密照片挂到公开帖子里</li>
     *   <li><b>元数据从 {@code upload_record} 取</b>：3.4.1 的 {@code images} 只有 url，
     *       而 {@code post_image} 需要 {@code thumb_url} / {@code size_bytes} /
     *       {@code mime_type} —— 这些只有上传时记录过</li>
     *   <li><b>回写 {@code referenced=1}</b>：供孤儿文件清理辨认"这张图已被使用"</li>
     * </ol>
     *
     * <p><b>⭐ 为什么一次查完再校验（而不是循环里逐个查）</b>：
     * 9 张图逐个查就是 9 次数据库往返。先 {@code IN (...)} 一次取回，
     * 再在内存里比对 —— 这是列表类操作的通用做法（避免 N+1）。
     */
    private void insertImages(Long postId, List<String> urls, Long userId) {
        if (urls.isEmpty()) {
            return;
        }

        List<UploadRecord> records = uploadRecordMapper.selectList(
                new LambdaQueryWrapper<UploadRecord>().in(UploadRecord::getUrl, urls));
        Map<String, UploadRecord> byUrl = new HashMap<>();
        for (UploadRecord r : records) {
            byUrl.put(r.getUrl(), r);
        }

        int order = 0;
        for (String url : urls) {
            UploadRecord record = byUrl.get(url);
            if (record == null) {
                // 20005：引用了未上传成功（或已被清理）的图片路径
                log.warn("⭐ 发帖引用了不存在的图片路径：userId={}, url={}", userId, url);
                throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED,
                        "有图片未上传成功，请重新上传后再发布");
            }
            if (!userId.equals(record.getUserId())) {
                // ⭐⭐ 归属校验：这是"盗用他人图片"的唯一防线
                log.warn("⭐⭐ 发帖引用了不属于当前用户的图片，已拒绝："
                                + "userId={}, 图片归属={}, url={}",
                        userId, record.getUserId(), url);
                throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED,
                        "有图片不属于当前账号，请重新上传后再发布");
            }

            PostImage img = new PostImage();
            img.setPostId(postId);
            img.setUrl(record.getUrl());
            img.setThumbUrl(record.getThumbUrl());
            img.setSizeBytes(record.getSizeBytes() == null ? null : record.getSizeBytes().intValue());
            img.setMimeType(record.getMimeType());
            // 本项目恒为 true：上传阶段剥离失败会被拒绝，能落到 upload_record 的一定已剥离
            img.setExifStripped(record.getExifStripped() != null && record.getExifStripped() == 1);
            img.setSortOrder(order++);
            postImageMapper.insert(img);

            uploadRecordMapper.update(null, new LambdaUpdateWrapper<UploadRecord>()
                    .eq(UploadRecord::getId, record.getId())
                    .set(UploadRecord::getReferenced, 1));
        }
    }

    // ==================================================================================
    //  审核任务
    // ==================================================================================

    /**
     * 创建审核任务（{@code intercept} 档）。
     *
     * <p><b>⭐ 为什么 {@code intercept} 要建审核任务，而不是"直接发出去靠人举报"</b>：
     * 命中拦截级词条说明内容有明确风险，等用户举报是被动的。
     * 转待审能在内容可见之前拦下来 ——
     * <b>这是"先审后发"，与"先发后审"的风险完全不同。</b>
     */
    private void createAuditTask(Long postId, WordCheckResult checkResult) {
        AuditTask task = new AuditTask();
        task.setTargetType("post");
        task.setTargetId(postId);
        task.setSource(AuditSource.WORD.getCode());
        // ⚠️ 本项目的 audit_task.status 没有独立枚举类（取值 pending/processing/done），
        //    与《数据库设计.md》第三节一致。用字面量而不是新造一个枚举 ——
        //    造枚举会让"数据库已有历史值"与"枚举定义"两处需要同步维护。
        task.setStatus("pending");
        // 机器分：敏感词引擎不给概率分（命中即为确定的规则匹配）。
        // 统一记 1.00，与 AI 的 0-1 分处于同一量纲，便于审核队列按分数排序
        task.setMachineScore(new BigDecimal("1.00"));
        task.setPriority(priorityOf(checkResult));
        task.setDeadlineAt(LocalDateTime.now().plusHours(24));
        task.setCreatedAt(LocalDateTime.now());
        auditTaskMapper.insert(task);

        log.info("已创建审核任务：postId={}, priority={}", postId, task.getPriority());
    }

    /**
     * 由命中的词条分类决定审核优先级。
     *
     * <p><b>⭐⭐ 自伤类最高优先级</b>：{@code self_harm} 涉及人身安全，
     * 必须排在所有内容之前 —— 这是本项目做"情绪树洞"的责任底线。
     * <b>一条"不想活了"的内容晚看两小时，可能与早看两小时是完全不同的结果。</b>
     */
    private String priorityOf(WordCheckResult checkResult) {
        boolean selfHarm = checkResult.getMatches().stream()
                .anyMatch(m -> "self_harm".equals(m.category()));
        if (selfHarm) {
            return AuditPriority.URGENT.getCode();
        }
        boolean politicsOrPorn = checkResult.getMatches().stream()
                .anyMatch(m -> "politics".equals(m.category()) || "porn".equals(m.category()));
        return politicsOrPorn ? AuditPriority.HIGH.getCode() : AuditPriority.MEDIUM.getCode();
    }

    /** 禁言提示带上解禁时间（只给原因不给期限，用户会反复回来试） */
    private String buildMutedMessage(User user) {
        if (user.getBanUntil() == null) {
            return "你的账号已被禁言，暂时无法发布内容";
        }
        return "你的账号已被禁言，将于 " + user.getBanUntil() + " 解除";
    }
}
