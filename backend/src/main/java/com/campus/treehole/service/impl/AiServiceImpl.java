package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.AiLabelResponse;
import com.campus.treehole.dto.response.AiLabelVO;
import com.campus.treehole.entity.AiLabel;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.mapper.AiLabelMapper;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.AiReplyMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.service.AiService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 识别结果服务实现（《接口文档.md》3.10.1 / 3.10.2）。
 *
 * <p><b>⭐⭐ 本类不注入 {@code UserMapper}</b> —— 与审核模块同一条纪律（审核端零身份泄露）。
 * 需要昵称时从 {@code anonymous_identity} 读 {@code display_name}，
 * <b>不读它的 {@code user_id} 列</b>。拿不到 user 表，就写不出泄露代码。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiServiceImpl implements AiService {

    private final AiLabelMapper aiLabelMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final AnonymousIdentityMapper identityMapper;
    private final ObjectMapper objectMapper;
    private final com.campus.treehole.ai.AiProperties aiProperties;
    /** 真实识别客户端：试跑接口直接调它，走的是与线上完全相同的链路 */
    private final com.campus.treehole.ai.ContentAuditClient contentAuditClient;
    /** 底层 chat 调用：连通性自检需要一次真实往返 */
    private final com.campus.treehole.ai.impl.DeepSeekChatApi deepSeekChatApi;
    /** 暖心回复统计 */
    private final AiReplyMapper aiReplyMapper;

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    /** 摘要长度（列表页只需扫一眼判断"这条判得对不对"） */
    private static final int PREVIEW_LENGTH = 50;

    private static final String TARGET_POST = "post";
    private static final String TARGET_COMMENT = "comment";

    // ==================================================================================
    //  3.10.1 识别结果列表
    // ==================================================================================

    @Override
    public CursorResult<AiLabelResponse> listLabels(BigDecimal minScore, BigDecimal maxScore,
                                                    Boolean falsePositive, Long cursor, Integer size) {
        BigDecimal min = validateScore(minScore, "minScore");
        BigDecimal max = validateScore(maxScore, "maxScore");
        // ⭐ 区间颠倒要报错而不是返回空列表：审核员传反了却看到"没有数据"，
        //    会以为"这段时间 AI 一条都没判过"，而不是"我参数传错了"
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "minScore 不能大于 maxScore");
        }
        int pageSize = validateSize(size);
        Long cursorId = validateCursor(cursor);

        LambdaQueryWrapper<AiLabel> wrapper = new LambdaQueryWrapper<>();
        if (min != null) {
            wrapper.ge(AiLabel::getRiskScore, min);
        }
        if (max != null) {
            wrapper.le(AiLabel::getRiskScore, max);
        }
        if (falsePositive != null) {
            wrapper.eq(AiLabel::getIsFalsePositive, falsePositive);
        }
        if (cursorId != null) {
            wrapper.lt(AiLabel::getId, cursorId);
        }
        wrapper.orderByDesc(AiLabel::getId);
        // ⭐ 多取一条用于判断 hasMore（CursorResult.of 要求传入未截断的完整列表）
        wrapper.last("LIMIT " + (pageSize + 1));

        List<AiLabel> labels = aiLabelMapper.selectList(wrapper);
        if (labels.isEmpty()) {
            return CursorResult.empty();
        }

        // ---- 批量加载内容与昵称（⭐ 不写 JOIN、不做 N+1）----
        Context ctx = loadContext(labels);
        List<AiLabelResponse> items = new ArrayList<>(labels.size());
        for (AiLabel label : labels) {
            items.add(toResponse(label, ctx));
        }
        return CursorResult.of(items, pageSize, AiLabelResponse::getLabelId);
    }

    /** 一页数据所需的上下文，批量查好后归并 */
    private static final class Context {
        final Map<Long, Post> posts = new HashMap<>();
        final Map<Long, Comment> comments = new HashMap<>();
        final Map<Long, String> displayNameByIdentity = new HashMap<>();
    }

    private Context loadContext(List<AiLabel> labels) {
        Context ctx = new Context();
        Set<Long> postIds = new HashSet<>();
        Set<Long> commentIds = new HashSet<>();
        for (AiLabel label : labels) {
            if (TARGET_POST.equals(label.getTargetType())) {
                postIds.add(label.getTargetId());
            } else if (TARGET_COMMENT.equals(label.getTargetType())) {
                commentIds.add(label.getTargetId());
            }
        }
        if (!postIds.isEmpty()) {
            for (Post p : postMapper.selectBatchIds(postIds)) {
                ctx.posts.put(p.getId(), p);
            }
        }
        if (!commentIds.isEmpty()) {
            for (Comment c : commentMapper.selectBatchIds(commentIds)) {
                ctx.comments.put(c.getId(), c);
            }
        }
        Set<Long> identityIds = new HashSet<>();
        ctx.posts.values().stream().map(Post::getAnonymousIdentityId)
                .filter(java.util.Objects::nonNull).forEach(identityIds::add);
        ctx.comments.values().stream().map(Comment::getAnonymousIdentityId)
                .filter(java.util.Objects::nonNull).forEach(identityIds::add);
        if (!identityIds.isEmpty()) {
            for (AnonymousIdentity ai : identityMapper.selectBatchIds(identityIds)) {
                ctx.displayNameByIdentity.put(ai.getId(), ai.getDisplayName());
            }
        }
        return ctx;
    }

    private AiLabelResponse toResponse(AiLabel label, Context ctx) {
        AiLabelResponse r = new AiLabelResponse();
        r.setLabelId(label.getId());
        r.setTargetType(label.getTargetType());
        r.setTargetId(label.getTargetId());
        r.setProvider(label.getProvider());
        r.setRiskScore(label.getRiskScore());
        r.setLabels(parseLabels(label.getLabels()));
        r.setEmotionGuess(label.getEmotionGuess());
        r.setEmotionSource(label.getEmotionSource());
        r.setIsFalsePositive(label.getIsFalsePositive());
        r.setCreatedAt(label.getCreatedAt());

        // ---- 内容与昵称（按目标类型取，查不到就给明确说明）----
        String content = null;
        Long identityId = null;
        if (TARGET_POST.equals(label.getTargetType())) {
            Post p = ctx.posts.get(label.getTargetId());
            if (p != null) {
                content = p.getContent();
                identityId = p.getAnonymousIdentityId();
            }
        } else if (TARGET_COMMENT.equals(label.getTargetType())) {
            Comment c = ctx.comments.get(label.getTargetId());
            if (c != null) {
                content = c.getContent();
                identityId = c.getAnonymousIdentityId();
            }
        }
        r.setContentPreview(preview(content));
        r.setAnonymousIdentityId(identityId);
        r.setDisplayName(identityId == null ? null : ctx.displayNameByIdentity.get(identityId));
        return r;
    }

    /**
     * 解析 {@code ai_label.labels} 的 JSON。
     *
     * <p><b>⚠️ 解析失败不能让列表 500</b>：AI 结果只是参考信息，
     * 一条脏 JSON 不该让审核员连列表都打不开 —— 返回空列表并打 warn。
     *
     * <p>⚠️ 标签<b>可能没有 score</b>（大模型分类只给类别），此时 score 为 null，不编造。
     */
    private List<AiLabelVO.LabelItem> parseLabels(String json) {
        List<AiLabelVO.LabelItem> items = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return items;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root.isArray()) {
                for (JsonNode node : root) {
                    AiLabelVO.LabelItem item = new AiLabelVO.LabelItem();
                    item.setLabel(node.path("label").asText(null));
                    if (node.hasNonNull("score")) {
                        item.setScore(new BigDecimal(node.path("score").asText()));
                    }
                    items.add(item);
                }
            }
        } catch (Exception e) {
            log.warn("⭐ ai_label.labels 解析失败（不影响列表展示）：json={}, 原因={}",
                    json, e.getMessage());
        }
        return items;
    }

    /** 截断为摘要；内容为空时给明确说明而不是空白 */
    private String preview(String content) {
        if (content == null || content.isBlank()) {
            // ⚠️ 不返回空串：审核员看到空白会以为"加载失败"而反复刷新
            return "（内容已删除或不可见）";
        }
        String trimmed = content.strip();
        return trimmed.length() <= PREVIEW_LENGTH
                ? trimmed
                : trimmed.substring(0, PREVIEW_LENGTH) + "…";
    }

    // ==================================================================================
    //  3.10.2 标记误判
    // ==================================================================================

    @Override
    public void markFalsePositive(Long labelId, boolean falsePositive) {
        AiLabel label = aiLabelMapper.selectById(labelId);
        if (label == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "AI 识别记录不存在");
        }
        // ⭐ 幂等：重复标记/重复取消都应成功。审核员可能连续点击，
        //    报错会让他以为"操作失败了"，反而更可能反复点。
        aiLabelMapper.update(null, new LambdaUpdateWrapper<AiLabel>()
                .eq(AiLabel::getId, labelId)
                .set(AiLabel::getIsFalsePositive, falsePositive));
        log.info("AI 误判标记已更新：labelId={}, falsePositive={}, 原值={}",
                labelId, falsePositive, label.getIsFalsePositive());
    }

    // ==================================================================================
    //  参数校验
    // ==================================================================================

    private BigDecimal validateScore(BigDecimal score, String name) {
        if (score == null) {
            return null;
        }
        if (score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(BigDecimal.ONE) > 0) {
            // ⭐ 指明合法范围：审核员看到"参数错误"才知道该改成什么
            throw new BizException(ErrorCode.PARAM_ERROR, name + " 必须在 0~1 之间");
        }
        return score;
    }

    private int validateSize(Integer size) {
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
    //  3.10.3 / 3.10.4 AI 配置
    // ==================================================================================

    @Override
    public com.campus.treehole.dto.response.AiConfigResponse getConfig() {
        return currentConfig();
    }

    /**
     * 修改 AI 配置（部分更新）。
     *
     * <p><b>⭐ 为什么先把 before 抄一份</b>：审计要求"前后快照"。
     * 配置是内存单例，改完就再也拿不到旧值了 ——
     * <b>不先拍快照，事后没有任何办法回答"改之前阈值是多少"</b>。
     */
    @Override
    public com.campus.treehole.dto.response.AiConfigUpdateResponse updateConfig(
            com.campus.treehole.dto.request.AiConfigRequest request) {
        com.campus.treehole.dto.response.AiConfigResponse before = currentConfig();

        // ---- 0. ⭐ 跨字段校验必须放在任何写入之前 ----
        //    否则"校验失败时配置已被改了一半"，而管理员看到的是报错，会以为没生效。
        double targetAudit = request.getAuditThreshold() != null
                ? request.getAuditThreshold().doubleValue() : aiProperties.getAuditThreshold();
        double targetAutoBlock = request.getAutoBlockThreshold() != null
                ? request.getAutoBlockThreshold().doubleValue() : aiProperties.effectiveAutoBlockThreshold();
        // 只拒绝"用户显式把自动阈值设到人工阈值以下"；只上调人工阈值时不改写自动阈值，
        // 生效值由 effectiveAutoBlockThreshold() 保证（自动 ≥ 人工）
        if (request.getAutoBlockThreshold() != null && targetAutoBlock < targetAudit) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "自动处置阈值(" + targetAutoBlock + ")不能低于人工审核阈值(" + targetAudit
                            + ") —— 否则「可疑」内容会被直接屏蔽");
        }

        // ---- 1. 部分更新：只改传了的字段 ----
        if (request.getAuditEnabled() != null) {
            aiProperties.setAuditEnabled(request.getAuditEnabled());
        }
        if (request.getAuditThreshold() != null) {
            aiProperties.setAuditThreshold(request.getAuditThreshold().doubleValue());
        }
        if (request.getAuditTimeoutMs() != null) {
            aiProperties.setAuditTimeoutMs(request.getAuditTimeoutMs());
        }
        if (request.getAutoBlockEnabled() != null) {
            aiProperties.setAutoBlockEnabled(request.getAutoBlockEnabled());
        }
        if (request.getAutoBlockThreshold() != null) {
            aiProperties.setAutoBlockThreshold(request.getAutoBlockThreshold().doubleValue());
        }
        if (request.getReplyEnabled() != null) {
            aiProperties.setReplyEnabled(request.getReplyEnabled());
        }
        if (request.getReplyTimeoutMs() != null) {
            aiProperties.setReplyTimeoutMs(request.getReplyTimeoutMs());
        }
        if (request.getReplyDailyLimit() != null) {
            aiProperties.setReplyDailyLimit(request.getReplyDailyLimit());
        }
        if (request.getFallbackTemplates() != null) {
            // ⚠️ 传空数组 = 清空自定义模板，回退到内置模板（这是有意义的操作，不是"未传"）
            aiProperties.setFallbackTemplates(new java.util.ArrayList<>(request.getFallbackTemplates()));
        }

        com.campus.treehole.dto.response.AiConfigResponse after = currentConfig();
        log.info("AI 配置已更新：auditEnabled={}, threshold={}, autoBlock={}/{}，replyEnabled={}, dailyLimit={}, 模板数={}",
                after.getAuditEnabled(), after.getAuditThreshold(),
                after.getAutoBlockEnabled(), after.getAutoBlockThreshold(),
                after.getReplyEnabled(), after.getReplyDailyLimit(),
                after.getFallbackTemplates().size());

        return updateResponse(before, after);
    }

    /** 组装 {@code {before, after}}（审计切面只能从返回值取快照） */
    private com.campus.treehole.dto.response.AiConfigUpdateResponse updateResponse(
            com.campus.treehole.dto.response.AiConfigResponse before,
            com.campus.treehole.dto.response.AiConfigResponse after) {
        com.campus.treehole.dto.response.AiConfigUpdateResponse resp =
                new com.campus.treehole.dto.response.AiConfigUpdateResponse();
        resp.setBefore(before);
        resp.setAfter(after);
        return resp;
    }

    @Override
    public com.campus.treehole.dto.response.AiConfigUpdateResponse resetConfig() {
        com.campus.treehole.dto.response.AiConfigResponse before = currentConfig();
        aiProperties.resetToDefaults();
        com.campus.treehole.dto.response.AiConfigResponse after = currentConfig();
        log.info("AI 配置已恢复默认：auditEnabled={}, threshold={}, autoBlock={}/{}",
                after.getAuditEnabled(), after.getAuditThreshold(),
                after.getAutoBlockEnabled(), after.getAutoBlockThreshold());
        return updateResponse(before, after);
    }

    // ==================================================================================
    //  管理端：运行统计 / 连通性自检 / 内容试跑
    // ==================================================================================

    @Override
    public com.campus.treehole.dto.response.AiConfigStatsResponse getConfigStats() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        BigDecimal auditThreshold = BigDecimal.valueOf(aiProperties.getAuditThreshold());

        long totalLabels = nz(aiLabelMapper.selectCount(null));
        long todayLabels = nz(aiLabelMapper.selectCount(new LambdaQueryWrapper<AiLabel>()
                .ge(AiLabel::getCreatedAt, todayStart)));
        long aboveAudit = nz(aiLabelMapper.selectCount(new LambdaQueryWrapper<AiLabel>()
                .ge(AiLabel::getRiskScore, auditThreshold)));
        long falsePositive = nz(aiLabelMapper.selectCount(new LambdaQueryWrapper<AiLabel>()
                .eq(AiLabel::getIsFalsePositive, true)));

        com.campus.treehole.dto.response.AiConfigStatsResponse stats =
                new com.campus.treehole.dto.response.AiConfigStatsResponse();
        stats.setTotalLabels(totalLabels);
        stats.setTodayLabels(todayLabels);
        stats.setAboveAuditThreshold(aboveAudit);
        stats.setFalsePositiveCount(falsePositive);
        stats.setFalsePositiveRate(ratio(falsePositive, totalLabels));

        BigDecimal avg = aiLabelMapper.avgRiskScore();
        stats.setAvgRiskScore(avg == null ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
                : avg.setScale(4, RoundingMode.HALF_UP));

        long totalReplies = nz(aiReplyMapper.selectCount(null));
        long todayReplies = nz(aiReplyMapper.selectCount(new LambdaQueryWrapper<com.campus.treehole.entity.AiReply>()
                .ge(com.campus.treehole.entity.AiReply::getCreatedAt, todayStart)));
        stats.setTotalReplies(totalReplies);
        stats.setTodayReplies(todayReplies);
        int dailyLimit = aiProperties.getReplyDailyLimit();
        // 日限额 0 = 不限量，此时"使用率"没有意义 → null（JSON 里不出现）
        stats.setTodayReplyQuotaUsage(dailyLimit <= 0 ? null : ratio(todayReplies, dailyLimit));
        return stats;
    }

    @Override
    public com.campus.treehole.dto.response.AiConfigTestResponse testConnection() {
        com.campus.treehole.dto.response.AiConfigTestResponse resp =
                new com.campus.treehole.dto.response.AiConfigTestResponse();
        resp.setProvider(aiProperties.providerTag());
        resp.setApiKeyConfigured(aiProperties.hasApiKey());

        if (!aiProperties.hasApiKey()) {
            resp.setReachable(false);
            resp.setLatencyMs(0L);
            resp.setMessage("未配置 API Key：请在部署环境设置 DEEPSEEK_API_KEY，或写入本机 application-local.yml");
            return resp;
        }

        long start = System.currentTimeMillis();
        // ⭐ 真实往返：要求模型只回两个字母，尽量少耗 token；超时用识别超时但最多 5s
        String raw = deepSeekChatApi.chat("只回复两个大写字母：OK", 5000, 0.0, 8, false);
        long latency = System.currentTimeMillis() - start;
        resp.setLatencyMs(latency);
        if (raw == null) {
            resp.setReachable(false);
            resp.setMessage("调用失败：请检查网络、Key 是否有效、额度是否耗尽（详细原因见后端日志）");
        } else {
            resp.setReachable(true);
            resp.setMessage("连通正常，模型回复：" + shorten(raw, 40));
        }
        return resp;
    }

    @Override
    public com.campus.treehole.dto.response.AiAuditTestResponse testAudit(String text) {
        String content = text == null ? "" : text.trim();
        if (content.isEmpty() || content.length() > 2000) {
            throw new BizException(ErrorCode.PARAM_ERROR, "待检文本须为 1-2000 字");
        }
        com.campus.treehole.dto.response.AiAuditTestResponse resp =
                new com.campus.treehole.dto.response.AiAuditTestResponse();
        resp.setProvider(aiProperties.providerTag());

        long start = System.currentTimeMillis();
        com.campus.treehole.ai.AiAuditResult result = contentAuditClient.audit(content);
        long latency = System.currentTimeMillis() - start;
        resp.setLatencyMs(latency);

        if (result == null) {
            resp.setAvailable(false);
            resp.setMessage(aiProperties.hasApiKey()
                    ? "AI 未返回有效结果（超时 / 额度 / 网络），当前会降级为敏感词过滤"
                    : "未配置 API Key，当前会降级为敏感词过滤");
            return resp;
        }

        BigDecimal score = BigDecimal.valueOf(result.riskScore()).setScale(4, RoundingMode.HALF_UP);
        resp.setAvailable(true);
        resp.setRiskScore(score);
        resp.setLabels(result.labels());
        resp.setEmotion(result.emotion());
        resp.setAboveAuditThreshold(score.compareTo(BigDecimal.valueOf(aiProperties.getAuditThreshold())) >= 0);
        resp.setAboveAutoBlockThreshold(aiProperties.isAutoBlockEnabled()
                && score.compareTo(BigDecimal.valueOf(aiProperties.effectiveAutoBlockThreshold())) >= 0);
        return resp;
    }

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }

    /** 比例，保留 4 位；分母为 0 时返回 0 而不是 null（避免页面显示空白） */
    private static BigDecimal ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP);
    }

    /** 截断模型回显，避免把超长输出塞到页面提示里 */
    private static String shorten(String s, int max) {
        String v = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return v.length() <= max ? v : v.substring(0, max) + "…";
    }

    /**
     * 读取当前配置。
     *
     * <p><b>⭐⭐ 绝不把 {@code apiKey} 放进返回对象</b>，只给"是否已配置"的布尔值。
     * 脱敏形式（{@code sk-****abcd}）也不给 —— 见 {@code AiConfigResponse} 类注释。
     */
    private com.campus.treehole.dto.response.AiConfigResponse currentConfig() {
        com.campus.treehole.dto.response.AiConfigResponse c =
                new com.campus.treehole.dto.response.AiConfigResponse();
        c.setAuditEnabled(aiProperties.isAuditEnabled());
        c.setAuditThreshold(BigDecimal.valueOf(aiProperties.getAuditThreshold()));
        c.setAuditTimeoutMs(aiProperties.getAuditTimeoutMs());
        c.setAutoBlockEnabled(aiProperties.isAutoBlockEnabled());
        // 返回生效值（≥ 人工阈值）：前端滑块与校验都以它为准，避免展示一个"低于人工阈值"的非法值
        c.setAutoBlockThreshold(BigDecimal.valueOf(aiProperties.effectiveAutoBlockThreshold()));
        c.setReplyEnabled(aiProperties.isReplyEnabled());
        c.setReplyTimeoutMs(aiProperties.getReplyTimeoutMs());
        c.setReplyDailyLimit(aiProperties.getReplyDailyLimit());
        c.setProvider(aiProperties.providerTag());
        // ⭐ 拷贝一份，避免外部通过这个 list 反向改到配置对象
        c.setFallbackTemplates(new ArrayList<>(aiProperties.getFallbackTemplates()));
        c.setApiKeyConfigured(aiProperties.hasApiKey());
        return c;
    }
}