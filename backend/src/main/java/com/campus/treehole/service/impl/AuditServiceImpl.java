package com.campus.treehole.service.impl;

import com.campus.treehole.entity.AiLabel;
import com.campus.treehole.entity.Notification;
import com.campus.treehole.dto.request.AuditHandleRequest;
import com.campus.treehole.dto.response.AiLabelVO;
import com.campus.treehole.dto.response.AuditHandleResponse;
import com.campus.treehole.dto.response.AuditReasonResponse;
import com.campus.treehole.dto.response.AuditPostVO;
import com.campus.treehole.dto.response.AuditReportVO;
import com.campus.treehole.dto.response.AuditTaskDetailResponse;
import com.campus.treehole.enums.AuditReason;
import com.campus.treehole.enums.AuditResult;
import com.campus.treehole.mapper.AiLabelMapper;
import com.campus.treehole.mapper.NotificationMapper;
import com.campus.treehole.service.AuthService;
import com.campus.treehole.service.UserSanctionService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.AuditTaskResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.OperationLog;
import com.campus.treehole.entity.Report;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.enums.AuditPriority;
import com.campus.treehole.enums.AuditSource;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.AuditTaskMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.PostImageMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.ReportMapper;
import com.campus.treehole.service.AuditService;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 审核服务实现（《接口文档.md》3.8.1）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 零身份泄露：本类为什么只注入这些 Mapper</h2>
 *
 * <p>注意本类<b>没有注入 {@code UserMapper}</b> —— 这是刻意的，
 * 也是"审核端零身份泄露"最直接的代码体现：
 * <b>拿不到 user 表，就写不出泄露 userId 的代码</b>。
 *
 * <p>需要昵称时，从 {@code anonymous_identity} 读 {@code display_name}；
 * <b>不读它的 {@code user_id} 列</b>（本类只用 {@code displayName} 字段）。
 *
 * <p>《开发流程文档.md》任务 12 要求「相关 Mapper 禁止 JOIN user 表」——
 * 本类全部用单表批量查询 + 内存归并，<b>不写任何 JOIN</b>。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditServiceImpl implements AuditService {

    private final AuditTaskMapper auditTaskMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final AnonymousIdentityMapper identityMapper;
    private final PostImageMapper postImageMapper;
    private final ReportMapper reportMapper;
    private final AiLabelMapper aiLabelMapper;
    private final NotificationMapper notificationMapper;
    private final UserSanctionService userSanctionService;
    private final AuthService authService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    /** 审核侧（含 AI 自动处置）的操作留痕统一走它 —— 规范禁止手工 insert operation_log */
    private final com.campus.treehole.service.OperationLogService operationLogService;

    /** 分页默认 / 最大条数 */
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    /** 内容摘要长度（列表页只需"扫一眼"） */
    private static final int PREVIEW_LENGTH = 50;

    /** 允许的任务状态 */
    private static final List<String> ALLOWED_STATUS =
            List.of("pending", "processing", "done");

    /** 目标类型常量 */
    private static final String TARGET_POST = "post";
    private static final String TARGET_COMMENT = "comment";

    // ==================================================================================
    //  3.8.1 审核队列
    // ==================================================================================

    @Override
    public CursorResult<AuditTaskResponse> listTasks(String status, String source, String priority,
                                                     Long cursor, Integer size) {
        // ---- 0. 参数校验 ----
        String st = normalizeStatus(status);
        String src = normalizeSource(source);
        String prio = normalizePriority(priority);
        int pageSize = normalizeSize(size);
        Long cursorId = normalizeCursor(cursor);

        // ---- 1. 构造查询（含 FIELD() 排序与复合游标）----
        LambdaQueryWrapper<AuditTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(AuditTask::getStatus, st);
        if (src != null) {
            wrapper.eq(AuditTask::getSource, src);
        }
        if (prio != null) {
            wrapper.eq(AuditTask::getPriority, prio);
        }

        // ⭐⭐ 复合游标：见下方 applyCursor 的说明
        if (cursorId != null) {
            applyCursor(wrapper, cursorId);
        }

        // ⭐⭐⭐ 排序：FIELD() 显式指定优先级，再按创建时间正序（先来的先处理）
        //    ⚠️ 绝不能用 orderByAsc(AuditTask::getPriority) —— 那会按字典序排成
        //       high < low < medium < urgent，最紧急的 urgent 排到最后，且不报错。
        wrapper.last("ORDER BY " + priorityFieldExpr() + " ASC, created_at ASC, id ASC"
                + " LIMIT " + (pageSize + 1));

        List<AuditTask> tasks = auditTaskMapper.selectList(wrapper);
        if (tasks.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 2. 批量加载内容与上下文（⭐ 不写 JOIN，也不做 N+1）----
        TaskContext ctx = loadContext(tasks);

        // ---- 3. 组装 ----
        List<AuditTaskResponse> items = new ArrayList<>(tasks.size());
        for (AuditTask t : tasks) {
            items.add(toResponse(t, ctx));
        }

        // ⭐ CursorResult.of 要求传入**未截断**的列表（由它自己切片并算 hasMore）
        return CursorResult.of(items, pageSize, AuditTaskResponse::getTaskId);
    }

    // ==================================================================================
    //  游标与排序
    // ==================================================================================

    /**
     * {@code FIELD(priority,'urgent','high','medium','low')} 表达式。
     *
     * <p><b>⭐ 取值来自 {@link AuditPriority#codesInOrder()} 而不是硬编码字符串</b>：
     * 顺序只有一处定义，将来加一档优先级不会出现"枚举改了、SQL 没改"的不一致
     * （那会导致新档位的排序悄悄错位）。取值全部来自枚举常量，无注入风险。
     */
    private String priorityFieldExpr() {
        String codes = String.join("','", AuditPriority.codesInOrder());
        return "FIELD(priority,'" + codes + "')";
    }

    /**
     * 应用「(优先级权重, id)」复合游标。
     *
     * <p><b>⭐⭐ 为什么不能只用 {@code id > cursor}</b>：
     * 队列顺序是「优先级优先、同级按创建时间」，而 id 顺序与优先级顺序<b>无关</b>。
     * 若只用 {@code id > cursor}，一个"id 更小但优先级更高"的任务
     * <b>会被永久跳过</b> —— 而它是<b>最紧急的那一条</b>。
     * 这种漏单在治理场景里是严重问题：<b>紧急任务永远看不到，且没有任何报错</b>。
     *
     * <p><b>⭐ 为什么可以只用一个 long 游标</b>：契约（3.8.1）只给了 {@code cursor}。
     * 本实现把它定义为"上一页最后一条任务的 ID"，翻页时<b>反查该任务的优先级</b>
     * 得到它的权重 rank，再据复合条件定位 —— 这样既满足契约，又能保证跨页不重不漏。
     *
     * <p><b>⚠️ 已知限制</b>：若游标指向的任务已被删除（本项目的审核任务不删除，
     * 只改状态，因此实际不会发生），无法反查权重，
     * 此时退化为 {@code id > cursor} 并打 {@code warn} —— 宁可降级也不返回错误结果集。
     */
    private void applyCursor(LambdaQueryWrapper<AuditTask> wrapper, Long cursorId) {
        Integer rank = rankOf(cursorId);
        String field = priorityFieldExpr();
        if (rank == null) {
            log.warn("⭐ 审核队列游标指向的任务不存在（id={}），退化为按 id 翻页 —— "
                    + "可能导致跨优先级边界时漏单", cursorId);
            wrapper.gt(AuditTask::getId, cursorId);
            return;
        }
        // (rank > cursorRank) OR (rank = cursorRank AND id > cursorId)
        int r = rank;
        wrapper.and(w -> w
                .apply(field + " > {0}", r)
                .or(o -> o.apply(field + " = {0}", r).gt(AuditTask::getId, cursorId)));
    }

    /**
     * 取某任务在优先级顺序里的位置（{@code urgent = 1}、{@code low = 4}）。
     *
     * <p>与 {@code FIELD()} 的返回值一致 —— 两者都源于 {@link AuditPriority#codesInOrder()}，
     * 因此<b>不可能对不上</b>。
     *
     * @return 位置；任务不存在或优先级取值为未知时返回 {@code null}
     */
    private Integer rankOf(Long taskId) {
        AuditTask task = auditTaskMapper.selectById(taskId);
        if (task == null) {
            return null;
        }
        String[] codes = AuditPriority.codesInOrder();
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(task.getPriority())) {
                return i + 1;
            }
        }
        return null;
    }

    // ==================================================================================
    //  批量加载上下文（评论/帖子正文、昵称、图片数、举报数）
    // ==================================================================================

    /**
     * 一条任务列表所需的全部上下文，按需批量查好后放进这个容器。
     *
     * <p><b>⭐⭐ 为什么必须批量</b>：一页 20 条任务，若逐条查内容/昵称/图片数/举报数，
     * 就是 <b>4 × 20 = 80 次查询</b>。审核队列是审核员<b>反复刷新</b>的页面，
     * 这个放大倍数会直接把数据库拖垮。
     */
    private static final class TaskContext {
        final Map<Long, Post> posts = new HashMap<>();
        final Map<Long, Comment> comments = new HashMap<>();
        final Map<Long, String> displayNameByIdentity = new HashMap<>();
        final Map<Long, Integer> imageCountByPost = new HashMap<>();
        final Map<String, Integer> reportCountByTarget = new HashMap<>();
        final Map<String, Set<String>> reportReasonsByTarget = new HashMap<>();

        static String key(String targetType, Long targetId) {
            return targetType + ":" + targetId;
        }
    }

    private TaskContext loadContext(List<AuditTask> tasks) {
        TaskContext ctx = new TaskContext();

        Set<Long> postIds = new HashSet<>();
        Set<Long> commentIds = new HashSet<>();
        for (AuditTask t : tasks) {
            if (TARGET_POST.equals(t.getTargetType())) {
                postIds.add(t.getTargetId());
            } else if (TARGET_COMMENT.equals(t.getTargetType())) {
                commentIds.add(t.getTargetId());
            }
        }

        // ---- 帖子正文 ----
        if (!postIds.isEmpty()) {
            for (Post p : postMapper.selectBatchIds(postIds)) {
                ctx.posts.put(p.getId(), p);
            }
        }
        // ---- 评论正文 ----
        if (!commentIds.isEmpty()) {
            for (Comment c : commentMapper.selectBatchIds(commentIds)) {
                ctx.comments.put(c.getId(), c);
            }
        }

        // ---- 匿名昵称（⭐ 只取 displayName，不碰 user_id）----
        Set<Long> identityIds = new HashSet<>();
        for (Post p : ctx.posts.values()) {
            if (p.getAnonymousIdentityId() != null) {
                identityIds.add(p.getAnonymousIdentityId());
            }
        }
        for (Comment c : ctx.comments.values()) {
            if (c.getAnonymousIdentityId() != null) {
                identityIds.add(c.getAnonymousIdentityId());
            }
        }
        if (!identityIds.isEmpty()) {
            for (AnonymousIdentity ai : identityMapper.selectBatchIds(identityIds)) {
                ctx.displayNameByIdentity.put(ai.getId(), ai.getDisplayName());
            }
        }

        // ---- 图片数（一次 IN + 内存分组）----
        if (!postIds.isEmpty()) {
            List<PostImage> images = postImageMapper.selectList(
                    new LambdaQueryWrapper<PostImage>().in(PostImage::getPostId, postIds));
            for (PostImage img : images) {
                ctx.imageCountByPost.merge(img.getPostId(), 1, Integer::sum);
            }
        }

        // ---- 举报数 / 举报理由（一次 IN + 内存分组）----
        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .in(Report::getTargetId, unionOf(postIds, commentIds)));
        for (Report r : reports) {
            String key = TaskContext.key(r.getTargetType(), r.getTargetId());
            ctx.reportCountByTarget.merge(key, 1, Integer::sum);
            ctx.reportReasonsByTarget
                    .computeIfAbsent(key, k -> new LinkedHashSet<>())
                    .add(r.getReasonCode());
        }

        return ctx;
    }

    /** 合并两个 ID 集合（用于举报表的一次 IN 查询） */
    private static Set<Long> unionOf(Set<Long> a, Set<Long> b) {
        Set<Long> all = new HashSet<>(a);
        all.addAll(b);
        return all;
    }

    // ==================================================================================
    //  组装与参数归一化
    // ==================================================================================

    private AuditTaskResponse toResponse(AuditTask t, TaskContext ctx) {
        AuditTaskResponse r = new AuditTaskResponse();
        r.setTaskId(t.getId());
        r.setTargetType(t.getTargetType());
        r.setTargetId(t.getTargetId());
        r.setSource(t.getSource());
        r.setPriority(t.getPriority());
        r.setMachineScore(t.getMachineScore());
        r.setDeadlineAt(t.getDeadlineAt());
        r.setCreatedAt(t.getCreatedAt());

        // ---- 内容与昵称（按目标类型取）----
        String content = null;
        Long identityId = null;
        if (TARGET_POST.equals(t.getTargetType())) {
            Post p = ctx.posts.get(t.getTargetId());
            if (p != null) {
                content = p.getContent();
                identityId = p.getAnonymousIdentityId();
                r.setImageCount(ctx.imageCountByPost.getOrDefault(p.getId(), 0));
            } else {
                // ⭐ 帖子查不到（已逻辑删除）时不能报错 —— 审核员仍应看到这条任务，
                //    否则"内容被删了但任务还在"会让队列里凭空少一条，无从处置。
                content = null;
                r.setImageCount(0);
            }
        } else if (TARGET_COMMENT.equals(t.getTargetType())) {
            Comment c = ctx.comments.get(t.getTargetId());
            if (c != null) {
                content = c.getContent();
                identityId = c.getAnonymousIdentityId();
            }
            // 评论没有图片
            r.setImageCount(0);
        } else {
            log.warn("⭐ 未知的审核目标类型：{}（taskId={}）", t.getTargetType(), t.getId());
            r.setImageCount(0);
        }

        r.setAnonymousIdentityId(identityId);
        r.setDisplayName(identityId == null ? null : ctx.displayNameByIdentity.get(identityId));
        r.setContentPreview(preview(content));

        String key = TaskContext.key(t.getTargetType(), t.getTargetId());
        r.setReportCount(ctx.reportCountByTarget.getOrDefault(key, 0));
        Set<String> reasons = ctx.reportReasonsByTarget.get(key);
        r.setReportReasons(reasons == null ? List.of() : new ArrayList<>(reasons));

        return r;
    }

    /** 截断为摘要；内容为空时给一个明确说明而不是空白 */
    private String preview(String content) {
        if (content == null || content.isBlank()) {
            // ⚠️ 不返回空串：审核员看到空白会以为"加载失败"。
            //    明确告诉他"内容已不可见"，他才知道该直接处置而不是刷新重试。
            return "（内容已删除或不可见）";
        }
        String trimmed = content.strip();
        if (trimmed.length() <= PREVIEW_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, PREVIEW_LENGTH) + "…";
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "pending";
        }
        String v = status.trim();
        if (!ALLOWED_STATUS.contains(v)) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "status 只能是 pending / processing / done");
        }
        return v;
    }

    private String normalizeSource(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        String v = source.trim();
        if (AuditSource.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "source 只能是 word / report / ai");
        }
        return v;
    }

    private String normalizePriority(String priority) {
        if (priority == null || priority.isBlank()) {
            return null;
        }
        String v = priority.trim();
        if (AuditPriority.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "priority 只能是 urgent / high / medium / low");
        }
        return v;
    }

    private int normalizeSize(Integer size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > MAX_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + MAX_SIZE);
        }
        return size;
    }

    private Long normalizeCursor(Long cursor) {
        if (cursor == null) {
            return null;
        }
        if (cursor <= 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "cursor 必须为正整数");
        }
        return cursor;
    }

    // ==================================================================================
    //  3.8.2 任务详情
    // ==================================================================================

    @Override
    public AuditTaskDetailResponse getTaskDetail(Long taskId) {
        AuditTask task = auditTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "审核任务不存在");
        }

        AuditTaskDetailResponse resp = new AuditTaskDetailResponse();
        resp.setTaskId(task.getId());
        resp.setSource(task.getSource());
        resp.setPriority(task.getPriority());
        resp.setStatus(task.getStatus());
        resp.setResult(task.getResult());
        // ⭐ reason 字段里存的是 reasonCode|reasonDetail 的组合（见 handleTask），
        //    这里拆开回显，前端不必自己解析。
        String[] parts = splitReason(task.getReason());
        resp.setReasonCode(parts[0]);
        resp.setReasonName(parts[0] == null ? null : AuditReason.nameOf(parts[0]));
        resp.setReasonDetail(parts[1]);

        resp.setTargetType(task.getTargetType());
        resp.setTargetId(task.getTargetId());

        // ---- 内容 + 昵称 + 图片 ----
        TaskContext ctx = loadContext(List.of(task));
        String content = null;
        Long identityId = null;
        List<String> images = List.of();
        if (TARGET_POST.equals(task.getTargetType())) {
            Post p = ctx.posts.get(task.getTargetId());
            if (p != null) {
                content = p.getContent();
                identityId = p.getAnonymousIdentityId();
                resp.setEmotionTag(p.getEmotionTag());
                resp.setIpRegion(p.getIpRegion());
                resp.setPostStatus(p.getStatus());
                resp.setCreatedAt(p.getCreatedAt());
                images = loadImageUrls(p.getId());
            }
        } else if (TARGET_COMMENT.equals(task.getTargetType())) {
            Comment c = ctx.comments.get(task.getTargetId());
            if (c != null) {
                content = c.getContent();
                identityId = c.getAnonymousIdentityId();
                resp.setPostStatus(c.getStatus());
                resp.setCreatedAt(c.getCreatedAt());
            }
        }
        resp.setContent(content);
        resp.setImages(images);
        resp.setAnonymousIdentityId(identityId);
        resp.setDisplayName(identityId == null ? null : ctx.displayNameByIdentity.get(identityId));

        // ---- ⭐ 累计违规次数（用"次数"代替"身份"）----
        Long ownerId = ownerIdOf(task);
        resp.setPreviousViolations(ownerId == null ? 0 : auditTaskMapper.countPreviousViolations(ownerId));

        // ---- AI 识别结果（参考而非结论）----
        resp.setAiLabel(loadAiLabel(task));

        // ---- 历史举报（⭐ 不含 reporterId）----
        resp.setReports(loadReports(task));

        return resp;
    }

    /** 取图片 URL 列表（详情页给全部图片） */
    private List<String> loadImageUrls(Long postId) {
        List<PostImage> images = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>()
                        .eq(PostImage::getPostId, postId)
                        .orderByAsc(PostImage::getSortOrder));
        List<String> urls = new ArrayList<>(images.size());
        for (PostImage img : images) {
            urls.add(img.getUrl());
        }
        return urls;
    }

    /** 载入 AI 识别结果；无记录返回 null（不是空对象 —— 前端据此判断"从未识别过"） */
    private AiLabelVO loadAiLabel(AuditTask task) {
        AiLabel label = aiLabelMapper.selectOne(new LambdaQueryWrapper<AiLabel>()
                .eq(AiLabel::getTargetType, task.getTargetType())
                .eq(AiLabel::getTargetId, task.getTargetId())
                .last("LIMIT 1"));
        if (label == null) {
            return null;
        }
        AiLabelVO vo = new AiLabelVO();
        vo.setRiskScore(label.getRiskScore());
        vo.setIsFalsePositive(label.getIsFalsePositive());
        vo.setLabels(parseLabels(label.getLabels()));
        return vo;
    }

    /**
     * 解析 {@code ai_label.labels} 的 JSON（形如 {@code [{"label":"abuse","score":0.93}]}）。
     *
     * <p><b>⚠️ 解析失败不能让详情页 500</b>：AI 结果是<b>参考信息</b>，
     * 缺了它审核员照样能处置。因此异常时返回空列表并打 warn ——
     * <b>一条脏 JSON 不该让整个审核台用不了</b>。
     */
    private List<AiLabelVO.LabelItem> parseLabels(String json) {
        List<AiLabelVO.LabelItem> items = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return items;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(json);
            if (root.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode node : root) {
                    AiLabelVO.LabelItem item = new AiLabelVO.LabelItem();
                    item.setLabel(node.path("label").asText(null));
                    if (node.hasNonNull("score")) {
                        item.setScore(new BigDecimal(node.path("score").asText()));
                    }
                    items.add(item);
                }
            }
        } catch (Exception e) {
            log.warn("⭐ ai_label.labels 解析失败（不影响处置）：json={}", json, e);
        }
        return items;
    }

    /** 历史举报（⭐ 刻意不返回 reporterId） */
    private List<AuditReportVO> loadReports(AuditTask task) {
        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .eq(Report::getTargetType, task.getTargetType())
                .eq(Report::getTargetId, task.getTargetId())
                .orderByDesc(Report::getCreatedAt));
        List<AuditReportVO> list = new ArrayList<>(reports.size());
        for (Report r : reports) {
            AuditReportVO vo = new AuditReportVO();
            vo.setReportId(r.getId());
            vo.setReasonCode(r.getReasonCode());
            vo.setReasonName(AuditReason.nameOf(r.getReasonCode()));
            vo.setReasonDetail(r.getReasonDetail());
            vo.setEvidenceUrls(parseEvidence(r.getEvidenceUrls()));
            vo.setCreatedAt(r.getCreatedAt());
            list.add(vo);
        }
        return list;
    }

    /** 解析举报证据 URL 的 JSON 数组；异常时返回空列表 */
    private List<String> parseEvidence(String json) {
        List<String> urls = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return urls;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(json);
            if (root.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode node : root) {
                    urls.add(node.asText());
                }
            }
        } catch (Exception e) {
            log.warn("⭐ report.evidence_urls 解析失败（不影响处置）：json={}", json);
        }
        return urls;
    }

    /** 取内容作者的 userId —— 只经 {@code AuthService} 的两个受控反查入口 */
    private Long ownerIdOf(AuditTask task) {
        if (TARGET_POST.equals(task.getTargetType())) {
            return authService.ownerIdOfPost(task.getTargetId());
        }
        if (TARGET_COMMENT.equals(task.getTargetType())) {
            return authService.ownerIdOfComment(task.getTargetId());
        }
        return null;
    }

    // ==================================================================================
    //  3.8.3 处置
    // ==================================================================================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuditHandleResponse handleTask(Long taskId, Long auditorId, AuditHandleRequest request) {
        // ⭐⭐⭐ 事务边界（《开发流程文档.md》4.2 / 4.5）：
        //    第 3 步"置 done"、第 4 步"处置内容/账号/重算 TTL"、第 5 步"通知作者"必须在**同一个事务**里。
        //    否则 markDoneIfPending 在自动提交下先生效，一旦 applyDisposition 抛错，
        //    就会留下「任务已 done、内容却没处置」的半截状态 —— 而且再调一次
        //    会因为 markDoneIfPending 返回 0 而报 20006，**这条任务再也处置不了**。
        //
        //    ⚠️ 为什么加了事务也不违反"通知失败不回滚处置"：
        //    notifyAuthor() 内部 catch 了所有异常（只返回 boolean 并 log.error），
        //    异常不会冒出方法边界，因此不会把事务标记成回滚。通知插不进去时，
        //    处置照常提交，只是这次没有通知 —— 与设计取舍一致。
        //
        //    ⚠️ 并发语义不变甚至更稳：两个审核员同时处置时，第二个人在
        //    UPDATE ... WHERE status <> 'done' 上会阻塞到第一个人提交，
        //    然后看到 status='done' → 0 行 → 20006。

        // ---- 1. 参数校验（含跨字段条件约束）----
        String result = normalizeResult(request.getResult());
        AuditReason reason = requireValidReason(request.getReasonCode());
        Integer banDays = normalizeBanDays(result, request.getBanDays());
        String reasonDetail = request.getReasonDetail() == null
                ? null : request.getReasonDetail().trim();

        // ---- 2. 任务存在性 ----
        AuditTask task = auditTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "审核任务不存在");
        }

        // ---- 3. ⭐⭐⭐ 乐观锁：条件更新，受影响行数为 0 说明已被他人处置 ----
        String reasonText = composeReason(reason.getCode(), reasonDetail);
        int rows = auditTaskMapper.markDoneIfPending(taskId, result, reasonText, auditorId);
        if (rows == 0) {
            throw new BizException(ErrorCode.AUDIT_TASK_HANDLED);
        }

        // ---- 4. 执行处置动作（内容状态 / 用户状态 / TTL 重算）----
        String postStatus = applyDisposition(task, result, banDays, reason, reasonDetail);

        // ---- 5. 通知作者（⭐ 失败不回滚处置）----
        boolean notified = notifyAuthor(task, result, banDays, reason, reasonDetail);

        log.info("审核处置完成：taskId={}, auditorId={}, result={}, reason={}, postStatus={}, notified={}",
                taskId, auditorId, result, reason.getCode(), postStatus, notified);

        AuditHandleResponse resp = new AuditHandleResponse();
        resp.setTaskId(taskId);
        resp.setPostStatus(postStatus);
        resp.setNotified(notified);
        resp.setResult(result);
        return resp;
    }

    // ==================================================================================
    //  3.8.5 审核视角取帖子 · 3.8.6 不经任务直接处置 · 3.10 AI 自动处置
    // ==================================================================================

    @Override
    public AuditPostVO getPostForAudit(Long postId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在或已删除");
        }
        AuditPostVO vo = new AuditPostVO();
        vo.setTargetType(TARGET_POST);
        vo.setTargetId(post.getId());
        vo.setAnonymousIdentityId(post.getAnonymousIdentityId());
        vo.setContent(post.getContent());
        vo.setEmotionTag(post.getEmotionTag());
        vo.setIpRegion(post.getIpRegion());
        // ⭐ 审核视角**任何状态都可读**：否则"想处置已屏蔽的帖子"反而没有入口
        vo.setPostStatus(post.getStatus());
        vo.setCreatedAt(post.getCreatedAt());
        vo.setImages(loadImageUrls(post.getId()));
        vo.setDisplayName(loadDisplayNameOnly(post.getAnonymousIdentityId()));
        Long ownerId = authService.ownerIdOfPost(postId);
        vo.setPreviousViolations(ownerId == null ? 0 : auditTaskMapper.countPreviousViolations(ownerId));
        return vo;
    }

    /** 只取 {@code display_name} 一列（不把 {@code user_id} 读进内存，与列表页同一纪律） */
    private String loadDisplayNameOnly(Long identityId) {
        if (identityId == null) {
            return null;
        }
        AnonymousIdentity identity = identityMapper.selectOne(
                new LambdaQueryWrapper<AnonymousIdentity>()
                        .select(AnonymousIdentity::getDisplayName)
                        .eq(AnonymousIdentity::getId, identityId));
        return identity == null ? null : identity.getDisplayName();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuditHandleResponse disposeDirectly(String targetType, Long targetId,
                                               Long auditorId, AuditHandleRequest request) {
        if (!TARGET_POST.equals(targetType) && !TARGET_COMMENT.equals(targetType)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "targetType 只能是 post / comment");
        }

        // ---- 1. 参数校验（与任务处置完全同一套口径）----
        String result = normalizeResult(request.getResult());
        AuditReason reason = requireValidReason(request.getReasonCode());
        Integer banDays = normalizeBanDays(result, request.getBanDays());
        String reasonDetail = request.getReasonDetail() == null
                ? null : request.getReasonDetail().trim();

        // ---- 2. 内容必须存在（直接处置时 id 打错必须报错，不能静默"成功"）----
        String beforeStatus;
        if (TARGET_POST.equals(targetType)) {
            Post p = postMapper.selectById(targetId);
            if (p == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "帖子不存在或已删除");
            }
            beforeStatus = p.getStatus();
        } else {
            Comment c = commentMapper.selectById(targetId);
            if (c == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "评论不存在或已删除");
            }
            beforeStatus = c.getStatus();
        }

        // ---- 3. 复用与任务处置相同的动作（四档 / TTL / 账号）----
        //    用一条**不落库**的任务对象承载 targetType/targetId：
        //    applyDisposition / notifyAuthor 只依赖这两个字段。
        AuditTask target = new AuditTask();
        target.setTargetType(targetType);
        target.setTargetId(targetId);
        String newStatus = applyDisposition(target, result, banDays, reason, reasonDetail);

        // ---- 4. 通知作者（失败不回滚处置，与任务处置一致）----
        boolean notified = notifyAuthor(target, result, banDays, reason, reasonDetail);

        // ---- 5. 关掉该内容上残留的 pending 任务，避免队列里留僵尸任务 ----
        String reasonText = composeReason(reason.getCode(), reasonDetail);
        List<AuditTask> pendings = auditTaskMapper.selectList(new LambdaQueryWrapper<AuditTask>()
                .eq(AuditTask::getTargetType, targetType)
                .eq(AuditTask::getTargetId, targetId)
                .ne(AuditTask::getStatus, "done"));
        for (AuditTask t : pendings) {
            auditTaskMapper.markDoneIfPending(t.getId(), result, reasonText, auditorId);
        }

        // ---- 6. 留痕（规范禁止手工 insert operation_log → 走 OperationLogService）----
        recordAuditLog(auditorId, "AUDIT_DIRECT_DISPOSE", targetType, targetId,
                reasonText, beforeStatus, newStatus, result);

        log.info("直接处置完成（不经任务）：{}#{}, auditorId={}, result={}, {} → {}",
                targetType, targetId, auditorId, result, beforeStatus, newStatus);

        AuditHandleResponse resp = new AuditHandleResponse();
        resp.setPostStatus(newStatus);
        resp.setNotified(notified);
        resp.setResult(result);
        return resp;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean autoBlockByAi(String targetType, Long targetId, double riskScore) {
        if (!TARGET_POST.equals(targetType) && !TARGET_COMMENT.equals(targetType)) {
            return false;
        }

        // ---- 1. 只处置"仍然公开可见"的内容：已屏蔽/已删除的不重复动作 ----
        String beforeStatus;
        if (TARGET_POST.equals(targetType)) {
            Post p = postMapper.selectById(targetId);
            if (p == null || !com.campus.treehole.enums.PostStatus.PUBLISHED.getCode()
                    .equals(p.getStatus())) {
                return false;
            }
            beforeStatus = p.getStatus();
        } else {
            Comment c = commentMapper.selectById(targetId);
            if (c == null || !com.campus.treehole.enums.PostStatus.PUBLISHED.getCode()
                    .equals(c.getStatus())) {
                return false;
            }
            beforeStatus = c.getStatus();
        }

        // ---- 2. 自动屏蔽（只改状态、不删数据；审核员点 pass 即可恢复）----
        //    ⚠️ 自动处置的是**内容**、不是**账号** —— 不触碰 user 表，
        //    因此也不受"不能处置管理员账号"的限制（管理员的帖子真违规同样该被限制，
        //    而且他自己能在任务里看到并复核）。
        AuditTask target = new AuditTask();
        target.setTargetType(targetType);
        target.setTargetId(targetId);
        String detail = "AI 自动识别为高风险内容（风险分 " + String.format("%.2f", riskScore)
                + "），已自动限制并转人工复核";
        String newStatus = applyDisposition(target, "block", 0, AuditReason.OTHER, detail);
        boolean notified = notifyAuthor(target, "block", 0, AuditReason.OTHER, detail);

        // ---- 3. 留痕：操作人记为系统（operator_id = 0 / role = system）----
        recordAuditLog(0L, "AI_AUTO_BLOCK", targetType, targetId,
                composeReason(AuditReason.OTHER.getCode(), detail),
                beforeStatus, newStatus, "block");

        log.warn("[AI 自动处置] {}#{} 风险分={} 达到自动屏蔽阈值，已限制并转人工复核（notified={}）",
                targetType, targetId, riskScore, notified);
        return true;
    }

    /**
     * 写一条审核侧操作日志。
     *
     * <p>{@code operatorId = 0} 表示**系统动作**（AI 自动处置）——{@code operation_log}
     * 没有外键约束，用 0 作为"非人类操作人"是安全的；{@code operator_role = system}
     * 让审计查询能一眼区分"人干的"与"AI 干的"。
     *
     * <p>⚠️ 日志失败**不影响**已完成的处置（与 {@code OperationLogAspect} 同一原则）。
     */
    private void recordAuditLog(Long operatorId, String action, String targetType,
                                Long targetId, String reason,
                                String beforeStatus, String afterStatus, String result) {
        try {
            OperationLog entry = new OperationLog();
            boolean system = operatorId == null || operatorId <= 0;
            entry.setOperatorId(system ? 0L : operatorId);
            if (system) {
                entry.setOperatorRole("system");
            } else {
                var user = UserContext.get();
                entry.setOperatorRole(user == null ? "auditor" : user.getRole());
            }
            entry.setAction(action);
            entry.setTargetType(targetType);
            entry.setTargetId(targetId);
            entry.setReason(reason);
            // 快照只记变更字段（不抄内容全文 —— 长期留存表不该让被屏蔽内容永久可读）
            entry.setBeforeSnapshot("{\"status\":\"" + beforeStatus + "\"}");
            entry.setAfterSnapshot("{\"status\":\"" + afterStatus + "\",\"result\":\"" + result + "\"}");
            operationLogService.record(entry);
        } catch (Exception e) {
            log.error("⭐ 写审核操作日志失败（不影响处置本身）：action={}, {}#{}",
                    action, targetType, targetId, e);
        }
    }

    /**
     * 按 {@code result} 执行处置，返回处置后的内容状态。
     *
     * <p><b>⭐ 处置动作与内容状态的映射</b>（文档 3.8.3）：
     * <table border="1">
     *   <tr><th>result</th><th>内容</th><th>作者侧</th></tr>
     *   <tr><td>{@code pass}</td><td>恢复 {@code published}（待审内容变可见）</td><td>无影响</td></tr>
     *   <tr><td>{@code limit}</td><td>{@code published}（内容可见）</td><td>用户 {@code limited}，新内容不进列表</td></tr>
     *   <tr><td>{@code block}</td><td>{@code blocked}</td><td>列表移除，作者本人仍可见</td></tr>
     *   <tr><td>{@code ban}</td><td>{@code blocked} + 用户 {@code muted}/{@code banned}</td><td>无法发帖/评论</td></tr>
     * </table>
     *
     * <p><b>⚠️ 关于 {@code limit} 的实现取舍</b>：{@code post.status} 的取值集合里
     * <b>没有 {@code limited}</b>（见《接口文档.md》1.4 与 schema 注释），
     * 因此本项目把"限流"落在<b>用户级</b>（{@code user.status = 'limited'}），
     * 内容本身保持可见。<b>按内容粒度的"不进首页列表"需要给 post 增加标记列</b>，
     * 属于表结构变更，未在本次实现 —— 已在接口文档中如实记录。
     *
     * <p><b>⭐ TTL 重算（BR-061）</b>：屏蔽时把 {@code destroy_at} 置空以<b>暂停计时</b>
     * （审核证据不能被 TTL 销毁）；恢复发布时按原 {@code ttl_seconds} 重新计算。
     */
    private String applyDisposition(AuditTask task, String result, Integer banDays,
                                    AuditReason reason, String reasonDetail) {
        if (!TARGET_POST.equals(task.getTargetType())) {
            // 评论的处置：只改评论状态（评论没有 TTL、没有图片）
            if (TARGET_COMMENT.equals(task.getTargetType())) {
                Comment comment = commentMapper.selectById(task.getTargetId());
                if (comment != null) {
                    comment.setStatus(commentStatusFor(result));
                    commentMapper.updateById(comment);
                }
                if ("ban".equals(result)) {
                    applyBanToAuthor(task, banDays, reason, reasonDetail);
                }
                return comment == null ? null : comment.getStatus();
            }
            return null;
        }

        Post post = postMapper.selectById(task.getTargetId());
        if (post == null) {
            // ⭐ 内容已不存在（被作者删除）：任务照样标记完成，只是没有内容可改。
            //    否则这条任务会永远停在队列里，无人能清掉。
            log.warn("审核处置时内容不存在（可能已被作者删除）：taskId={}, postId={}",
                    task.getId(), task.getTargetId());
            return null;
        }

        String newStatus = post.getStatus();
        LocalDateTime newDestroyAt = post.getDestroyAt();

        switch (result) {
            case "pass" -> {
                // 待审/已屏蔽的内容恢复可见
                if ("pending".equals(post.getStatus()) || "blocked".equals(post.getStatus())) {
                    newStatus = "published";
                }
                // ⭐ 恢复发布时重算 TTL（此前因屏蔽被置空 = 暂停计时）
                newDestroyAt = recalcDestroyAt(post, post.getCreatedAt());
            }
            case "limit" -> {
                if ("pending".equals(post.getStatus())) {
                    newStatus = "published";
                }
                newDestroyAt = recalcDestroyAt(post, post.getCreatedAt());
                // ⭐ 内容级"不进首页列表"需要 post 增加标记列（本表没有）——
                //    因此落在用户级：该用户被限流
                applyLimitToAuthor(post);
            }
            case "block" -> {
                newStatus = "blocked";
                // ⭐ 暂停 TTL：审核证据不能被 TTL 销毁（BR-061）
                newDestroyAt = null;
            }
            case "ban" -> {
                newStatus = "blocked";
                newDestroyAt = null;
                applyBanToAuthor(task, banDays, reason, reasonDetail);
            }
            default -> log.warn("未知处置结果：{}", result);
        }

        // ⭐⭐⭐ 必须用 UpdateWrapper 显式 set，**不能用 updateById**：
        //    MyBatis-Plus 的 updateById 默认策略是 FieldStrategy.NOT_NULL ——
        //    **值为 null 的字段会被直接跳过、不写进 SQL**。
        //    于是 `post.setDestroyAt(null)` 看起来"暂停了 TTL"，
        //    实际库里 destroy_at 原封不动，内容仍会被 TTL 任务销毁。
        //    这类"赋值成功、却没落库"的问题不会报错，只能靠测试发现
        //    （本类第一版就是这样，block 用例直接失败）。
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, post.getId())
                .set(Post::getStatus, newStatus)
                .set(Post::getDestroyAt, newDestroyAt));
        return newStatus;
    }

    /** 评论状态映射：只有 {@code block}/{@code ban} 让评论不可见 */
    private String commentStatusFor(String result) {
        return switch (result) {
            case "pass", "limit" -> "published";
            default -> "blocked";
        };
    }

    /**
     * 重算 {@code destroy_at}。
     *
     * <p>{@code ttl_seconds = 0} 表示永不过期（配置为"不销毁"），此时返回 {@code null}。
     */
    private LocalDateTime recalcDestroyAt(Post post, LocalDateTime base) {
        Integer ttl = post.getTtlSeconds();
        if (ttl == null || ttl <= 0) {
            return null;
        }
        LocalDateTime from = base == null ? LocalDateTime.now() : base;
        return from.plusSeconds(ttl);
    }

    /** 对内容作者执行禁言/封禁 */
    private void applyBanToAuthor(AuditTask task, Integer banDays,
                                  AuditReason reason, String reasonDetail) {
        Post post = TARGET_POST.equals(task.getTargetType())
                ? postMapper.selectById(task.getTargetId()) : null;
        Long ownerId = post != null && post.getAnonymousIdentityId() != null
                ? authService.ownerIdOfPost(post.getId())
                : ownerIdOf(task);
        if (ownerId == null) {
            log.warn("⭐ 无法确定内容作者，跳过账号处置（内容处置已完成）：taskId={}", task.getId());
            return;
        }
        String reasonText = composeReason(reason.getCode(), reasonDetail);
        int days = banDays == null ? 0 : banDays;
        // ⭐⭐ 委托给 UserSanctionService —— 本类**不持有 UserMapper**，
        //    这是「审核端零身份泄露」最硬的一道防线（拿不到 user 表就写不出泄露代码）。
        //    把"改账号状态"关进一个职责单一的服务，比给审核模块开白名单好得多：
        //    白名单一开，将来往审核服务里塞任何 user 查询都不会再被测试拦住。
        if (days == 0) {
            userSanctionService.banPermanently(ownerId, reasonText);
        } else {
            userSanctionService.mute(ownerId, days, reasonText);
        }
    }

    /**
     * 对该内容的作者执行限流（{@code user.status = 'limited'}）。
     *
     * <p><b>⚠️ 为什么限流落在"用户级"</b>：{@code post.status} 的取值集合里
     * <b>没有 {@code limited}</b>（见《接口文档.md》1.4 与 schema 注释）。
     * 按内容粒度的"不进首页列表"需要给 post 增加标记列 —— 属于表结构变更，本次未做。
     * 因此这里限流的是<b>账号</b>，内容本身仍可见。已在接口文档中如实记录该取舍。
     */
    private void applyLimitToAuthor(Post post) {
        if (post.getAnonymousIdentityId() == null) {
            return;
        }
        Long ownerId = authService.ownerIdOfPost(post.getId());
        if (ownerId == null) {
            return;
        }
        userSanctionService.limit(ownerId);
    }

    /**
     * 通知作者（{@code notification.type = 'audit'}）。
     *
     * <p><b>⭐⭐ 通知失败不让处置回滚</b>：处置是终局动作 ——
     * 不能因为通知表故障就把违规内容留在线上。
     * 因此 catch 住异常，返回 {@code false}，<b>由前端提示"未通知到，请人工补通知"</b>。
     *
     * <p><b>⭐ 通知内容必须含理由</b>（BR-033）：作者必须知道"为什么"。
     * 不含理由的处置是治理机制里最伤信任的做法。
     *
     * <p><b>⚠️ 通知里不能出现任何他人身份信息</b>（{@code notification.content} 的
     * schema 注释已写明）—— 它只说"你的内容被屏蔽了，原因：…"。
     */
    private boolean notifyAuthor(AuditTask task, String result, Integer banDays,
                                 AuditReason reason, String reasonDetail) {
        try {
            Long ownerId = ownerIdOf(task);
            if (ownerId == null) {
                log.warn("⭐ 无法确定作者，通知未发送（处置已完成）：taskId={}", task.getId());
                return false;
            }
            String reasonText = reason.getName()
                    + (reasonDetail == null || reasonDetail.isBlank() ? "" : "（" + reasonDetail + "）");

            String title;
            String content;
            switch (result) {
                case "pass" -> {
                    title = "你的内容已通过审核";
                    content = "你发布的内容已通过审核，现已正常展示。";
                }
                case "limit" -> {
                    title = "你的内容已被限流";
                    content = "你发布的内容已被限流，暂时不会出现在首页列表中。原因：" + reasonText;
                }
                case "block" -> {
                    title = "你的内容已被屏蔽";
                    content = "你发布的内容已被屏蔽。原因：" + reasonText;
                }
                default -> {
                    int days = banDays == null ? 0 : banDays;
                    title = days == 0 ? "你的账号已被封禁" : "你的账号已被禁言 " + days + " 天";
                    content = days == 0
                            ? "你的账号已被永久封禁，仅可登录查看。原因：" + reasonText
                            : "你的账号已被禁言 " + days + " 天，期间无法发布内容。原因：" + reasonText;
                }
            }

            Notification n = new Notification();
            n.setUserId(ownerId);
            n.setType("audit");
            n.setTitle(title);
            n.setContent(content);
            n.setTargetType(task.getTargetType());
            n.setTargetId(task.getTargetId());
            n.setIsRead(false);
            notificationMapper.insert(n);
            return true;
        } catch (Exception e) {
            log.error("⭐ 处置后通知作者失败（处置已完成，不回滚）：taskId={}", task.getId(), e);
            return false;
        }
    }

    // ==================================================================================
    //  处置参数校验与理由编解码
    // ==================================================================================

    /**
     * 组装存库的理由文本：{@code reasonCode|reasonDetail}。
     *
     * <p><b>⭐ 为什么把 code 与 detail 存在同一列</b>：{@code audit_task.reason}
     * 只有一列（{@code VARCHAR(500)}）。用 {@code |} 分隔可让详情页拆开回显，
     * 且 code 在首位便于按理由统计（{@code LIKE 'abuse|%'}）。
     *
     * <p><b>⚠️ 分隔符用 {@code |} 而不是中文标点</b>：admin 可能输入全角字符，
     * 用 ASCII 分隔符更不易与内容冲突。
     */
    private String composeReason(String code, String detail) {
        String d = detail == null ? "" : detail.replace("|", "/");
        return d.isEmpty() ? code : code + "|" + d;
    }

    /** 拆分 {@code reason} 为 {@code [code, detail]} */
    private String[] splitReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return new String[]{null, null};
        }
        int idx = reason.indexOf('|');
        if (idx < 0) {
            return new String[]{reason, null};
        }
        String detail = reason.substring(idx + 1);
        return new String[]{reason.substring(0, idx), detail.isBlank() ? null : detail};
    }

    private String normalizeResult(String result) {
        if (result == null || result.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择处置结果");
        }
        String v = result.trim();
        if (AuditResult.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "处置结果只能是 pass / limit / block / ban");
        }
        return v;
    }

    private AuditReason requireValidReason(String code) {
        if (code == null || code.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择处置理由");
        }
        AuditReason reason = AuditReason.fromCode(code.trim());
        if (reason == null) {
            // ⭐ 指明"可用取值"：审核员看到的错误提示要能自我纠正
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "处置理由取值非法：" + code.trim() + "（见 GET /audit/reasons）");
        }
        return reason;
    }

    /**
     * 校验并归一化禁言天数 —— <b>跨字段条件约束</b>，注解做不到，只能在这里做。
     *
     * <p>规则：{@code result = ban} 时必填，取值 0（永久）或 1~365；
     * 非 {@code ban} 时忽略该字段（避免"通过审核却顺手填了天数"造成误解）。
     */
    private Integer normalizeBanDays(String result, Integer banDays) {
        if (!"ban".equals(result)) {
            return null;
        }
        if (banDays == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "封禁时必须指定禁言天数（0 表示永久）");
        }
        if (banDays < 0 || banDays > 365) {
            throw new BizException(ErrorCode.PARAM_ERROR, "禁言天数只能是 0（永久）或 1~365");
        }
        return banDays;
    }

    // ==================================================================================
    //  3.8.4 处置理由模板
    // ==================================================================================

    /**
     * 处置理由模板列表。
     *
     * <p><b>⭐ 数据源就是 {@code AuditReason} 枚举</b> —— 与处置校验
     * （{@code handleTask} 里的 {@code requireValidReason}）<b>是同一份定义</b>。
     *
     * <p><b>⚠️ 这一点很重要</b>：如果接口返回的模板与处置时接受的编码来自两处，
     * 就会出现「面板上能选的理由，提交时却报非法」这种最难查的问题 ——
     * 而它<b>不会让任何测试失败</b>（两边各自都"对"）。
     * 共用枚举从结构上消除了这种可能。
     *
     * <p><b>⚠️ 顺序即 {@code AuditReason.values()} 的声明顺序</b>：
     * 常规理由在前、{@code pointing}（点名挂人，合规红线）与 {@code other} 在后，
     * 是刻意安排的 —— 审核员扫一眼就能找到红线项，不必在列表里找。
     */
    @Override
    public List<AuditReasonResponse> listReasons() {
        AuditReason[] all = AuditReason.values();
        List<AuditReasonResponse> list = new ArrayList<>(all.length);
        for (AuditReason r : all) {
            list.add(new AuditReasonResponse(r.getCode(), r.getName()));
        }
        return list;
    }
}
