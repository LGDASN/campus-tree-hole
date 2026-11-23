package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.dto.request.ReportRequest;
import com.campus.treehole.dto.response.ReportReasonResponse;
import com.campus.treehole.dto.response.ReportSubmitResponse;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.Report;
import com.campus.treehole.enums.AuditPriority;
import com.campus.treehole.enums.ReportReason;
import com.campus.treehole.mapper.AuditTaskMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.ReportMapper;
import com.campus.treehole.service.ReportService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 举报服务实现（《接口文档.md》3.6）。
 *
 * <p><b>⭐⭐ 本类不注入 {@code UserMapper}</b>：举报处理不需要查举报人资料，
 * 也就不该有能力查到 —— 与审核模块同一条纪律。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    private final ReportMapper reportMapper;
    private final AuditTaskMapper auditTaskMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final CacheUtil cacheUtil;
    private final ObjectMapper objectMapper;
    private final com.campus.treehole.config.SystemParams systemParams;

    /** 举报频率上限：30 次/小时 */
    private static final long REPORT_LIMIT_PER_HOUR = 30;

    /** 举报数达到该阈值时，审核任务优先级升一级 */
    private static final int ESCALATE_REPORT_COUNT = 5;

    /** 心理援助文案（由后端给，避免前端写死后渠道变更仍显示旧号码） */
    private static final String SELF_HARM_HELP_TEXT =
            "如果你或你身边的人正在经历难以承受的时刻，请一定联系学校心理健康教育中心，"
                    + "或拨打全国24小时心理援助热线 12356。"
                    + "你不需要一个人扛着，寻求帮助是很勇敢的事。";

    private static final String TARGET_POST = "post";
    private static final String TARGET_COMMENT = "comment";

    // ==================================================================================
    //  3.6.1 举报理由列表
    // ==================================================================================

    @Override
    public List<ReportReasonResponse> listReasons() {
        // ⭐⭐ 排序：按默认优先级从高到低（urgent → high → medium → low）
        //
        // ⚠️ 这与《接口文档.md》3.6.1 示例里的顺序**不完全相同**，是有意为之：
        //    示例是"手写的一个合理顺序"，而**按优先级分组**才是可维护的规则 ——
        //    ① 将来把某个理由从 high 提到 urgent 时，顺序自动跟着变，不需要改代码；
        //    ② 用户打开弹窗第一眼看到的就是最高危的几类（霸凌 / 自伤 / 隐私 / 涉政），
        //       这正符合「priority 一并返回是为了引导用户选对理由」的设计目的。
        //    同级内保持枚举声明顺序（稳定，便于测试与前端缓存）。
        ReportReason[] all = ReportReason.values();
        List<ReportReason> sorted = new ArrayList<>(Arrays.asList(all));
        sorted.sort(Comparator
                .comparingInt((ReportReason r) -> r.getDefaultPriority().getWeight()).reversed()
                .thenComparingInt(Enum::ordinal));

        List<ReportReasonResponse> list = new ArrayList<>(sorted.size());
        for (ReportReason r : sorted) {
            ReportReasonResponse item = new ReportReasonResponse();
            item.setCode(r.getCode());
            item.setName(r.getLabel());
            item.setPriority(r.getDefaultPriority().getCode());
            // ⭐ self_harm 会触发危机干预：不限制内容、展示心理援助资源（FR-COMP-008）
            item.setCrisisIntervention(r.triggersCrisisIntervention());
            list.add(item);
        }
        return list;
    }

    // ==================================================================================
    //  3.6.2 提交举报
    // ==================================================================================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReportSubmitResponse submitReport(Long reporterId, ReportRequest request) {
        // ⭐⭐⭐ 事务边界（《开发流程文档.md》4.2）：本方法一次要写 3~4 张表 ——
        //    `report` 落库、`post.report_count` 自增、`audit_task` 插入（或合并已有任务）、
        //    达阈值时还要改 `audit_task.priority`。
        //    没有事务时最典型的半截状态是：**举报落库了、审核任务却没建起来** ——
        //    这条举报永远不会出现在审核队列里，而且用户看到的是"举报成功"。
        //
        //    ⚠️ 第 1 步的限流计数走 Redis，不受本事务回滚影响：
        //    即便下面失败回滚，这一次的计数也照算 —— 这是刻意的（限流看的是"尝试次数"）。
        //    ⚠️ DuplicateKeyException（重复举报）在写库第一步就抛出，
        //    此时还没有其它写入，回滚无副作用。
        if (reporterId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        // ---- 1. 频率限制（Redis 不可用时放行：宁可放过也不误拦举报通道）----
        checkRateLimit(reporterId);

        // ---- 2. 校验理由编码 ----
        ReportReason reason = ReportReason.fromCode(request.getReasonCode());
        if (reason == null) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "举报理由取值非法：" + request.getReasonCode() + "（见 GET /reports/reasons）");
        }

        // ---- 3. 校验目标存在且可被举报 ----
        String targetType = request.getTargetType();
        validateTarget(targetType, request.getTargetId());

        // ---- 4. 落库举报（⭐ uk_reporter_target 防同一人反复举报）----
        Report report = new Report();
        report.setReporterId(reporterId);
        report.setTargetType(targetType);
        report.setTargetId(request.getTargetId());
        report.setReasonCode(reason.getCode());
        report.setReasonDetail(request.getReasonDetail());
        report.setEvidenceUrls(toJson(request.getEvidenceUrls()));
        report.setStatus("pending");
        try {
            reportMapper.insert(report);
        } catch (DuplicateKeyException e) {
            // ⭐⭐ uk_reporter_target：同一人对同一目标只能举报一次（BR-031）
            throw new BizException(ErrorCode.DUPLICATE_OPERATION,
                    "你已经举报过这条内容了，我们会尽快处理");
        }

        // ---- 5. 举报计数（仅帖子有该列；计数是"多少人举报过"的信号）----
        long reportCount = 0;
        if (TARGET_POST.equals(targetType)) {
            reportCount = incrementPostReportCount(request.getTargetId());
        }

        // ---- 6. ⭐⭐⭐ 合并靠唯一索引：直接尝试插入任务，冲突即"已有任务" ----
        boolean merged = ensureAuditTask(targetType, request.getTargetId(), reason);

        // ---- 7. 举报数达阈值 → 升级优先级（BR-032 配套）----
        if (merged && reportCount >= ESCALATE_REPORT_COUNT) {
            escalatePriority(targetType, request.getTargetId());
        }

        // ---- 8. ⭐⭐ self_harm：不限制内容，只给求助途径（BR-052）----
        boolean crisis = reason.triggersCrisisIntervention();
        if (crisis) {
            log.warn("【危机干预】收到 self_harm 举报：{}#{}，**不对内容做任何限制**，"
                    + "仅向举报人展示心理援助资源", targetType, request.getTargetId());
        }

        log.info("举报已提交：reportId={}, target={}#{}, reason={}, merged={}, reportCount={}",
                report.getId(), targetType, request.getTargetId(), reason.getCode(), merged, reportCount);

        ReportSubmitResponse resp = new ReportSubmitResponse();
        resp.setReportId(report.getId());
        resp.setStatus(report.getStatus());
        resp.setMerged(merged);
        resp.setCrisisIntervention(crisis);
        resp.setHelpText(crisis ? SELF_HARM_HELP_TEXT : null);
        return resp;
    }

    /**
     * 频率限制：30 次/小时。
     *
     * <p><b>⭐ Redis 不可用时降级放行</b>：举报是治理的<b>入口</b>，
     * 不能因为限流组件故障而让用户<b>举报不了</b>。
     * 宁可放过几次滥用，也不能关掉唯一的求助通道。
     */
    private void checkRateLimit(Long userId) {
        long used = cacheUtil.increment(CacheKeys.rateReport(userId), Duration.ofHours(1));
        if (used == -1) {
            log.warn("[降级] 举报限流不可用（Redis 异常），本次放行：userId={}", userId);
            return;
        }
        if (used > systemParams.getReportRateLimit().getPerHour()) {
            throw new BizException(ErrorCode.RATE_LIMITED, "举报太频繁了，请稍后再试");
        }
    }

    /**
     * 校验目标内容存在且未被销毁/删除。
     *
     * <p><b>⚠️ 为什么"已销毁/已删除"要拒绝</b>：举报一条已经不在的内容没有意义，
     * 而且会让审核员面对一个打不开的目标。给 {@code 20002} 比给"举报成功"更诚实。
     */
    private void validateTarget(String targetType, Long targetId) {
        if (TARGET_POST.equals(targetType)) {
            // ⚠️ selectById 受 @TableLogic 影响：已逻辑删除的帖子会查不到 → 这里正好当"不存在"
            Post post = postMapper.selectById(targetId);
            if (post == null) {
                throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "该内容不存在或已被删除");
            }
            if ("destroyed".equals(post.getStatus())) {
                throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "该内容已销毁，无法举报");
            }
            return;
        }
        if (TARGET_COMMENT.equals(targetType)) {
            Comment comment = commentMapper.selectById(targetId);
            if (comment == null) {
                throw new BizException(ErrorCode.CONTENT_STATUS_INVALID, "该评论不存在或已被删除");
            }
            return;
        }
        throw new BizException(ErrorCode.PARAM_ERROR, "targetType 只能是 post / comment");
    }

    /**
     * 帖子举报计数 +1（原子自增）。
     *
     * <p><b>⚠️ 用 {@code setSql} 让数据库做自增，而不是"读出来 +1 再写回"</b>：
     * 后者在并发下会丢计数（两个举报同时读到 5，都写 6，实际应为 7）。
     *
     * @return 自增后的计数（用于判断是否达升级阈值）
     */
    private long incrementPostReportCount(Long postId) {
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postId)
                .setSql("report_count = report_count + 1"));
        Post updated = postMapper.selectById(postId);
        return updated == null || updated.getReportCount() == null ? 0 : updated.getReportCount();
    }

    /**
     * 确保存在一条 {@code source='report'} 的审核任务。
     *
     * <p><b>⭐⭐⭐ 这就是"合并靠唯一索引"的落地</b>：
     * 不做"先查有没有、没有就插"，而是<b>直接插</b>，
     * 让数据库的 {@code uk_target_source(target_type, target_id, source)} 判断是否重复。
     *
     * <p><b>为什么这样才对</b>：两个用户同时举报同一内容时，
     * "先查后插"的两个事务都可能查不到、然后都插入 → <b>产生两个任务</b>。
     * 而唯一索引会让第二个插入失败 —— <b>插入失败正是"合并成功"的信号</b>。
     *
     * @return {@code true} 表示合并（已有任务）；{@code false} 表示新建了任务
     */
    private boolean ensureAuditTask(String targetType, Long targetId, ReportReason reason) {
        AuditTask task = new AuditTask();
        task.setTargetType(targetType);
        task.setTargetId(targetId);
        task.setSource("report");
        task.setPriority(reason.getDefaultPriority().getCode());
        task.setStatus("pending");
        if (reason.isHighRisk()) {
            // ⭐ 高危举报立即给截止时间（FR-AUDIT-009：15 分钟未处理提醒）
            task.setDeadlineAt(java.time.LocalDateTime.now().plusMinutes(15));
        }
        try {
            auditTaskMapper.insert(task);
            return false;
        } catch (DuplicateKeyException e) {
            return true;
        }
    }

    /**
     * 举报数达阈值时把任务优先级升一级。
     *
     * <p><b>⭐ 为什么要有这个</b>：单条举报可能是私人恩怨，
     * 但<b>5 个不同用户都举报同一条内容</b>时，它大概率真的有问题 ——
     * 让"举报数"能推动队列位置，而不是永远按理由的默认优先级排队。
     *
     * <p><b>⚠️ 只在"合并"时调用</b>：新建任务时优先级已由理由决定，
     * 不需要再升（否则第一次举报就直接跳级）。
     *
     * <p><b>⚠️ 只升一级、封顶 urgent</b>：无限制升级会让一条热门内容因举报数多而长期霸占队首，
     * 把真正紧急的霸凌/自伤内容挤下去。
     */
    private void escalatePriority(String targetType, Long targetId) {
        AuditTask task = auditTaskMapper.selectOne(new LambdaQueryWrapper<AuditTask>()
                .eq(AuditTask::getTargetType, targetType)
                .eq(AuditTask::getTargetId, targetId)
                .eq(AuditTask::getSource, "report")
                .last("LIMIT 1"));
        if (task == null) {
            return;
        }
        AuditPriority current = AuditPriority.fromCode(task.getPriority());
        if (current == null || current.isUrgent()) {
            return;   // 已是最高档，无需升级
        }
        AuditPriority next = nextLevel(current);
        auditTaskMapper.update(null, new LambdaUpdateWrapper<AuditTask>()
                .eq(AuditTask::getId, task.getId())
                .ne(AuditTask::getPriority, "urgent")   // ⭐ 并发下不覆盖别人已经升到的 urgent
                .set(AuditTask::getPriority, next.getCode()));
        log.info("举报数达阈值，任务优先级升级：taskId={}, {} → {}", task.getId(),
                current.getCode(), next.getCode());
    }

    /** 取高一级的优先级（low → medium → high → urgent） */
    private AuditPriority nextLevel(AuditPriority current) {
        return switch (current) {
            case LOW -> AuditPriority.MEDIUM;
            case MEDIUM -> AuditPriority.HIGH;
            case HIGH, URGENT -> AuditPriority.URGENT;
        };
    }

    /** 证据 URL 列表序列化为 JSON（null / 空列表都存 null，避免存 "[]" 这种无意义值） */
    private String toJson(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(urls);
        } catch (Exception e) {
            // ⚠️ 证据序列化失败不该让举报提交失败 —— 举报本身比截图更重要
            log.warn("证据 URL 序列化失败，本次不保存证据：{}", e.getMessage());
            return null;
        }
    }
    // ==================================================================================
    //  3.6.3 我的举报
    // ==================================================================================

    /** 每页默认 / 最大条数（举报是低频操作，50 条足够翻完） */
    private static final int DEFAULT_SIZE = 10;
    private static final int MAX_SIZE = 50;

    @Override
    public com.campus.treehole.common.result.CursorResult<com.campus.treehole.dto.response.ReportItemResponse> listMyReports(
            Long reporterId, String status, Long cursor, Integer size) {
        if (reporterId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        String st = normalizeStatus(status);
        int pageSize = normalizeSize(size);
        Long cursorId = normalizeCursor(cursor);

        LambdaQueryWrapper<Report> wrapper = new LambdaQueryWrapper<Report>()
                // ⭐⭐ 只查自己的：reporter_id 来自登录态，绝不接受客户端传入
                //    （否则任何人都能翻别人的举报记录 —— 那会直接暴露"谁举报了什么"）
                .eq(Report::getReporterId, reporterId);
        if (st != null) {
            wrapper.eq(Report::getStatus, st);
        }
        if (cursorId != null) {
            wrapper.lt(Report::getId, cursorId);
        }
        wrapper.orderByDesc(Report::getId);
        // ⭐ 多取一条判断 hasMore（CursorResult.of 要求传未截断的完整列表）
        wrapper.last("LIMIT " + (pageSize + 1));

        List<Report> reports = reportMapper.selectList(wrapper);
        if (reports.isEmpty()) {
            return com.campus.treehole.common.result.CursorResult.empty();
        }

        List<com.campus.treehole.dto.response.ReportItemResponse> items = new ArrayList<>(reports.size());
        for (Report r : reports) {
            com.campus.treehole.dto.response.ReportItemResponse item =
                    new com.campus.treehole.dto.response.ReportItemResponse();
            item.setReportId(r.getId());
            item.setTargetType(r.getTargetType());
            item.setTargetId(r.getTargetId());
            item.setReasonCode(r.getReasonCode());
            item.setReasonName(reasonNameOf(r.getReasonCode()));
            item.setStatus(r.getStatus());
            item.setStatusName(statusNameOf(r.getStatus()));
            // ⭐⭐⭐ 只给"对内容的处理结论"，不给"对人的处罚"（FR-REPORT-004）
            //    数据库里 handle_result 的列注释已明确它"不含被举报方隐私细节"，
            //    这里原样返回，**不额外去查 audit_task 的 result/reason**（那会泄露处置力度）
            item.setHandleResult(r.getHandleResult());
            item.setHandledAt(r.getHandledAt());
            item.setCreatedAt(r.getCreatedAt());
            items.add(item);
        }
        return com.campus.treehole.common.result.CursorResult.of(
                items, pageSize, com.campus.treehole.dto.response.ReportItemResponse::getReportId);
    }

    /** 理由名称；未知编码原样返回（历史数据兼容，不抛异常） */
    private String reasonNameOf(String code) {
        ReportReason r = ReportReason.fromCode(code);
        return r == null ? code : r.getLabel();
    }

    /** 状态名称；未知状态原样返回 */
    private String statusNameOf(String code) {
        com.campus.treehole.enums.ReportStatus s =
                com.campus.treehole.enums.ReportStatus.fromCode(code);
        return s == null ? code : s.getLabel();
    }

    /** 校验状态筛选值；非法一律报错（静默忽略会让用户以为"我的举报里就这些"） */
    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String v = status.trim();
        if (com.campus.treehole.enums.ReportStatus.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "status 只能是 pending / processing / valid / invalid / duplicate");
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