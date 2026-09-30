package com.campus.treehole.ai.impl;

import com.campus.treehole.ai.AiAuditResult;
import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.ContentAuditClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内容识别客户端 —— DeepSeek 实现。
 *
 * <p>用 prompt 让模型以 JSON 形式输出风险分 / 违规标签 / 推断情绪，再解析成
 * {@link AiAuditResult}。识别能力弱于专用内容安全 API（阿里云内容安全 / 腾讯天御），
 * 但作为敏感词引擎之外的辅助增强足够，且可降级。
 *
 * <p><b>⭐ 为什么开启 JSON 模式</b>：DeepSeek 支持 {@code response_format: {"type":"json_object"}}，
 * 官方保证模型输出是合法 JSON。开启后大幅降低"模型自由发挥导致解析失败"的概率，
 * 也让下面的兜底解析逻辑成为真正的兜底而非常态。
 * 官方同时要求：启用 JSON 模式时<b>必须在消息里明确指示模型输出 JSON</b> —— 本类的 prompt 已写明。
 *
 * <p><b>⚠️ 识别结果仅供参考</b>：大模型可能误判，最终处置仍以敏感词引擎 + 人工审核为准。
 * 因此本客户端失败返回 {@code null}，业务层看到 null 时按"未做 AI 识别"处理（见 5.7 降级矩阵）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HttpContentAuditClient implements ContentAuditClient {

    private final AiProperties properties;
    private final DeepSeekChatApi deepSeekChatApi;
    private final ObjectMapper objectMapper;

    @Override
    public AiAuditResult audit(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        // 温度 0：要求确定性，同一个文本尽量给出一致的风险分，便于联调与复现
        // JSON 模式 true：保证返回合法 JSON
        String raw = deepSeekChatApi.chat(
                buildPrompt(text),
                properties.getAuditTimeoutMs(),
                0.0,
                properties.getAuditMaxTokens(),
                true);
        if (raw == null) {
            return null;
        }
        return parse(raw);
    }

    /** 要求模型输出严格的 JSON，并说明各字段含义 */
    private String buildPrompt(String text) {
        return """
                你是校园社区内容安全审核助手。请判断下面文本的违规风险，只输出一个 JSON 对象，不要输出任何其他文字、解释或 Markdown 代码块。
                JSON 字段：
                - risk_score：0 到 1 的小数，0 表示完全正常，1 表示严重违规
                - labels：命中的违规类别数组，没有则为空数组。可选值：abuse辱骂、ad广告、porn色情、self_harm自伤、privacy隐私、politics涉政
                - emotion：推断的发帖人情绪，可选值：happy、anxious、sad、angry、calm、none

                待审核文本：
                %s
                """.formatted(text);
    }

    /**
     * 解析模型输出的 JSON。
     *
     * <p>已开启 JSON 模式，正常情况下返回的就是裸 JSON；但模型仍可能包一层 ```json 代码块，
     * 或输出带前后缀的文本，因此这里保留容错提取。解析彻底失败则视为识别不可用，返回 null。
     */
    private AiAuditResult parse(String raw) {
        try {
            String json = extractJson(raw);
            JsonNode node = objectMapper.readTree(json);
            double riskScore = node.path("risk_score").asDouble(0.0);
            List<String> labels = new ArrayList<>();
            node.path("labels").forEach(l -> labels.add(l.asText()));
            String emotion = node.path("emotion").asText("none");
            return new AiAuditResult(riskScore, labels, emotion);
        } catch (Exception e) {
            log.warn("[AI降级] 内容识别结果解析失败，raw={}，原因={}", raw, e.getMessage());
            return null;
        }
    }

    /**
     * 从模型输出中提取 JSON 主体。
     *
     * <p>依次处理三种情况：① 裸 JSON；② 被 ```json 代码块包裹；③ 前后有解释文字、中间是 JSON。
     * 都提取不到时原样返回，交给 {@code readTree} 抛异常走降级分支。
     */
    private String extractJson(String raw) {
        String s = raw.trim();

        // 情况②：```json ... ``` 或 ``` ... ```
        if (s.startsWith("```")) {
            int firstLineEnd = s.indexOf('\n');
            int fenceEnd = s.lastIndexOf("```");
            if (firstLineEnd > 0 && fenceEnd > firstLineEnd) {
                s = s.substring(firstLineEnd + 1, fenceEnd).trim();
            }
        }

        // 情况③：前后有文字，取第一个 { 到最后一个 } 之间的内容
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return s.substring(start, end + 1);
        }
        return s;
    }
}
