package com.campus.treehole.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.mapper.AiReplyMapper;
import com.campus.treehole.service.WordFilterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 暖心回复的**生成能力**（阶段五任务 3）—— 调 AI + 兜底 + 过审 + 落库。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 为什么单独抽一个组件，而不是放在 {@code AiReplyServiceImpl} 里</h2>
 *
 * <p>因为它被<b>两个</b>地方需要：
 * <ol>
 *   <li>{@code AiReplyServiceImpl.generateAndSave} —— 手动/测试触发</li>
 *   <li>{@code AiReplyAsyncService} —— 发帖后异步的自动触发</li>
 * </ol>
 *
 * <p>若把生成逻辑留在 {@code AiReplyServiceImpl}，就会出现
 * <b>{@code Impl → AsyncService → Impl} 的循环依赖</b>
 * （Spring Boot 2.6+ 默认直接启动失败）。
 * 当时的临时解法是给字段加 {@code @Lazy}，但它<b>不生效</b>：
 * Lombok 的 {@code @RequiredArgsConstructor} 生成的构造参数
 * <b>不会携带字段上的注解</b>（除非配置 {@code lombok.copyableAnnotations}），
 * 于是启动时照样报 {@code BeanCurrentlyInCreationException}。
 *
 * <p><b>正确的解法是断环，而不是给注解打补丁</b>：
 * 把"生成"这件事抽成一个<b>不依赖任何 Service 的叶子组件</b>，
 * 两个调用方都只依赖它 —— 依赖图变成一条直线，循环自然消失。
 *
 * <h2>⭐ 强制标识（法定义务，FR-AI-005）</h2>
 *
 * <p>落库时 {@code is_ai_generated} 恒为 1、{@code ai_disclosure_text} 恒为
 * 「本回复由 AI 生成」且不可为空 —— <b>无论内容是真实 AI 生成还是兜底模板</b>，
 * 它都是"由 AI 生成"的内容，必须标识。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiReplyGenerator {

    private final AiReplyClient aiReplyClient;
    private final AiReplyTemplates templates;
    private final AiReplyMapper aiReplyMapper;
    private final AiProperties properties;
    private final WordFilterService wordFilterService;

    /** {@code ai_reply.review_status} 的两种取值 */
    private static final String REVIEW_PENDING = "pending";
    private static final String REVIEW_PASSED = "passed";

    /** 命中这两档说明回复本身有问题，必须转人工 */
    private static final java.util.Set<String> BLOCKING_ACTIONS = java.util.Set.of("intercept", "reject");

    /**
     * 生成并落库一条暖心回复。
     *
     * <p><b>降级链路（《开发流程文档.md》5.7 矩阵）</b>：
     * <ol>
     *   <li>{@code reply-enabled=false} → 直接返回 {@code null}（AI 是增强，不是依赖）</li>
     *   <li>未配 Key → <b>不发起 HTTP</b>，直接用兜底模板（省一次注定失败的请求）</li>
     *   <li>调 AI 超时/失败/返回空 → 用兜底模板补位，<b>保证页面不空白</b></li>
     * </ol>
     *
     * @param postId     帖子 ID
     * @param content    帖子正文
     * @param emotionTag 发帖人自选情绪（可空）
     * @return 落库后的记录；功能关闭时返回 {@code null}；已存在时返回已有记录
     */
    public AiReply generateAndSave(Long postId, String content, String emotionTag) {
        if (!properties.isReplyEnabled()) {
            log.debug("暖心回复未启用，跳过 postId={}", postId);
            return null;
        }

        // ---- 1. 调 AI（未配 Key 时不发请求）----
        String reply = properties.hasApiKey()
                ? aiReplyClient.generateReply(content, emotionTag)
                : null;
        if (reply == null || reply.isBlank()) {
            reply = templates.fallback(emotionTag);
            log.warn("[AI降级] 暖心回复用兜底模板，postId={}, 是否已配Key={}",
                    postId, properties.hasApiKey());
        }

        // ---- 2. 过审（BR-051：AI 回复本身也必须过审）----
        //  为什么用词库引擎而不是"先落库等人工"：
        //  ① 若一律 pending，AI 回复**永远不展示**（本项目没有 AI 回复的人工审核入口），
        //     功能等于白做 —— 而文档要求「API 失败时保证页面不空白」；
        //  ② 词库检测是**即时**的；AI 回复本就是机器生成，
        //     用机审拦住明显违规、命中时转人工（pending 留给抽查）是合理分工
        //     —— 见 schema 中 ai_reply 的 idx_review_status 注释「管理端抽查未过审的AI回复」；
        //  ③ 复用**唯一合法的检测入口** WordFilterService.check()，不新增判据。
        WordCheckResult checkResult = wordFilterService.check(reply);
        String action = checkResult.getAction();
        boolean blocking = action != null && BLOCKING_ACTIONS.contains(action);

        AiReply entity = new AiReply();
        entity.setPostId(postId);
        // ⭐ 用 checkResult.getText()：replace 档会被打码（AI 万一输出了敏感词也不会原样落库）
        entity.setContent(checkResult.getText());
        entity.setProvider(properties.providerTag());
        entity.setIsAiGenerated(true);                    // ⭐ 恒为 1，法定义务
        entity.setAiDisclosureText("本回复由 AI 生成");     // ⭐ 不可为空
        // ⭐ 命中拦截级 → 留 pending 等人工；干净 / 仅 replace → passed 直接展示
        entity.setReviewStatus(blocking ? REVIEW_PENDING : REVIEW_PASSED);
        if (blocking) {
            log.warn("[暖心回复] 命中 {} 档，转人工审核（不展示）：postId={}", action, postId);
        }

        // ---- 3. 落库（⭐ uk_post 保证一帖一条，冲突即视为已有）----
        try {
            aiReplyMapper.insert(entity);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // uk_post：同一帖子最多 1 条 AI 回复（BR-054 防刷屏）。
            // 并发触发时后一个会撞唯一键 —— 这是**正确结果**，不是错误。
            log.debug("[暖心回复] 已由并发流程创建，忽略：postId={}", postId);
            return aiReplyMapper.selectOne(new LambdaQueryWrapper<AiReply>()
                    .eq(AiReply::getPostId, postId).last("LIMIT 1"));
        }
        return entity;
    }
}
