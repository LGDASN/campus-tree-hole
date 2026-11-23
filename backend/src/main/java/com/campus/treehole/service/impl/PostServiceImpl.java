package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.request.PostCreateRequest;
import com.campus.treehole.dto.request.PostUpdateRequest;
import com.campus.treehole.dto.response.AiReplyVO;
import com.campus.treehole.dto.response.PostInteractionResponse;
import org.springframework.dao.DuplicateKeyException;
import com.campus.treehole.dto.response.PostDetailResponse;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.mapper.AiReplyMapper;
import com.campus.treehole.dto.response.FeedItemResponse;
import com.campus.treehole.dto.response.HotPostItemResponse;
import com.campus.treehole.dto.response.PostCreateResponse;
import com.campus.treehole.dto.response.PostUpdateResponse;
import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.LikeRecord;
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
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostImageMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UploadRecordMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.service.AuthService;
import com.campus.treehole.service.IdentityView;
import com.campus.treehole.service.PostService;
import com.campus.treehole.service.AiAuditService;
import com.campus.treehole.service.AiReplyService;
import com.campus.treehole.service.NotificationService;
import com.campus.treehole.service.WordFilterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
    private final LikeRecordMapper likeRecordMapper;
    private final AiReplyMapper aiReplyMapper;
    private final UserMapper userMapper;
    private final WordFilterService wordFilterService;
    private final AiAuditService aiAuditService;
    private final AiReplyService aiReplyService;
    private final NotificationService notificationService;
    private final com.campus.treehole.config.SystemParams params;
    private final AuthService authService;
    private final CacheUtil cacheUtil;
    /**
     * 浏览记录（"常逛的帖子"，3.1.10）。
     *
     * <p><b>⭐ 为什么由详情接口驱动记录</b>：只有"真的打开了详情"才算去过一次 ——
     * 列表滑动、搜索结果出现都不算，否则刷一遍首页就能把"常逛"榜单刷满。
     */
    private final com.campus.treehole.service.RecentPostService recentPostService;

    /** 发帖频率限制（BR-015）：10 帖/小时、30 帖/天 */
    private static final int POST_LIMIT_PER_HOUR = 10;
    private static final int POST_LIMIT_PER_DAY = 30;

    /**
     * ⭐ TTL 档位与默认值<b>不在这里写死</b>，统一读 {@code SystemParams}：
     * 管理员在参数中心增删档位后，发帖校验必须立刻跟着变 ——
     * 否则会出现"管理端删了 7 天档位，前端刷新后选不到，但直接调接口仍能提交"的不一致。
     */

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

        // ---- 4.1 ⭐ 标题单独过一遍敏感词 ----
        //    标题会出现在列表/热门区/详情顶部，**它和正文一样是公开内容**，
        //    不能因为"只是标题"就绕过检测（否则违规词写进标题即可发布）。
        String rawTitle = request.getTitle();
        WordCheckResult titleCheck = null;
        if (rawTitle != null && !rawTitle.isBlank()) {
            titleCheck = wordFilterService.check(rawTitle);
            if ("reject".equals(titleCheck.getAction())) {
                log.warn("发帖标题被拒（命中 reject 级词条）：userId={}, 命中={}",
                        userId, titleCheck.getMatches().stream()
                                .filter(m -> "reject".equals(m.action()))
                                .map(m -> m.category() + ":" + m.word())
                                .limit(3).toList());
                throw new BizException(ErrorCode.PARAM_ERROR, "标题包含违规信息，请修改后重试");
            }
            // 标题命中 intercept 也要进人工审核 —— 正文干净不代表标题干净
            if ("intercept".equals(titleCheck.getAction())) {
                needAudit = true;
            }
        }
        // replace 档：标题命中处已打码，用检测后的文本；未传标题则由正文派生
        String title = normalizeTitle(
                titleCheck != null && "replace".equals(titleCheck.getAction())
                        ? titleCheck.getText() : rawTitle,
                checkResult.getText());

        // ---- 5. 解析匿名身份 ----
        IdentityView identity = resolveIdentity(request.getAnonymousIdentityId(), userId);

        // ---- 6. 插入帖子（正文用检测处置后的文本）----
        LocalDateTime now = LocalDateTime.now();
        Post post = new Post();
        // ⭐ 学校取自用户账号，不从前端传 —— 否则用户可以传别的学校把内容投进他人的树洞
        post.setSchool(user.getSchool());
        post.setAnonymousIdentityId(identity.getId());
        // ⭐ 标题：已去掉换行/多余空格；未传时由正文前 24 字派生（保证列表永远有标题可展示）
        post.setTitle(title);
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

        // ---- 9. ⭐ 登记 AI 识别（异步，不在主链路）----
        //    ⭐⭐ 这里只是一次「登记」：auditAsync 会在**事务提交之后**才真正投递任务，
        //        因此 AI 的超时 / 失败 / 开关关闭都不会影响本次发帖的返回时间。
        //    ⚠️ 用 post.getContent() 而不是 request.getContent()：入库的是**经过 replace 处置后**的文本，
        //        识别应与最终内容一致（否则管理员看到的正文与 AI 识别的不一致）。
        // ⭐ 标题也要送给 AI 识别：违规信息写进标题同样要能被发现，
        //    且"标题 + 正文"才是这条内容完整的语义
        aiAuditService.auditAsync("post", post.getId(), post.getTitle() + "\n" + post.getContent());

        // ---- 10. ⭐ 登记暖心回复（异步；命中拦截级/负面情绪且无评论时才生成）----
        //    ⚠️ 传入的是**检测动作**（不是 action 字符串里的大小写随手写）与**用户自选情绪**：
        //       触发条件在异步线程判断，这里只做登记，不查库、不调 AI。
        aiReplyService.triggerIfEligible(post.getId(), post.getContent(),
                request.getEmotionTag(), action);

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

        // ---- 5. 重跑敏感词检测（仅当改了正文）----        //    ⭐⭐ 这是本节的核心：不重跑检测就存在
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

        // ---- 5.1 标题同样重跑检测 ----
        //    原理与正文一致：不重跑就存在"先发正常标题、过审后改成违规标题"的绕过路径，
        //    而标题恰恰是列表与热门区**唯一展示**的字段。
        boolean titleChanged = request.getTitle() != null;
        String newTitle = null;
        if (titleChanged) {
            WordCheckResult titleCheck = wordFilterService.check(request.getTitle());
            String titleAction = titleCheck.getAction();
            if ("reject".equals(titleAction) || "intercept".equals(titleAction)) {
                log.warn("⭐ 编辑标题被拒（命中 {} 级词条），原内容保持不变：postId={}, userId={}",
                        titleAction, postId, userId);
                return buildRejectedResponse(post, titleAction);
            }
            newTitle = normalizeTitle(titleCheck.getText(), null);
        }

        // ---- 6. 应用修改 ----
        LocalDateTime now = LocalDateTime.now();

        if (contentChanged) {
            // ⭐ 用检测处置后的文本（replace 档命中处已打码）
            post.setContent(checkResult.getText());
        }
        if (titleChanged) {
            post.setTitle(newTitle);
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

    /**
     * 构建**四层过滤链**的公共查询条件 —— 信息流（3.4.4）与搜索（3.4.6）共用。
     *
     * <p><b>⭐⭐ 为什么必须抽成一个方法，而不是各写一套</b>（文档明确要求）：
     * "搜索结果也走四层过滤链……<b>不允许搜索单独写一套 SQL，否则两处过滤口径必然不一致</b>"。
     *
     * <p>口径不一致的后果很具体：搜索能搜到**已屏蔽 / 待审**的内容，
     * 或能搜到**别的学校**的帖子 —— 而列表里看不到。
     * 那等于开了一个绕过内容治理的后门，且<b>从界面上完全看不出来</b>。
     *
     * <p><b>⭐ 顺序不可颠倒（BR-022）</b>：
     * <pre>
     *   ① 校园围墙（school = ?）   ← 最先做，把数据范围从"全平台"缩到"本校"
     *   ② 已屏蔽用户（黑名单）      ← 当前无屏蔽表，见 applyBlockedUserFilter
     *   ③ 限流内容（状态白名单）
     *   ④ 已销毁内容
     * </pre>
     * 把围墙放第一位是<b>性能考虑</b>：先把数据量缩到本校，后续过滤代价才小。
     * 若把已销毁过滤放前面，等于在全表上先扫一遍。
     *
     * @param wall         校园围墙（学校名）
     * @param viewerUserId 当前访问者；{@code null} 表示未登录
     * @param emotionTag   情绪标签筛选；{@code null} 表示不筛选（搜索不使用此参数）
     * @return 已应用四层过滤链的查询条件
     */
    private LambdaQueryWrapper<Post> buildVisiblePostQuery(String wall, Long viewerUserId,
                                                           String emotionTag) {
        LambdaQueryWrapper<Post> wrapper = new LambdaQueryWrapper<Post>()
                // ① 校园围墙 —— 必须第一个条件（BR-022）
                .eq(Post::getSchool, wall)
                // ③ 状态白名单（白名单而非排除法，见 visibleStatuses 的说明）
                .in(Post::getStatus, visibleStatuses())
                // ④ 未销毁
                .isNull(Post::getDestroyedAt)
                // ⑤ ⭐ 未到期：TTL 到点即不可见，**不依赖定时任务**
                //    （销毁任务可能停摆或延迟；若只看 status='destroyed'，到期内容会继续露在列表里）
                .and(w -> w.isNull(Post::getDestroyAt)
                        .or().gt(Post::getDestroyAt, LocalDateTime.now()));

        // ② 已屏蔽用户（黑名单）—— 当前无屏蔽表，此处预留
        applyBlockedUserFilter(wrapper, viewerUserId);

        // 情绪标签筛选（仅当传入合法标签时）
        if (emotionTag != null) {
            wrapper.eq(Post::getEmotionTag, emotionTag);
        }

        // ⭐ self_only 的可见性必须写进同一个 WHERE（不能拆成两个查询，否则分页错乱）
        applySelfOnlyVisibility(wrapper, viewerUserId);

        return wrapper;
    }

    // ==================================================================================
    //  首页信息流 3.4.4
    // ==================================================================================

    /** 每页默认 / 最大条数（文档规定 size 默认 10、最大 20） */
    private static final int FEED_DEFAULT_SIZE = 10;
    private static final int FEED_MAX_SIZE = 20;

    /** {@code like_record.type} / {@code target_type} 的取值 */
    private static final String TYPE_LIKE = "like";
    private static final String TYPE_FAVORITE = "favorite";
    private static final String TARGET_POST = "post";

    /**
     * 首页信息流 —— {@code GET /posts}（3.4.4）。
     *
     * <p><b>⭐⭐ 四层过滤链在实现中的落点</b>：
     * <table border="1">
     *   <caption>四层过滤链</caption>
     *   <tr><th>层</th><th>含义</th><th>落点</th></tr>
     *   <tr><td>①</td><td>校园围墙</td><td>{@code eq(school)} —— <b>SQL 的第一个条件</b></td></tr>
     *   <tr><td>②</td><td>已屏蔽用户</td><td>目前无屏蔽表，见 {@link #applyBlockedUserFilter}</td></tr>
     *   <tr><td>③</td><td>限流内容</td><td>状态<b>白名单</b>（见 {@link #visibleStatuses}）</td></tr>
     *   <tr><td>④</td><td>已销毁内容</td><td>{@code destroyedAt IS NULL}</td></tr>
     * </table>
     *
     * <p><b>⭐ 为什么用游标分页而不是 {@code OFFSET}</b>：
     * 树洞是"持续有新内容插入"的信息流。{@code LIMIT 20 OFFSET 100} 在第 1 页之后
     * 每翻一页都要扫描并丢弃前面所有行；而且<b>翻页期间插入新帖会导致内容重复或漏掉</b>。
     * 游标用"上一页最后一条的 ID"定位，<b>既走主键索引又不受插入影响</b>。
     */
    @Override
    public CursorResult<FeedItemResponse> getFeed(Long viewerUserId, String school,
                                                  String emotionTag, Long cursor, Integer size) {
        // ---- 0. 参数校验 ----
        int pageSize = validateFeedSize(size);
        Long cursorId = validateFeedCursor(cursor);
        String wall = resolveSchoolWall(viewerUserId, school);
        String tag = normalizeFeedEmotionTag(emotionTag);

        // ---- 四层过滤链（与搜索共用同一套条件，见 buildVisiblePostQuery）----
        LambdaQueryWrapper<Post> wrapper = buildVisiblePostQuery(wall, viewerUserId, tag);

        // ⭐ 游标分页：用"ID 小于上一页最后一条"定位，而不是 OFFSET
        if (cursorId != null) {
            wrapper.lt(Post::getId, cursorId);
        }
        wrapper.orderByDesc(Post::getId);

        // ⭐ 多取一条用于判断 hasMore（CursorResult.of 要求传入**未截断**的完整列表）
        wrapper.last("LIMIT " + (pageSize + 1));

        List<Post> posts = postMapper.selectList(wrapper);
        if (posts.isEmpty()) {
            return CursorResult.empty();
        }

        // ⭐⭐ 防御式兜底：SQL 已用状态白名单过滤，这里再挡一次
        //    （"屏蔽后仍出现在别人列表"是最伤信任的 bug，值得多一道保证）
        posts = enforcePubliclyVisible(posts, "首页");

        // ---- 组装卡片（全部批量查询，见 assembleFeedItems）----
        List<FeedItemResponse> items = assembleFeedItems(posts, viewerUserId);

        // ⭐ 把**未截断**的列表交给 CursorResult.of，由它切片并计算 hasMore / nextCursor
        return CursorResult.of(items, pageSize, FeedItemResponse::getPostId);
    }

    /**
     * 组装信息流卡片 —— <b>本方法的核心目标是"零 N+1"</b>。
     *
     * <p><b>⭐⭐ 为什么必须批量查（而不是循环里逐条查）</b>：
     * 一页最多 20 条帖子。若逐条查关联数据：
     * <pre>
     *   20 条 × (1 次昵称 + 1 次图片 + 1 次点赞 + 1 次收藏) = 80 次额外查询
     * </pre>
     * 首页是<b>全站最热</b>的接口，这个放大倍数在并发下会直接打垮数据库。
     *
     * <p>本方法的查询次数（<b>与页大小无关</b>）：
     * <ol>
     *   <li>身份：1 次（{@code IN (identityIds)}）</li>
     *   <li>图片：1 次（{@code IN (postIds)}）</li>
     *   <li>点赞 + 收藏：<b>1 次</b>（同一张表，靠 {@code type} 区分 → 合并查询）</li>
     * </ol>
     * <b>合计 3 次</b>（加上主查询共 4 次）。
     *
     * <p><b>⭐ 点赞与收藏为什么能合并成一次查询</b>：它们同在
     * {@code like_record} 表，只靠 {@code type} 区分。一次查回两种类型再在内存里
     * 分成两个集合，比为每种类型各查一次少一次往返。
     */
    private List<FeedItemResponse> assembleFeedItems(List<Post> posts, Long viewerUserId) {
        // ---- 1. 批量取匿名身份（昵称 + 头像种子）----
        Set<Long> identityIds = new HashSet<>();
        for (Post p : posts) {
            if (p.getAnonymousIdentityId() != null) {
                identityIds.add(p.getAnonymousIdentityId());
            }
        }
        Map<Long, AnonymousIdentity> identityMap = new HashMap<>();
        if (!identityIds.isEmpty()) {
            for (AnonymousIdentity ai : anonymousIdentityMapper.selectBatchIds(identityIds)) {
                identityMap.put(ai.getId(), ai);
            }
        }

        // ---- 2. 批量取图片 ----
        List<Long> postIds = new ArrayList<>(posts.size());
        for (Post p : posts) {
            postIds.add(p.getId());
        }
        Map<Long, List<String>> imageMap = new HashMap<>();
        if (!postIds.isEmpty()) {
            List<PostImage> images = postImageMapper.selectList(
                    new LambdaQueryWrapper<PostImage>()
                            .in(PostImage::getPostId, postIds)
                            .orderByAsc(PostImage::getSortOrder));
            for (PostImage img : images) {
                imageMap.computeIfAbsent(img.getPostId(), k -> new ArrayList<>()).add(img.getUrl());
            }
        }

        // ---- 3. 批量取"我点赞/收藏了哪些"（未登录时跳过）----
        Set<Long> likedIds = new HashSet<>();
        Set<Long> favoritedIds = new HashSet<>();
        if (viewerUserId != null && !postIds.isEmpty()) {
            List<LikeRecord> records = likeRecordMapper.selectList(
                    new LambdaQueryWrapper<LikeRecord>()
                            .eq(LikeRecord::getUserId, viewerUserId)
                            .eq(LikeRecord::getTargetType, TARGET_POST)
                            .in(LikeRecord::getTargetId, postIds)
                            // ⭐ 一次查回 like 与 favorite 两种类型（少一次往返）
                            .in(LikeRecord::getType, List.of(TYPE_LIKE, TYPE_FAVORITE)));
            for (LikeRecord r : records) {
                if (TYPE_LIKE.equals(r.getType())) {
                    likedIds.add(r.getTargetId());
                } else if (TYPE_FAVORITE.equals(r.getType())) {
                    favoritedIds.add(r.getTargetId());
                }
            }
        }

        // ---- 4. 组装 ----
        List<FeedItemResponse> items = new ArrayList<>(posts.size());
        for (Post p : posts) {
            FeedItemResponse item = new FeedItemResponse();
            item.setPostId(p.getId());

            AnonymousIdentity ai = identityMap.get(p.getAnonymousIdentityId());
            if (ai != null) {
                item.setDisplayName(ai.getDisplayName());
                item.setAvatarSeed(ai.getAvatarSeed());
            }
            item.setTitle(p.getTitle());
            item.setContent(p.getContent());
            item.setImages(imageMap.getOrDefault(p.getId(), List.of()));
            item.setEmotionTag(p.getEmotionTag());
            item.setIpRegion(p.getIpRegion());
            item.setLikeCount(p.getLikeCount());
            item.setCommentCount(p.getCommentCount());
            item.setFavoriteCount(p.getFavoriteCount());
            // ⭐ 未登录时恒为 false（没有"我"的概念）
            item.setLiked(likedIds.contains(p.getId()));
            item.setFavorited(favoritedIds.contains(p.getId()));
            item.setDestroyAt(p.getDestroyAt());
            item.setCreatedAt(p.getCreatedAt());
            items.add(item);
        }
        return items;
    }

    /**
     * 信息流可见的状态白名单。
     *
     * <p><b>⭐⭐ 刻意用"白名单"而不是"排除 {@code limited}"</b>：
     * <ul>
     *   <li><b>排除法会漏</b>：{@code status != 'limited'} 只挡住 limited，
     *       却会让 {@code draft}（草稿）、{@code pending}（待审）、{@code blocked}（已屏蔽）
     *       <b>全部进入公开列表</b> —— 待审内容提前曝光是最严重的治理事故</li>
     *   <li><b>白名单安全</b>：只有明确列出的状态才可见。将来新增状态
     *       （如 {@code archived}）默认<b>不可见</b>，失败方向是"少显示"而不是"泄露"</li>
     * </ul>
     *
     * <p><b>⚠️ {@code self_only} 在名单内但另有可见性约束</b>，
     * 由 {@link #applySelfOnlyVisibility} 追加条件 ——
     * 白名单只回答"这个状态是否**可能**出现在列表里"。
     */
    private List<String> visibleStatuses() {
        return List.of(PostStatus.PUBLISHED.getCode(), PostStatus.SELF_ONLY.getCode());
    }

    /**
     * ⭐⭐ 防御式可见性过滤（首页 / 搜索共用）。
     *
     * <p>SQL 侧已用状态白名单过滤过，这里再按 {@code status} 兜一道 ——
     * <b>"被屏蔽的帖子仍出现在别人列表里"是本项目最伤信任的一类 bug</b>
     * （用户只会认为平台在糊弄他），为此多一次内存判断是划算的。
     *
     * <p>⚠️ 一旦这里真的过滤掉东西，说明 SQL 漏了 —— 记 <b>error</b> 日志让它暴露，
     * 而不是静默地"看起来正常"。
     */
    private List<Post> enforcePubliclyVisible(List<Post> posts, String scene) {
        List<Post> kept = new ArrayList<>(posts.size());
        for (Post p : posts) {
            String status = p.getStatus();
            boolean expired = p.getDestroyAt() != null
                    && p.getDestroyAt().isBefore(LocalDateTime.now());
            if (PostStatus.PUBLISHED.getCode().equals(status)
                    || PostStatus.SELF_ONLY.getCode().equals(status)) {
                if (expired) {
                    // ⭐ TTL 已到点、但定时任务还没把它改成 destroyed —— 这一条不能出现在列表里
                    log.warn("⭐ 列表兜底命中：内容已到期但状态未更新，postId={}, destroyAt={}",
                            p.getId(), p.getDestroyAt());
                    continue;
                }
                kept.add(p);
            } else {
                log.error("⭐⭐ 可见性兜底命中（SQL 层漏了过滤）：场景={}, postId={}, status={}",
                        scene, p.getId(), status);
            }
        }
        return kept;
    }

    /**
     * ② 已屏蔽用户过滤（四层过滤链第二层）。
     *
     * <p><b>⭐ 当前是空实现，这是刻意的</b>：
     * 《数据库设计.md》的 15 张表里<b>没有"用户屏蔽关系"表</b>，
     * 《需求规约书.md》也没有"屏蔽某用户"这条功能。
     * 《开发流程文档.md》的四层过滤链表里却写了这一层。
     *
     * <p>因此本方法的定位是：<b>把"这一层该在哪"固定下来</b> ——
     * 等真有屏蔽功能时只改这一个方法，而不是回头翻整个信息流查询。
     *
     * <p><b>⚠️ 若将来要做这个功能，需要先补一张表</b>
     * （如 {@code user_block(blocker_id, blocked_id)}），而不是硬塞进现有表 ——
     * 这与 {@code upload_record} 的处理方式一致。
     *
     * <p>保留参数是为了让"这一层需要知道<b>谁在看</b>"这件事显式可见 ——
     * 屏蔽是<b>单向且相对于观察者</b>的（A 屏蔽 B 只影响 A 的列表）。
     */
    private void applyBlockedUserFilter(LambdaQueryWrapper<Post> wrapper, Long viewerUserId) {
        // 当前无屏蔽表 → 不做任何过滤。
        // 有屏蔽数据后在此追加：
        //   List<Long> blockedIdentityIds = ...;              // 被我屏蔽的那些身份
        //   if (!blockedIdentityIds.isEmpty()) {
        //       wrapper.notIn(Post::getAnonymousIdentityId, blockedIdentityIds);
        //   }
        // ⚠️ 屏蔽要按"匿名身份"过滤而不是按 user_id —— 内容表里根本没有 user_id
        //    （匿名隔离），这也是这一层应当放在 SQL 而不是内存里的原因：
        //    它能直接命中 anonymous_identity_id 索引。
    }

    /**
     * {@code self_only}（仅自己可见）的可见性约束。
     *
     * <p><b>⭐⭐ 为什么必须写进 SQL 的同一个 WHERE，而不是"查两次再合并"</b>：
     * 若拆成"查 published" + "查自己的 self_only"两次查询再合并：
     * <ol>
     *   <li><b>分页会错乱</b>：两段结果各自 {@code LIMIT}，合并后不是全局有序的，
     *       游标也失去意义（下一页从哪条继续？）</li>
     *   <li><b>hasMore 与 nextCursor 都会算错</b>：它们都基于"一整段有序列表"</li>
     * </ol>
     * 用一个 {@code OR} 条件让数据库在<b>同一个有序结果集</b>上分页，这些问题都不存在。
     *
     * <p><b>⭐ 未登录时为什么直接排除 {@code self_only}</b>：
     * "仅自己可见"没有"自己"就不成立。若不排除，游客会看到别人的私密内容 ——
     * 这是最严重的一类泄露。
     *
     * <p><b>⭐ 已登录时如何表达"属于我"</b>：内容表没有 {@code user_id}（匿名隔离），
     * 只能通过身份反查。用<b>子查询</b>而不是"先查身份再拼 IN 列表"：
     * 身份数量与用户发帖数同阶，拼进 SQL 会很长；而子查询能命中 {@code idx_user} 索引。
     *
     * <p><b>⚠️ 这个子查询只用于"过滤掉不可见内容"，不返回任何用户信息</b> ——
     * 它不构成《项目结构文档.md》第四章第 5 条说的"身份反查入口"
     * （那条管的是"把内容反查成作者"）。这里的查询方向是反的：
     * 从"我"出发找"我的内容"，结果里没有任何作者信息。
     */
    private void applySelfOnlyVisibility(LambdaQueryWrapper<Post> wrapper, Long viewerUserId) {
        if (viewerUserId == null) {
            // 未登录：只见 published（排除 self_only）
            wrapper.eq(Post::getStatus, PostStatus.PUBLISHED.getCode());
            return;
        }
        String selfOnly = PostStatus.SELF_ONLY.getCode();
        String published = PostStatus.PUBLISHED.getCode();
        // published ∪ (self_only ∩ 我的)
        wrapper.and(w -> w
                .eq(Post::getStatus, published)
                .or(o -> o
                        .eq(Post::getStatus, selfOnly)
                        .inSql(Post::getAnonymousIdentityId,
                                "SELECT id FROM anonymous_identity WHERE user_id = " + viewerUserId)));
    }

    /**
     * 解析校园围墙（四层过滤链第一层）。
     *
     * <p><b>⭐ 登录用户的学校取自**账号**而不是请求参数</b>：
     * 否则用户可以传任意学校，把内容墙当成"全平台浏览"来用 ——
     * 校园围墙是<b>权限模型的一部分</b>，不是普通筛选条件。
     *
     * <p><b>⚠️ 未登录时必须显式传 {@code school}</b>：
     * 游客没有账号，无从推断学校。要求显式传参是<b>有意的摩擦</b> ——
     * 它让"跨校浏览"成为一次自觉的选择，而不是默认行为。
     *
     * <p><b>⚠️ 已登录时若传了与账号不同的 school，以账号为准并记 warn</b>：
     * 静默忽略会让前端以为筛选生效了（"我明明传了另一个学校，怎么还是本校内容"）。
     */
    private String resolveSchoolWall(Long viewerUserId, String school) {
        if (viewerUserId != null) {
            User user = userMapper.selectById(viewerUserId);
            if (user == null) {
                // 账号在别处被注销的边界情形：退回要求显式传 school，
                // 而不是放宽围墙（宁可不返回内容，也不能突破围墙）
                if (school == null || school.isBlank()) {
                    throw new BizException(ErrorCode.PARAM_ERROR, "账号状态异常，请重新登录");
                }
                return school.trim();
            }
            if (school != null && !school.isBlank() && !school.trim().equals(user.getSchool())) {
                log.warn("⭐ 信息流请求的 school 与账号所属学校不一致，已按账号为准："
                                + "userId={}, 请求={}, 账号={}",
                        viewerUserId, school.trim(), user.getSchool());
            }
            return user.getSchool();
        }

        if (school == null || school.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "未登录时需指定学校");
        }
        return school.trim();
    }

    /** 校验并归一化分页大小（默认 10、最大 20） */
    private int validateFeedSize(Integer size) {
        if (size == null) {
            return FEED_DEFAULT_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > FEED_MAX_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + FEED_MAX_SIZE);
        }
        return size;
    }

    /** 校验游标（必须是正整数；{@code null} 表示首页） */
    private Long validateFeedCursor(Long cursor) {
        if (cursor == null) {
            return null;
        }
        if (cursor <= 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "cursor 必须为正整数");
        }
        return cursor;
    }

    // ==================================================================================
    //  标题规范化（3.4.1）
    // ==================================================================================

    /** 标题上限（与 {@code post.title} 的 VARCHAR(60) 一致） */
    private static final int TITLE_MAX_LENGTH = 60;

    /** 未传标题时从正文派生的长度（够看清意图，又不至于把正文抄一遍） */
    private static final int TITLE_DERIVED_LENGTH = 24;

    /**
     * 规范化标题：压掉换行/连续空白，超长截断；**没传标题时由正文派生**。
     *
     * <p><b>⭐⭐ 为什么要允许"没传标题"</b>：
     * <ul>
     *   <li>老数据（本字段是后加的）与第三方调用只传正文时不该直接失败；</li>
     *   <li>但**列表/热门区必须始终有标题可展示** —— 否则会出现"一条没有标题的帖子"，
     *       排版塌陷。派生规则保证"永远有值"。</li>
     * </ul>
     * 前端仍然强制用户填标题（1-60 字）：作者自己提炼的标题 > 系统截一段正文。
     */
    private String normalizeTitle(String title, String content) {
        String t = title == null ? "" : title.replaceAll("\\s+", " ").trim();
        if (!t.isEmpty()) {
            return t.length() <= TITLE_MAX_LENGTH
                    ? t : t.substring(0, TITLE_MAX_LENGTH);
        }
        String c = content == null ? "" : content.replaceAll("\\s+", " ").trim();
        if (c.isEmpty()) {
            // 正文已被 @NotBlank 保证非空，这里只是防御
            return "无标题";
        }
        return c.length() <= TITLE_DERIVED_LENGTH
                ? c : c.substring(0, TITLE_DERIVED_LENGTH) + "…";
    }

    // ==================================================================================
    //  首页右栏：热门帖子 3.4.7 / 热门话题 3.4.8
    // ==================================================================================
    /** 热门的统计时间窗（天）：不加窗口，右栏会被历史老帖永久占据 */
    private static final int HOT_WINDOW_DAYS = 7;

    /** 右栏默认条数 */
    private static final int DEFAULT_RAIL_SIZE = 5;
    private static final int MAX_RAIL_SIZE = 20;

    /** 右栏摘要长度（比正文窄，30 字够判断要不要点） */
    private static final int RAIL_SNIPPET_LENGTH = 30;

    @Override
    public List<HotPostItemResponse> listHotPosts(Long viewerUserId, String school, Integer size) {
        String wall = resolveSchoolWall(viewerUserId, school);
        int limit = normalizeRailSize(size, DEFAULT_RAIL_SIZE);

        // ⭐ 与首页列表共用 buildVisiblePostQuery：围墙 + 状态白名单 + 未销毁
        LambdaQueryWrapper<Post> wrapper = buildVisiblePostQuery(wall, viewerUserId, null);
        wrapper.ge(Post::getCreatedAt, LocalDateTime.now().minusDays(HOT_WINDOW_DAYS));
        // ⚠️ 加权排序只能用显式 SQL 片段：条件构造器写不出带运算的 ORDER BY
        wrapper.last("ORDER BY (like_count * 3 + comment_count * 2 + favorite_count) DESC, "
                + "id DESC LIMIT " + limit);

        List<Post> posts = enforcePubliclyVisible(postMapper.selectList(wrapper), "热门");
        if (posts.isEmpty()) {
            return List.of();
        }

        Map<Long, String> nameByIdentity = loadRailDisplayNames(posts);
        List<HotPostItemResponse> result = new ArrayList<>(posts.size());
        for (Post p : posts) {
            HotPostItemResponse item = new HotPostItemResponse();
            item.setPostId(p.getId());
            item.setDisplayName(nameByIdentity.get(p.getAnonymousIdentityId()));
            item.setTitle(p.getTitle());
            item.setContentSnippet(railSnippet(p.getContent()));
            item.setLikeCount(p.getLikeCount());
            item.setCommentCount(p.getCommentCount());
            result.add(item);
        }
        return result;
    }


    /** 右栏批量取昵称（只 select display_name 一列，不读 user_id） */
    private Map<Long, String> loadRailDisplayNames(List<Post> posts) {
        Set<Long> identityIds = new java.util.HashSet<>();
        for (Post p : posts) {
            if (p.getAnonymousIdentityId() != null) {
                identityIds.add(p.getAnonymousIdentityId());
            }
        }
        if (identityIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> map = new HashMap<>();
        for (AnonymousIdentity ai : anonymousIdentityMapper.selectList(
                new LambdaQueryWrapper<AnonymousIdentity>()
                        .select(AnonymousIdentity::getId, AnonymousIdentity::getDisplayName)
                        .in(AnonymousIdentity::getId, identityIds))) {
            map.put(ai.getId(), ai.getDisplayName());
        }
        return map;
    }

    private int normalizeRailSize(Integer size, int defaultSize) {
        if (size == null || size <= 0) {
            return defaultSize;
        }
        return Math.min(size, MAX_RAIL_SIZE);
    }

    private String railSnippet(String content) {
        if (content == null) {
            return "";
        }
        String s = content.replaceAll("\\s+", " ").trim();
        return s.length() <= RAIL_SNIPPET_LENGTH ? s : s.substring(0, RAIL_SNIPPET_LENGTH) + "…";
    }

    /**
     * 归一化情绪标签筛选值。
     *
     * <p><b>⭐ 非法标签返回 {@code null}（= 不筛选）而不是报错</b>：
     * 与发帖时"非法 emotionTag 回落为 none"一致 ——
     * 筛选条件是<b>可选的浏览偏好</b>，为一个拼错的标签让整个首页报错，
     * 代价（用户打不开首页）远大于收益。
     */
    private String normalizeFeedEmotionTag(String emotionTag) {
        if (emotionTag == null || emotionTag.isBlank()) {
            return null;        }
        EmotionTag e = EmotionTag.fromCode(emotionTag.trim());
        return e == null ? null : e.getCode();
    }

    // ==================================================================================
    //  关键词搜索 3.4.6
    // ==================================================================================

    /** 关键词长度上限（文档规定 1-32 字） */
    private static final int SEARCH_KEYWORD_MAX = 32;

    /** 搜索限流：30 次/分钟（FR-SEARCH-004） */
    private static final int SEARCH_LIMIT_PER_MINUTE = 30;

    /**
     * MySQL ngram 分词器的词长（{@code ngram_token_size}），默认 2。
     *
     * <p><b>⭐ 它的唯一用途：判断"关键词是否短到无法被索引匹配"</b>。
     * ngram 按该长度切词，<b>短于它的查询词不在索引里</b>，
     * 用 {@code MATCH} 查必然返回 0 条 —— 此时应自动降级 {@code LIKE}。
     *
     * <p><b>⚠️ 为什么做成可配置而不是写死 2</b>：
     * {@code ngram_token_size} 是**服务端全局变量**，改了需要重建索引。
     * 若把它写死而运维改了数据库配置，代码里的判断就会与实际不符 ——
     * 表现为"<b>本可以走索引的词降级成了 LIKE</b>"（性能问题，难发现）
     * 或"<b>本该降级的词走了索引而返回空</b>"（功能问题）。
     *
     * <p><b>⭐ 为什么不去实时读数据库变量</b>：
     * 那需要在每次搜索时多一次查询（或引入启动时探测 + 失败处理），
     * 而收益只是一个"配置改了但代码没跟上"的边缘情形。
     * 文档对搜索的态度是明确允许降级、<b>不为此卡进度</b> ——
     * 因此这里取工程上最划算的做法：<b>可配置 + 合理默认值 + 注释说明</b>。
     * 若你的 MySQL 改了 {@code ngram_token_size}，改 {@code application.yml} 的
     * {@code treehole.search.ngram-token-size} 即可，不必动代码。
     */
    @Value("${treehole.search.ngram-token-size:2}")
    private int ngramTokenSize;

    /**
     * 关键词搜索 —— {@code GET /posts/search}（3.4.6）。
     *
     * <p><b>⭐⭐ 走的是与信息流**完全相同**的四层过滤链</b>（见 {@link #buildVisiblePostQuery}）：
     * 文档明确要求"不允许搜索单独写一套 SQL，否则两处过滤口径必然不一致"。
     * 口径不一致的后果很具体 —— 搜索能搜到**已屏蔽 / 待审 / 别校**的内容，
     * 而列表里看不到，<b>等于开了一个绕过内容治理的后门，且从界面上完全看不出来</b>。
     *
     * <p><b>⭐⭐ 全文索引 vs LIKE：按关键词长度自动选择（本项目的关键实现决策）</b>
     *
     * <p>本项目<b>实测</b>了 ngram 全文索引在中文上的实际行为（{@code ngram_token_size = 2}）：
     * <table border="1">
     *   <caption>实测结果</caption>
     *   <tr><th>关键词</th><th>FULLTEXT 命中</th><th>LIKE 命中</th></tr>
     *   <tr><td>{@code 期}（1 字）</td><td><b>0</b> ❌</td><td>1</td></tr>
     *   <tr><td>{@code 累}（1 字）</td><td><b>0</b> ❌</td><td>1</td></tr>
     *   <tr><td>{@code 期末}（2 字）</td><td>1 ✅</td><td>1</td></tr>
     *   <tr><td>{@code 好累}（2 字）</td><td>1 ✅</td><td>1</td></tr>
     * </table>
     *
     * <p><b>⚠️ 单字搜索会返回 0 条</b>：ngram 分词器按 {@code ngram_token_size}（本项目为 2）
     * 切词，<b>长度小于该值的查询词根本不在索引里</b>，因此永远匹配不到。
     * 而文档规定关键词是 <b>1-32 字</b> —— 用户搜"累"得到空结果，
     * 会以为功能坏了（而它其实"正确地"执行了一个永远匹配不到的查询）。
     *
     * <p><b>本项目的解法：按关键词长度自动选择查询方式</b>
     * <ul>
     *   <li>长度 ≥ {@code ngram_token_size} → 走 {@code MATCH ... AGAINST}（走索引，快）</li>
     *   <li>长度 &lt; {@code ngram_token_size} → 自动降级 {@code LIKE '%词%'}</b>（能出结果，稍慢）</li>
     * </ul>
     * <b>这与文档"调试不顺直接降级 LIKE，不为此卡进度"的精神一致</b> ——
     * 只不过我们把它做成了"按需自动降级"，用户无感知：
     * <b>常用词（2 字以上）走索引，边界情况（单字）仍能出结果。</b>
     *
     * <p><b>⭐ 为什么用 {@code BOOLEAN MODE} 而不是默认的 {@code NATURAL LANGUAGE MODE}</b>：
     * 自然语言模式会给结果算相关性分数并**过滤掉出现在 50% 以上行里的词** ——
     * 那个规则在<b>小数据量</b>下是灾难（全站只有 5 条帖子时，一个常见的词会被判定为
     * "出现在超过 50% 的行里"从而返回空结果）。本项目是校内小规模部署，
     * 恰好最容易踩这个坑。BOOLEAN MODE 没有这条规则，行为可预期。
     *
     * <p><b>⭐ 限流是必要的</b>（30 次/分钟）：搜索是最容易被脚本批量抓取的接口
     * （{@code keyword} 枚举 + 翻页）。<b>不限制的话，整个内容库可以被"用字典跑一遍"拖走。</b>
     */
    @Override
    public CursorResult<FeedItemResponse> searchPosts(Long viewerUserId, String school,
                                                      String keyword, Long cursor, Integer size) {
        // ---- 1. 参数校验 ----
        String kw = validateSearchKeyword(keyword);
        int pageSize = validateFeedSize(size);
        Long cursorId = validateFeedCursor(cursor);
        String wall = resolveSchoolWall(viewerUserId, school);

        // ---- 2. 限流（按 viewerUserId；游客按 IP 无法可靠识别，因此未登录不限流但受全局防护）----
        checkSearchRateLimit(viewerUserId);

        // ---- 3. 四层过滤链（与信息流共用，口径绝对一致）----
        LambdaQueryWrapper<Post> wrapper = buildVisiblePostQuery(wall, viewerUserId, null);

        // ---- 4. 关键词条件：按长度自动选择 FULLTEXT 或 LIKE ----
        boolean useFulltext = kw.length() >= ngramTokenSize;
        if (useFulltext) {
            // ⚠️ 关键词必须转义单引号 —— 否则用户输入 a'b 会破坏 SQL 语法
            String escaped = kw.replace("'", "''");
            wrapper.apply("MATCH(content) AGAINST('" + escaped + "' IN BOOLEAN MODE)");
        } else {
            // 单字：走 LIKE（ngram 索引里没有长度 1 的词，用 FULLTEXT 必然 0 条）
            wrapper.like(Post::getContent, kw);
        }

        // ---- 5. 游标分页（与信息流同一套）----
        if (cursorId != null) {
            wrapper.lt(Post::getId, cursorId);
        }
        wrapper.orderByDesc(Post::getId);
        wrapper.last("LIMIT " + (pageSize + 1));

        List<Post> posts = postMapper.selectList(wrapper);
        if (posts.isEmpty()) {
            log.debug("搜索无结果：keyword={}, 学校={}, 方式={}", kw, wall,
                    useFulltext ? "FULLTEXT" : "LIKE(单字降级)");
            return CursorResult.empty();
        }

        // ⭐⭐ 与首页同一道兜底过滤
        posts = enforcePubliclyVisible(posts, "搜索");

        // ---- 6. 组装卡片（复用信息流的批量查询，零 N+1）----
        List<FeedItemResponse> items = assembleFeedItems(posts, viewerUserId);
        log.debug("搜索命中：keyword={}, 学校={}, 方式={}, 返回 {} 条",
                kw, wall, useFulltext ? "FULLTEXT" : "LIKE(单字降级)", items.size());

        return CursorResult.of(items, pageSize, FeedItemResponse::getPostId);
    }

    /**
     * 校验搜索关键词。
     *
     * <p><b>⚠️ 长度按**字符数**判断，不是字节数</b>：
     * "期末"是 2 个字符、6 个字节。文档写的是"1-32 字"，
     * 因此用 {@code String.length()}（UTF-16 码元数，对中文等价于字符数）。
     * 若用字节数判断，中文关键词的可输入长度会被压缩到 10 个字左右。
     */
    private String validateSearchKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请输入搜索关键词");
        }
        String kw = keyword.trim();
        if (kw.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请输入搜索关键词");
        }
        if (kw.length() > SEARCH_KEYWORD_MAX) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "关键词不能超过 " + SEARCH_KEYWORD_MAX + " 个字");
        }
        return kw;
    }

    /**
     * 搜索限流（30 次/分钟）。
     *
     * <p><b>⭐ 只有登录用户才限流</b>：限流键需要稳定的身份标识。
     * 游客没有 userId，按 IP 限流在校园网环境下会误伤
     * （整栋宿舍楼共享出口 IP）—— 那会让"一个人刷搜索，全楼用不了"。
     * <b>游客侧由网关/全局防护兜底，本项目不在应用层做基于 IP 的限制。</b>
     *
     * <p><b>⚠️ Redis 不可用时降级放行</b>：与发帖限流同理 ——
     * 搜索是可用的核心功能，不能因为限流组件故障而让用户搜不了。
     */
    private void checkSearchRateLimit(Long viewerUserId) {
        if (viewerUserId == null) {
            return;   // 游客不限流（见方法注释：按 IP 限流会误伤校园网）
        }
        // ⚠️ rateSearch 的形参是 String（它同时服务"登录用户按 userId"与
        //    "未登录按 IP"两种维度），因此这里显式转成字符串
        long used = cacheUtil.increment(CacheKeys.rateSearch(String.valueOf(viewerUserId)),
                Duration.ofMinutes(1));
        if (used == -1) {
            log.warn("[降级] 搜索限流不可用（Redis 异常），本次放行：userId={}", viewerUserId);
            return;
        }
        if (used > params.getSearchRateLimit().getPerHour()) {
            throw new BizException(ErrorCode.RATE_LIMITED, "搜索太频繁了，请稍后再试");
        }
    }

    // ==================================================================================
    //  帖子详情 3.4.5
    // ==================================================================================

    /** {@code ai_reply.review_status} 的"已过审"取值 —— 只有这个状态才对外展示 */
    private static final String AI_REPLY_PASSED = "passed";

    /**
     * 帖子详情 —— {@code GET /posts/{id}}（3.4.5）。
     *
     * <p><b>⭐ 执行顺序即设计</b>：
     * <ol>
     *   <li><b>先判物理存在性</b>（绕过 {@code @TableLogic}）——
     *       这是 {@code 10004}（从未存在）与 {@code 20002}（已删除）能区分开的前提</li>
     *   <li>再判状态与可见性（作者 vs 他人）</li>
     *   <li>组装详情（含 {@code isAuthor} / {@code liked} / {@code favorited} / {@code aiReply}）</li>
     * </ol>
     */
    @Override
    public PostDetailResponse getPostDetail(Long postId, Long viewerUserId) {
        // ---- 1. 物理存在性 ----
        if (postMapper.existsIgnoringLogicDelete(postId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在");
        }

        // ---- 2. 加载 + 状态校验 ----
        Post post = postMapper.selectById(postId);
        if (post == null) {
            // 物理存在但被 @TableLogic 过滤 → 已软删除
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已删除");
        }

        // 判断"我是不是作者"。⭐ 归属反查收口在 AuthService（唯一允许的反查入口）
        Long ownerId = authService.ownerIdOfPost(postId);
        boolean isAuthor = viewerUserId != null && ownerId != null && ownerId.equals(viewerUserId);

        // ⭐⭐ 已销毁：对**所有人**（含作者）都返回 20002 而不是 10004。
        //    理由见 PostService.getPostDetail 的注释（BR-062）：
        //    销毁是用户自己设的预期行为，不是"链接坏了"。
        // ⚠️ 除了"已销毁标记"，还要看**是否已到点**：
        //    TTL 到点时定时任务可能还没跑，但用户视角这条内容已经该消失了。
        boolean ttlExpired = post.getDestroyAt() != null
                && post.getDestroyAt().isBefore(LocalDateTime.now());
        if (post.getDestroyedAt() != null
                || PostStatus.DESTROYED.getCode().equals(post.getStatus())
                || ttlExpired) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已销毁");
        }

        // ---- 3. 可见性校验（非公开状态只对作者可见）----
        String status = post.getStatus();
        boolean publiclyVisible = PostStatus.PUBLISHED.getCode().equals(status);
        if (!publiclyVisible && !isAuthor) {
            // ⚠️ 刻意返回 20002 而不是 10003（无权限）：
            //    返回"无权限"等于承认"这条内容存在"。
            //    而待审内容的存在本身就是不该被外人知道的信息 ——
            //    攻击者可以用它探测"我发的内容是不是被拦了"。
            log.debug("非作者访问非公开内容，按状态非法处理：postId={}, status={}, viewer={}",
                    postId, status, viewerUserId);
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容不可见");
        }

        // ---- 4. 组装详情 ----
        PostDetailResponse resp = new PostDetailResponse();
        resp.setPostId(post.getId());
        resp.setTitle(post.getTitle());
        resp.setContent(post.getContent());
        resp.setEmotionTag(post.getEmotionTag());
        resp.setIpRegion(post.getIpRegion());
        resp.setStatus(status);
        resp.setLikeCount(post.getLikeCount());
        resp.setCommentCount(post.getCommentCount());
        resp.setFavoriteCount(post.getFavoriteCount());
        resp.setIsAuthor(isAuthor);
        resp.setDestroyAt(post.getDestroyAt());
        resp.setCreatedAt(post.getCreatedAt());

        // 匿名身份（昵称 + 头像种子）—— 单条查询，不需要批量
        if (post.getAnonymousIdentityId() != null) {
            AnonymousIdentity ai = anonymousIdentityMapper.selectById(post.getAnonymousIdentityId());
            if (ai != null) {
                resp.setDisplayName(ai.getDisplayName());
                resp.setAvatarSeed(ai.getAvatarSeed());
            }
        }

        // 图片（按展示顺序）
        List<PostImage> images = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>()
                        .eq(PostImage::getPostId, postId)
                        .orderByAsc(PostImage::getSortOrder));
        List<String> urls = new ArrayList<>(images.size());
        for (PostImage img : images) {
            urls.add(img.getUrl());
        }
        resp.setImages(urls);

        // 我的点赞/收藏状态（未登录恒 false）
        resp.setLiked(hasInteraction(viewerUserId, postId, TYPE_LIKE));
        resp.setFavorited(hasInteraction(viewerUserId, postId, TYPE_FAVORITE));

        // AI 回复（⭐⭐ 只有过审的才返回）
        resp.setAiReply(loadPassedAiReply(postId));

        // ⭐ 记录一次浏览（"常逛的帖子"，3.1.10）：
        //    只记登录用户、且不是作者本人（自己的帖子不该占据"常逛"）；
        //    失败只记日志 —— 详情页打不开才是事故，少一条浏览记录不是。
        if (viewerUserId != null && !isAuthor) {
            try {
                recentPostService.recordView(viewerUserId, postId);
            } catch (Exception e) {
                log.warn("记录浏览失败（不影响详情返回）：userId={}, postId={}", viewerUserId, postId, e);
            }
        }

        return resp;
    }

    /**
     * 查询"我是否对这条帖子点过赞 / 收藏过"。
     *
     * <p><b>⚠️ 详情页只有 1 条目标，因此这里是单条查询而非批量</b> ——
     * 批量查是列表接口（一页 20 条）才需要的优化。
     * <b>不要为了"写法统一"在这里套批量查询的壳</b>，那只会让代码更难读。
     */
    private boolean hasInteraction(Long viewerUserId, Long postId, String type) {
        if (viewerUserId == null) {
            return false;   // 游客没有"我"的概念
        }
        return likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getUserId, viewerUserId)
                .eq(LikeRecord::getTargetType, TARGET_POST)
                .eq(LikeRecord::getTargetId, postId)
                .eq(LikeRecord::getType, type)) > 0;
    }

    /**
     * 加载**已过审**的 AI 暖心回复。
     *
     * <p><b>⭐⭐ 为什么必须过滤 {@code review_status}</b>：
     * {@code ai_reply} 表有独立的 {@code review_status}（{@code pending/passed/rejected}）——
     * 与用户的帖子一样，<b>AI 生成的内容本身也须过审</b>。
     *
     * <p>若不过滤，{@code pending}（待审）的 AI 内容会被直接展示给用户 ——
     * 那意味着<b>AI 可能在没有任何人工确认的情况下把内容公开发布</b>。
     * 对一个"AI 是增强而非依赖"的项目来说，这是必须堵住的一环。
     * <b>种子数据里恰好有一条 {@code pending} 的 AI 回复，可用于验证这条规则。</b>
     *
     * <p><b>⭐ 同时保证标识字段非空</b>：{@code isAiGenerated} 恒为 {@code true}、
     * {@code aiDisclosureText} 从库里取（该列 {@code NOT NULL} 且有默认值）。
     * 即使库里因历史原因存了空串，这里也会兜底填上标准文案 ——
     * <b>宁可文案重复，也不能漏标</b>（法定义务）。
     *
     * @return 已过审的回复；无回复或未过审时返回 {@code null}
     */
    private AiReplyVO loadPassedAiReply(Long postId) {
        AiReply reply = aiReplyMapper.selectOne(new LambdaQueryWrapper<AiReply>()
                .eq(AiReply::getPostId, postId)
                .eq(AiReply::getReviewStatus, AI_REPLY_PASSED)
                // uk_post 已保证一帖最多一条，这里 limit 1 只是防御性写法
                .last("LIMIT 1"));
        if (reply == null) {
            return null;
        }

        AiReplyVO vo = new AiReplyVO();
        vo.setReplyId(reply.getId());
        vo.setContent(reply.getContent());
        // ⭐ 恒为 true：数据库列的语义就是"本内容由 AI 生成"，不允许为 false
        vo.setIsAiGenerated(true);
        // ⭐ 标识文案不可为空 —— 库里有值就用库里的（便于运营调整文案），
        //    空/缺失时兜底为标准文案。绝不返回 null 让前端自己想办法。
        String disclosure = reply.getAiDisclosureText();
        vo.setAiDisclosureText((disclosure == null || disclosure.isBlank())
                ? "本回复由 AI 生成" : disclosure);
        return vo;
    }

    // ==================================================================================
    //  点赞 / 收藏 3.5.4 / 3.5.5
    // ==================================================================================

    /** 计数列名（用于原子自增的 setSql —— 条件构造器无法表达 {@code col = col + 1}） */
    private static final String COL_LIKE_COUNT = "like_count";
    private static final String COL_FAVORITE_COUNT = "favorite_count";

    /**
     * 点赞 / 取消点赞 —— {@code POST /posts/{id}/like}（3.5.4）。
     *
     * @see #toggleInteraction 全部设计说明都在那里（点赞与收藏共用同一段逻辑）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PostInteractionResponse toggleLike(Long postId, Long viewerUserId, boolean cancel) {
        int[] result = toggleInteraction(postId, viewerUserId, TYPE_LIKE, COL_LIKE_COUNT, cancel);
        PostInteractionResponse resp = new PostInteractionResponse();
        resp.setLiked(!cancel);
        resp.setLikeCount(result[1]);
        // ---- ⭐ 通知作者（聚合：5 人点赞只有 1 条「5 人赞了你的树洞」）----
        //    ⚠️ 只在"状态真的改变"且是点赞（非取消）时通知：
        //       重复点赞不发通知（否则连点两次就多一条通知）
        if (result[0] > 0 && !cancel) {
            notificationService.notifyLike(postId, viewerUserId);
        }
        // ⚠️ 收藏相关字段刻意留 null（本接口契约只返回 liked + likeCount）
        return resp;
    }

    /**
     * 收藏 / 取消收藏 —— {@code POST /posts/{id}/favorite}（3.5.5）。
     *
     * @see #toggleInteraction
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PostInteractionResponse toggleFavorite(Long postId, Long viewerUserId, boolean cancel) {
        int[] result = toggleInteraction(postId, viewerUserId, TYPE_FAVORITE, COL_FAVORITE_COUNT, cancel);
        PostInteractionResponse resp = new PostInteractionResponse();
        resp.setFavorited(!cancel);
        resp.setFavoriteCount(result[1]);
        // ---- ⭐ 通知作者（收藏同样聚合）----
        if (result[0] > 0 && !cancel) {
            notificationService.notifyFavorite(postId, viewerUserId);
        }
        return resp;
    }

    /**
     * 点赞与收藏的**共用逻辑** —— 幂等写入 + 原子计数。
     *
     * <p><b>⭐⭐ 为什么点赞与收藏能共用一段逻辑</b>：
     * 它们在数据层是同一张表（{@code like_record}），只靠 {@code type} 区分，
     * 行为完全同构（幂等 + 原子自增）。
     * <b>合并实现可以避免"两套代码各自演化"</b> ——
     * 那种情况下极易出现"点赞修了并发问题、收藏忘了修"。
     *
     * <p><b>⭐ 执行步骤</b>：
     * <ol>
     *   <li>校验帖子存在且**可互动**（未删除 / 未销毁 / 对当前用户可见）</li>
     *   <li><b>点赞</b>：{@code INSERT} + 捕获 {@code DuplicateKeyException} 视为幂等成功<br>
     *       <b>取消</b>：{@code DELETE}，影响行数为 0 也视为幂等成功</li>
     *   <li><b>仅当"状态真的发生了变化"时才动计数</b>（见下方说明）</li>
     *   <li>回读权威计数并返回</li>
     * </ol>
     *
     * <p><b>⭐⭐ 第 3 步是幂等的关键</b>：
     * 若不做这个判断，重复点赞会再次 {@code +1} ——
     * 计数与实际记录数就<b>永久不一致</b>了，
     * 而接口返回依然是"成功"（<b>这种问题只有对账时才会发现</b>）。
     *
     * <p><b>⭐⭐ 计数用数据库原子自增</b>（{@code SET like_count = like_count + 1}）：
     * "查出旧值 → 加一 → 写回"在并发下会<b>丢更新</b> ——
     * 两个人同时点赞可能只 +1。
     *
     * <p><b>⚠️ 自减用 {@code GREATEST(count - 1, 0)} 兜底</b>：
     * 理论上计数不会小于 0（有记录才 +1、删了才 -1），
     * 但历史数据或人工干预可能让它已经是 0。
     * 兜底保证<b>计数永远不会变成负数</b> —— 前端展示"-1 个赞"是明显的 bug 观感。
     *
     * @param type   {@code like} / {@code favorite}
     * @param column 要更新的计数字段名（{@code like_count} / {@code favorite_count}）
     * @param cancel 是否取消
     * @return {@code [本次是否真的改变了状态, 最新计数]}
     */
    private int[] toggleInteraction(Long postId, Long viewerUserId, String type,
                                    String column, boolean cancel) {
        // ---- 1. 校验帖子可互动 ----
        requireInteractable(postId, viewerUserId);

        int changed;
        if (cancel) {
            // ---- 2a. 取消：删记录 ----
            changed = likeRecordMapper.delete(new LambdaQueryWrapper<LikeRecord>()
                    .eq(LikeRecord::getUserId, viewerUserId)
                    .eq(LikeRecord::getTargetType, TARGET_POST)
                    .eq(LikeRecord::getTargetId, postId)
                    .eq(LikeRecord::getType, type));
            if (changed > 0) {
                adjustCount(postId, column, -1);
            }
        } else {
            // ---- 2b. 点赞：插记录 ----
            LikeRecord record = new LikeRecord();
            record.setUserId(viewerUserId);
            record.setTargetType(TARGET_POST);
            record.setTargetId(postId);
            record.setType(type);
            try {
                changed = likeRecordMapper.insert(record);
            } catch (DuplicateKeyException e) {
                // ⭐⭐ 命中唯一索引 uk_user_target_type → 已经点过赞了。
                //    这是**幂等成功**，不是错误：用户连点两次是常见误操作
                //    （网络慢时尤其），报错会让人困惑；返回当前状态更友好。
                //    ⚠️ 这里必须把 changed 置 0 —— 否则会重复 +1，计数永久失真。
                changed = 0;
                log.debug("重复{}（幂等成功）：userId={}, postId={}",
                        TYPE_LIKE.equals(type) ? "点赞" : "收藏", viewerUserId, postId);
            }
            if (changed > 0) {
                adjustCount(postId, column, 1);
            }
        }

        // ---- 3. 回读权威计数 ----
        //    ⭐ 回读而不是"本地算"：并发下别人可能也在点赞，
        //      本地算出来的值会与库里不一致（用户刷新后数字会跳变）。
        Post post = postMapper.selectById(postId);
        int latest = TYPE_LIKE.equals(type) ? post.getLikeCount() : post.getFavoriteCount();
        return new int[]{changed, latest};
    }

    /**
     * 原子调整计数（{@code ±1}），并保证不小于 0。
     *
     * <p><b>⭐ 为什么用 {@code setSql} 而不是 {@code set}</b>：
     * 条件构造器的 {@code set(Post::getLikeCount, value)} 会生成
     * {@code SET like_count = <常量>} —— 那要求调用方先知道当前值，
     * 就又回到了"先查后写"的丢更新问题。
     * {@code setSql("like_count = like_count + 1")} 把加法交给数据库原子执行。
     *
     * <p><b>⭐⭐⭐ 这里有一个容易写错、且错了很难发现的地方：不能用
     * {@code GREATEST(like_count - 1, 0)} 来兜底</b>
     *
     * <p>{@code post} 表的 {@code like_count} / {@code favorite_count} / {@code comment_count}
     * 都是 <b>{@code INT UNSIGNED}</b>（见《数据库设计.md》）。而 MySQL 在
     * <b>无符号列</b>上做减法时，<b>如果结果会变成负数，会在"计算"阶段就抛错</b>：
     * <pre>
     *   ERROR 1690 (22003): BIGINT UNSIGNED value is out of range in '(`post`.`like_count` - 1)'
     * </pre>
     * <b>{@code GREATEST} 是之后才求值的，根本来不及兜底。</b>
     * 结果就是"<b>想防的负数没防住，反而把一个原本能完成的取消操作变成了 500</b>"。
     *
     * <p>本项目实测验证过三种写法在 {@code 计数 = 0} 时的表现：
     * <table border="1">
     *   <caption>兜底写法对比（计数为 0 时）</caption>
     *   <tr><th>写法</th><th>结果</th></tr>
     *   <tr><td>{@code GREATEST(c - 1, 0)}</td><td>❌ 报错 1690</td></tr>
     *   <tr><td>{@code CAST(CAST(c AS SIGNED) - 1 AS UNSIGNED)}</td><td>❌ 报错 1264</td></tr>
     *   <tr><td>{@code CASE WHEN c >= 1 THEN c - 1 ELSE 0 END}</td><td>✅ 得到 0</td></tr>
     * </table>
     * <b>只有 {@code CASE} 可行</b> —— 它在<b>做减法之前</b>就判断了，因此不会触发无符号溢出。
     */
    private void adjustCount(Long postId, String column, int delta) {
        // ⚠️ column 只可能来自本类的两个常量，不是用户输入，无注入风险
        String expr = delta > 0
                ? column + " = " + column + " + 1"
                // ⭐ 必须是 CASE 而不是 GREATEST，见方法注释：无符号列减到负数会直接报错
                : column + " = CASE WHEN " + column + " >= 1 THEN " + column + " - 1 ELSE 0 END";
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postId)
                .setSql(expr));
    }

    /**
     * 校验帖子存在且**可以互动**。
     *
     * <p><b>⭐ "可互动"的口径与详情页可见性保持一致</b> ——
     * 能看到的才能互动。若两处口径不一致，会出现
     * "看不到但能点赞"这种荒谬情况（前端不展示按钮，但脚本可以直接调接口）。
     *
     * <p>具体规则：
     * <ul>
     *   <li>不存在 → {@code 10004}</li>
     *   <li>已删除 / 已销毁 → {@code 20002}</li>
     *   <li>非公开状态（{@code self_only} / {@code pending} / {@code blocked}）
     *       且<b>不是作者本人</b> → {@code 20002}</li>
     * </ul>
     *
     * <p><b>⚠️ 作者可以给自己的内容点赞</b>：文档没有禁止，
     * 且"作者给自己点赞"在树洞场景下没有流量变现动机，属于中性行为。
     * 若将来要禁止，改这一处即可。
     */
    private void requireInteractable(Long postId, Long viewerUserId) {
        if (postMapper.existsIgnoringLogicDelete(postId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在");
        }
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已删除");
        }
        if (post.getDestroyedAt() != null
                || PostStatus.DESTROYED.getCode().equals(post.getStatus())) {
            throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容已销毁，无法互动");
        }

        // 非公开状态只有作者可互动（与详情页可见性一致）
        String status = post.getStatus();
        if (!PostStatus.PUBLISHED.getCode().equals(status)) {
            Long ownerId = authService.ownerIdOfPost(postId);
            boolean isAuthor = viewerUserId != null && ownerId != null && ownerId.equals(viewerUserId);
            if (!isAuthor) {
                // ⚠️ 同样返回 20002 而不是 10003：不承认"这条内容存在"
                throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "内容不可见，无法互动");
            }
        }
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
            return params.getDefaultTtl();
        }
        // ⭐ 读参数中心的档位（可被管理员增删），而不是代码里的固定集合
        List<Integer> options = params.getTtlOptions();
        if (!options.contains(ttl)) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "销毁时长只支持以下档位：" + ttlOptionsText(options));
        }
        return ttl;
    }

    /** 把秒数档位渲染成「1 小时 / 24 小时 / 永久」，用于错误提示（管理员改档位后提示也跟着变） */
    private static String ttlOptionsText(List<Integer> options) {
        StringBuilder sb = new StringBuilder();
        for (Integer seconds : options) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append(ttlLabel(seconds));
        }
        return sb.toString();
    }

    private static String ttlLabel(Integer seconds) {
        int s = seconds == null ? 0 : seconds;
        if (s == 0) {
            return "永久";
        }
        if (s % 86400 == 0) {
            return (s / 86400) + " 天";
        }
        if (s % 3600 == 0) {
            return (s / 3600) + " 小时";
        }
        if (s % 60 == 0) {
            return (s / 60) + " 分钟";
        }
        return s + " 秒";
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
    /**
     * 发帖日限额；{@code null} 表示**不限制**。
     *
     * <p><b>⭐ 为什么要区分 "null（不限制）" 与 "0（一次都不许）"</b>：
     * 若把 null 当 0，配置漏填 perDay 就会让**全站用户一条帖都发不出来** ——
     * 而这是静默发生的（用户只看到"今天发帖已达上限"）。
     */
    private Integer postDayLimit() {
        return params.getPostRateLimit().getPerDay();
    }
    private void checkRateLimit(Long userId) {
        long hourUsed = cacheUtil.increment(CacheKeys.ratePost(userId), Duration.ofHours(1));
        if (hourUsed == -1) {
            log.warn("[降级] 发帖限流不可用（Redis 异常），本次放行：userId={}", userId);
            return;
        }
        if (hourUsed > params.getPostRateLimit().getPerHour()) {
            throw new BizException(ErrorCode.RATE_LIMITED, "发帖太频繁了，请稍后再试");
        }
        long dayUsed = cacheUtil.increment(CacheKeys.ratePostDay(userId), Duration.ofDays(1));
        Integer dayLimit = postDayLimit();
        // ⚠️ 先取出来再判 null：直接拆箱比较在 null 时会 NPE
        if (dayUsed != -1 && dayLimit != null && dayUsed > dayLimit) {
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
