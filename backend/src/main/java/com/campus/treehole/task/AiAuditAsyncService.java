package com.campus.treehole.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.ai.AiAuditResult;
import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.ContentAuditClient;
import com.campus.treehole.config.AsyncConfig;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.mapper.AiLabelMapper;
import com.campus.treehole.mapper.AuditTaskMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 内容识别的**异步执行体**（《开发流程文档.md》阶段五任务 2）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么单独一个类，而不是在 {@code AiAuditServiceImpl} 里加 {@code @Async}</h2>
 *
 * <p>这是 Spring AOP 的经典陷阱：<b>{@code @Async} 与 {@code @Transactional} 一样，
 * 靠代理生效。在同一个类里自调用（{@code this.audit(...)}）</b>不会经过代理，
 * <b>注解完全失效</b> —— 方法会同步执行，而<b>不会有任何报错</b>。
 *
 * <p>表现就是"我明明加了 {@code @Async}，为什么发帖还是慢了 5 秒"。
 * 拆成两个 Bean 后，调用必然跨代理，<b>从结构上消除这个陷阱</b>。
 *
 * <h2>⭐⭐⭐ 本类做三件事，顺序不能变</h2>
 *
 * <ol>
 *   <li><b>识别</b>：调 {@code ContentAuditClient}（失败返回 null，直接降级返回）</li>
 *   <li><b>落识别结果</b>：写 {@code ai_label}（供 {@code GET /ai/labels} 查询、
 *       供管理端标记误判）。<b>无论是否达到阈值都写</b> —— 它是"识别过什么"的事实记录</li>
 *   <li><b>达阈值则补建审核任务</b>：{@code audit_task.source='ai'}，靠
 *       {@code uk_target_source} 唯一索引防重复</li>
 * </ol>
 *
 * <p><b>⚠️ 整段包在 try-catch 里</b>：这是异步线程，异常抛出去只会进
 * {@code AsyncUncaughtExceptionHandler} 打条日志，<b>没有任何补偿机会</b>；
 * 而中途失败也不该影响已经写好的部分（例如识别成功但建任务失败时，标签仍然有用）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiAuditAsyncService {

    private static final String TARGET_POST = "post";
    private static final String TARGET_COMMENT = "comment";

    /** 风险分达到该值直接给 urgent（肉眼可见的违规，不该等人工慢慢排队） */
    private static final double URGENT_SCORE = 0.9;

    /** 达到该值给 high */
    private static final double HIGH_SCORE = 0.8;

    /** urgent 任务的超时提醒时间（文档 FR-AUDIT-009：15 分钟） */
    private static final int URGENT_DEADLINE_MINUTES = 15;

    private final ContentAuditClient contentAuditClient;
    private final AiProperties properties;
    private final AiLabelMapper aiLabelMapper;
    private final AuditTaskMapper auditTaskMapper;

    /**
     * ⭐ 用于"AI 自动处置"（3.10）：风险分达到 auto-block 阈值时，发布后立即限制内容。
     *
     * <p><b>处置逻辑不复制到本类</b>：统一走 {@code AuditService.autoBlockByAi}，
     * 这样"四档处置 / TTL 暂停 / 通知作者 / 审计留痕"只有一份实现。
     */
    private final com.campus.treehole.service.AuditService auditService;

    /**
     * 异步识别一条内容。
     *
     * <p><b>⭐ 注意返回类型是 {@code void}</b>：调用方不等待结果，
     * 也就不该关心结果。<b>需要结果的地方（如暖心回复）应该用另一个方法</b>，
     * 而不是把这个方法改成有返回值 —— 那会让调用方又变回"等 AI"。
     */
    @Async(AsyncConfig.AI_EXECUTOR)
    public void audit(String targetType, Long targetId, String content) {
        if (targetId == null || content == null || content.isBlank()) {
            return;
        }
        // ⭐ 没配 Key 就别发请求：否则每次发帖都会打一次必然 401 的 HTTP，
        //    既浪费时间又在日志里堆"降级"告警（和 AiReplyGenerator 的处理保持一致）。
        //    这也让 application-local.yml 里"只填 Key 即可启用"的约定真正成立。
        if (!properties.hasApiKey()) {
            log.debug("[AI跳过] 未配置 api-key，本条内容只走敏感词结果：{}#{}", targetType, targetId);
            return;
        }
        try {
            // ---- 1. 识别 ----
            AiAuditResult result = contentAuditClient.audit(content);
            if (result == null) {
                // ⭐ 客户端返回 null = 降级（超时/失败/无额度）。
                //    这里**不写 ai_label、不建任务**：写一条 "riskScore=0" 的假记录
                //    会让管理端误以为"AI 认为这条内容安全"，那是**伪造结论**。
                log.info("[AI降级] 识别不可用，本条内容仅走敏感词结果：{}#{}", targetType, targetId);
                return;
            }

            // ---- 2. 落识别结果（无论是否达阈值）----
            saveLabel(targetType, targetId, result);

            // ---- 3. 达阈值则补建审核任务 ----
            double threshold = properties.getAuditThreshold();
            if (result.riskScore() < threshold) {
                log.debug("[AI识别] 风险分 {}(< 阈值 {})，不建审核任务：{}#{}",
                        result.riskScore(), threshold, targetType, targetId);
                return;
            }
            createAuditTaskIfAbsent(targetType, targetId, result);

            // ---- 4. ⭐ 严重级别：自动处置（3.10 补充）----
            //    0.7~0.9 只建任务（内容仍可见，交人工判断）；
            //    ≥ 0.9 视为"不能等"，发布后立即限制，并保留任务供**复核**。
            //    ⚠️ 自动处置失败不能影响已经落库的识别结果与任务（内层再 catch）。
            if (properties.isAutoBlockEnabled()
                    && result.riskScore() >= properties.effectiveAutoBlockThreshold()) {
                try {
                    boolean blocked = auditService.autoBlockByAi(
                            targetType, targetId, result.riskScore());
                    if (!blocked) {
                        log.info("[AI自动处置] 跳过（内容已不可见或类型不支持）：{}#{}", targetType, targetId);
                    }
                } catch (Exception e) {
                    log.error("[AI自动处置] 执行失败（不影响识别结果与任务）：{}#{}", targetType, targetId, e);
                }
            }

        } catch (Exception e) {
            // ⭐ 异步任务的异常必须在这里吞掉并记全栈：
            //    抛出去只会进 AsyncUncaughtExceptionHandler，而那时**上下文（targetId）已经丢了**
            log.error("[AI识别] 执行失败（不影响内容本身）：{}#{}", targetType, targetId, e);
        }
    }

    /**
     * 写入 / 更新识别结果（{@code ai_label}）。
     *
     * <p><b>⭐⭐ 为什么是 upsert 而不是 insert</b>：{@code ai_label} 有
     * {@code uk_target(target_type, target_id)}（一条内容只保留最新识别结果）。
     * 帖子被编辑后重新识别时，若用普通 insert 会**抛唯一键冲突** ——
     * 而那是异步线程里，表现为"编辑过的帖子再也拿不到新的识别结果"。
     */
    private void saveLabel(String targetType, Long targetId, AiAuditResult result) {
        String labelsJson = toLabelsJson(result.labels());
        BigDecimal score = BigDecimal.valueOf(result.riskScore())
                .setScale(4, RoundingMode.HALF_UP);
        aiLabelMapper.upsert(targetType, targetId, properties.getProvider(), score,
                labelsJson, result.emotion());
    }

    /**
     * 把标签列表转成 {@code ai_label.labels} 的 JSON 形态。
     *
     * <p>形如 {@code [{"label":"abuse"},{"label":"ad"}]}。
     *
     * <p><b>⚠️ 为什么没有每个标签的分数</b>：本项目用 DeepSeek 做分类
     * （不是专用内容安全 API），模型只输出"命中了哪些类别"，
     * <b>没有逐标签置信度</b>。硬编一个分数等于编数据 ——
     * 管理端详情页的解析已兼容"无 score"的形态。
     */
    private String toLabelsJson(List<String> labels) {
        if (labels == null || labels.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            // ⚠️ 标签来自模型输出，仍做转义，避免脏字符破坏 JSON
            sb.append("{\"label\":\"")
                    .append(labels.get(i).replace("\\", "\\\\").replace("\"", "\\\""))
                    .append("\"}");
        }
        return sb.append(']').toString();
    }

    /**
     * 达阈值时补建审核任务。
     *
     * <p><b>⭐⭐ 幂等靠唯一索引 {@code uk_target_source(post_id, source)}</b>，
     * 不靠"先查后插"：同一内容被识别两次（编辑后重新识别、或并发识别）时，
     * "先查后插"两边都可能查到"不存在"然后都去插 —— 后一个抛唯一键冲突。
     * 这里改成<b>先查（便宜且能避免无谓异常）+ 插入时兜住冲突</b>，
     * 两者都在的情况下行为仍然正确。
     *
     * <p><b>⚠️ 若该内容已有敏感词任务（{@code source='word'}）</b>：
     * 唯一索引是 {@code (target_type, target_id, source)}，所以
     * AI 任务会**另建一条** —— 这是刻意的：
     * <b>两条任务来自两条不同的判据，审核员需要分别看到</b>"词库拦了它"与"AI 认为它有问题"。
     * 合并成一条会丢掉"AI 也认为有问题"这个信息。
     */
    private void createAuditTaskIfAbsent(String targetType, Long targetId, AiAuditResult result) {
        AuditTask existing = auditTaskMapper.selectOne(new LambdaQueryWrapper<AuditTask>()
                .eq(AuditTask::getTargetType, targetType)
                .eq(AuditTask::getTargetId, targetId)
                .eq(AuditTask::getSource, "ai")
                .last("LIMIT 1"));
        if (existing != null) {
            log.debug("[AI识别] 已有 AI 审核任务，跳过：{}#{}", targetType, targetId);
            return;
        }

        String priority = priorityOf(result.riskScore());
        AuditTask task = new AuditTask();
        task.setTargetType(targetType);
        task.setTargetId(targetId);
        task.setSource("ai");
        task.setPriority(priority);
        task.setMachineScore(BigDecimal.valueOf(result.riskScore()).setScale(4, RoundingMode.HALF_UP));
        task.setStatus("pending");
        if ("urgent".equals(priority)) {
            // ⭐ urgent 才有截止时间（FR-AUDIT-009：15 分钟未处理提醒）
            task.setDeadlineAt(LocalDateTime.now().plusMinutes(URGENT_DEADLINE_MINUTES));
        }
        try {
            auditTaskMapper.insert(task);
            log.info("[AI识别] 已补建审核任务：{}#{}，风险分={}, 优先级={}",
                    targetType, targetId, result.riskScore(), priority);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // ⭐ 并发识别时后一个插入会撞 uk_target_source —— 这是**正确结果**，不是错误
            log.debug("[AI识别] 任务已由并发流程创建，忽略：{}#{}", targetType, targetId);
        }
    }

    /** 风险分 → 优先级（阈值以上的三档细分） */
    private String priorityOf(double riskScore) {
        if (riskScore >= URGENT_SCORE) {
            return "urgent";
        }
        if (riskScore >= HIGH_SCORE) {
            return "high";
        }
        return "medium";
    }
}
