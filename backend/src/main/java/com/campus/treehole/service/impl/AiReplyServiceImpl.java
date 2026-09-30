package com.campus.treehole.service.impl;

import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.AiReplyClient;
import com.campus.treehole.ai.AiReplyTemplates;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.mapper.AiReplyMapper;
import com.campus.treehole.service.AiReplyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 暖心回复业务实现 —— 调 AI 生成 + 兜底 + 落库。
 *
 * <p><b>降级链路（《开发流程文档.md》5.7 矩阵）：</b>
 * <ol>
 *   <li>{@code reply-enabled=false} → 功能关闭，直接返回 {@code null}（AI 是增强，不是依赖）</li>
 *   <li>未配 Key → 不发起 HTTP，直接用兜底模板（省一次注定失败的请求）</li>
 *   <li>调 AI 超时/失败/返回空 → 用兜底模板补位，保证页面不空白</li>
 * </ol>
 *
 * <p><b>⭐ 强制标识（法定义务，FR-AI-005）：</b>落库时 {@code is_ai_generated} 恒为 1、
 * {@code ai_disclosure_text} 恒为「本回复由 AI 生成」且不可为空 —— 无论内容是真实 AI 生成还是兜底模板，
 * 都是"由 AI 生成"的内容，必须标识。这一约束已落到数据模型层（见 schema.sql 第 11 张表）。
 *
 * <p><b>review_status 固定为 pending</b>：AI 回复本身也须过审（《开发流程文档.md》5.5），
 * 待阶段四审核闭环接上后再由审核流更新为 {@code passed} 才对外展示。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiReplyServiceImpl implements AiReplyService {

    private final AiReplyClient aiReplyClient;
    private final AiReplyTemplates templates;
    private final AiReplyMapper aiReplyMapper;
    private final AiProperties properties;

    @Override
    public AiReply generateAndSave(Long postId, String content, String emotionTag) {
        // 功能未启用 → 不生成（关闭 AI 后系统照常运行，见 5.7 降级矩阵）
        if (!properties.isReplyEnabled()) {
            log.debug("暖心回复未启用，跳过 postId={}", postId);
            return null;
        }

        // 未配 Key 时不发起 HTTP，直接走兜底；配了 Key 才真调 AI
        String reply = properties.hasApiKey()
                ? aiReplyClient.generateReply(content, emotionTag)
                : null;
        boolean usedFallback = (reply == null || reply.isBlank());
        if (usedFallback) {
            reply = templates.fallback(emotionTag);
            log.warn("[AI降级] 暖心回复用兜底模板，postId={}, 是否已配Key={}", postId, properties.hasApiKey());
        }

        AiReply entity = new AiReply();
        entity.setPostId(postId);
        entity.setContent(reply);
        entity.setProvider(properties.providerTag());
        entity.setIsAiGenerated(true);                          // ⭐ 恒为 1，法定义务
        entity.setAiDisclosureText("本回复由 AI 生成");           // ⭐ 不可为空
        entity.setReviewStatus("pending");                       // AI 回复须过审后才展示
        aiReplyMapper.insert(entity);
        return entity;
    }
}
