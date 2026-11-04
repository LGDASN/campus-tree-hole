package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.AuditTaskResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.Report;
import com.campus.treehole.enums.AuditPriority;
import com.campus.treehole.enums.AuditSource;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.AuditTaskMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.PostImageMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.ReportMapper;
import com.campus.treehole.service.AuditService;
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
}
