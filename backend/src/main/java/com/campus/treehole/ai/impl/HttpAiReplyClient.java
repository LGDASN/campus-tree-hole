package com.campus.treehole.ai.impl;

import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.AiReplyClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 暖心回复客户端 —— DeepSeek 实现。
 *
 * <p>针对帖子的负面情绪生成一句简短、克制的安慰文案。设计要点（《开发流程文档.md》5.5）：
 * <ul>
 *   <li><b>不过界</b>：明确要求不提供专业心理咨询、不评价对错 —— 树洞不是诊疗场景</li>
 *   <li><b>简短</b>：50 字以内，避免长篇说教让用户反感</li>
 *   <li><b>只输出正文</b>：要求模型不输出前缀/引号/解释，返回即可直接落库</li>
 * </ul>
 *
 * <p>失败返回 {@code null}，由业务层 {@code AiReplyServiceImpl} 用兜底模板补位。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HttpAiReplyClient implements AiReplyClient {

    private final AiProperties properties;
    private final DeepSeekChatApi deepSeekChatApi;

    @Override
    public String generateReply(String content, String emotionTag) {
        if (content == null || content.isBlank()) {
            return null;
        }
        // 温度 0.7：回复是开放创作，需要一定的自然度与多样性
        // JSON 模式 false：回复就是要一段自然语言，套 JSON 反而多一层解析
        String raw = deepSeekChatApi.chat(
                buildPrompt(content, emotionTag),
                properties.getReplyTimeoutMs(),
                0.7,
                properties.getReplyMaxTokens(),
                false);
        return clean(raw);
    }

    private String buildPrompt(String content, String emotionTag) {
        String emotion = (emotionTag == null || emotionTag.isBlank()) ? "未知" : emotionTag;
        return """
                你是校园树洞社区里一个温暖、克制的 AI 陪伴者。用户刚发了一条匿名帖子，情绪标签是「%s」。
                请针对帖子内容写一句简短、真诚的中文安慰回复，要求：
                - 50 字以内，只说一句，语气自然，不要喊口号或长篇说教
                - 表达理解与陪伴，但不评价用户的对错，也不提供专业心理咨询或医疗建议
                - 只输出回复正文，不要任何前缀、引号、解释或署名

                帖子内容：
                %s
                """.formatted(emotion, content);
    }

    /**
     * 清理模型输出：去掉常见的包裹符号与多余换行。
     *
     * <p>即便 prompt 已要求"不要引号、不要前缀"，模型偶尔仍会加上
     * {@code "..."}、{@code 「...」} 或"回复："之类的开头。落库前统一剥掉，
     * 避免前端展示时出现奇怪的符号。
     */
    private String clean(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();

        // 剥掉成对的引号/书名号包裹
        if (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            boolean wrapped = (first == '"' && last == '"')
                    || (first == '\'' && last == '\'')
                    || (first == '「' && last == '」')
                    || (first == '“' && last == '”');
            if (wrapped) {
                s = s.substring(1, s.length() - 1).trim();
            }
        }

        // 剥掉"回复：/答：/AI："这类前缀
        for (String prefix : new String[]{"回复：", "回复:", "答：", "答:", "AI：", "AI:"}) {
            if (s.startsWith(prefix)) {
                s = s.substring(prefix.length()).trim();
                break;
            }
        }

        // 多行只取第一段（模型偶尔会多写一句解释）
        int nl = s.indexOf('\n');
        if (nl > 0) {
            s = s.substring(0, nl).trim();
        }

        return s.isBlank() ? null : s;
    }
}
