package com.campus.treehole.ai.impl;

import com.campus.treehole.ai.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek OpenAI 兼容 chat/completions 的底层 HTTP 封装。
 *
 * <p>两个客户端（{@link HttpContentAuditClient} / {@link HttpAiReplyClient}）共用本类，
 * 它们只负责<b>构建 prompt 与解析结果</b>，真正的 HTTP 调用、超时、降级都在这里统一处理，
 * 避免重复写 RestClient 样板代码。
 *
 * <p><b>DeepSeek 接口约定（据官方文档 https://api-docs.deepseek.com/zh-cn/ ）：</b>
 * <ul>
 *   <li>地址：{@code POST {base-url}/chat/completions}（base-url 为 {@code https://api.deepseek.com}）</li>
 *   <li>认证：请求头 {@code Authorization: Bearer <api-key>}</li>
 *   <li>模型：{@code deepseek-flash} / {@code deepseek-v4-pro}</li>
 *   <li>请求体：{@code {model, messages, temperature, max_tokens, thinking, response_format}}</li>
 *   <li>响应体：{@code choices[0].message.content} 即模型输出的文本</li>
 * </ul>
 *
 * <p><b>⭐ 三个容易踩的坑（本项目已处理）</b>：
 * <table border="1">
 *   <caption>DeepSeek 调用注意事项</caption>
 *   <tr><th>坑</th><th>后果</th><th>本类如何处理</th></tr>
 *   <tr>
 *     <td><b>思考模式默认开启</b>（{@code thinking.type} 默认 {@code enabled}）</td>
 *     <td>先产出一大段 {@code reasoning_content} 再给答案，<b>延迟与 token 成本成倍增加</b>；
 *         本项目要求「AI 超时 5s 不阻塞发帖」，开着必然超时</td>
 *     <td>显式传 {@code thinking.type = disabled}，由
 *         {@link AiProperties#isThinkingEnabled()} 控制</td>
 *   </tr>
 *   <tr>
 *     <td>模型名易写错（{@code deepseek-v4-flash} 是旧名）</td>
 *     <td>虽仍可调用，但官方已说明对应模型下线、会由新模型顶替，造成版本混淆</td>
 *     <td>默认值固定为 {@code deepseek-flash}</td>
 *   </tr>
 *   <tr>
 *     <td>未限制输出长度</td>
 *     <td>模型可能长篇发挥，短文案任务也生成上千 token，浪费时间与额度</td>
 *     <td>强制传 {@code max_tokens}（识别 512 / 回复 256）</td>
 *   </tr>
 * </table>
 *
 * <p><b>⭐ 降级铁律（《开发流程文档.md》5.7）：</b>任何失败（超时/无额度/网络错误/格式异常）
 * 都 catch 住并返回 {@code null}，绝不向上抛异常 —— 让 AI 调用成为"可降级的增强"，
 * 而非"会拖垮主链路的依赖"。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeepSeekChatApi {

    private final AiProperties properties;

    /**
     * 调用 chat/completions，返回模型输出的文本。
     *
     * @param prompt      发给模型的完整消息（含任务说明与待处理内容）
     * @param timeoutMs   本次调用的读超时（毫秒）
     * @param temperature 采样温度：内容识别用 0（要求确定性），暖心回复用 0.7（更自然）
     * @param maxTokens   本次调用的最大输出 token 数（防模型啰嗦）
     * @param jsonMode    是否要求模型输出合法 JSON（内容识别用 true）
     * @return 模型输出文本；任何失败返回 {@code null}
     */
    public String chat(String prompt, int timeoutMs, double temperature, int maxTokens, boolean jsonMode) {
        try {
            // 每次构建 RestClient：读超时随用途不同（识别 5s / 回复 8s），
            // 且 AI 调用频率低（异步 + 限流），构建开销可忽略。
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(3000);
            factory.setReadTimeout(timeoutMs);
            RestClient client = RestClient.builder()
                    .baseUrl(properties.getBaseUrl())
                    .requestFactory(factory)
                    .build();

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", properties.getModel());
            body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
            body.put("temperature", temperature);
            body.put("max_tokens", maxTokens);

            // ⭐ 显式声明思考模式。不传这个字段时 DeepSeek 默认 enabled，
            //    会让"5 秒超时"必然触发，所以必须显式关掉。
            body.put("thinking", Map.of("type", properties.isThinkingEnabled() ? "enabled" : "disabled"));

            // ⭐ JSON 模式：保证模型输出是合法 JSON，省掉大量解析容错代码。
            //    官方要求启用时必须在消息里明确指示模型生成 JSON（本项目的识别 prompt 已写明）。
            if (jsonMode) {
                body.put("response_format", Map.of("type", "json_object"));
            }

            JsonNode root = client.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            if (root == null) {
                log.warn("[AI降级] DeepSeek 返回空响应体");
                return null;
            }

            // finish_reason=length 表示被 max_tokens 截断，输出可能不完整（JSON 会被截成非法）
            String finishReason = root.path("choices").path(0).path("finish_reason").asText("");
            if ("length".equals(finishReason)) {
                log.warn("[AI降级] DeepSeek 输出被 max_tokens 截断，用途={}，建议调大 maxTokens",
                        jsonMode ? "内容识别" : "暖心回复");
                return null;
            }
            if ("content_filter".equals(finishReason)) {
                log.warn("[AI降级] DeepSeek 输出被内容过滤策略拦截");
                return null;
            }

            String content = root.path("choices").path(0).path("message").path("content").asText(null);
            if (content == null || content.isBlank()) {
                log.warn("[AI降级] DeepSeek 返回内容为空，可能额度耗尽或响应结构变化");
                return null;
            }
            return content.trim();
        } catch (Exception e) {
            // 覆盖超时（RestClient 抛 ResourceAccessException）、无额度（4xx）、限速（429）、
            // 网络错误等一切情况。只记 warn，不抛 —— 降级是设计的一部分，不是 bug。
            log.warn("[AI降级] 调用 DeepSeek 失败，原因={}", e.getMessage());
            return null;
        }
    }
}
