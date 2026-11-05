package com.campus.treehole.ai;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 暖心回复兜底模板 —— AI 调用失败时的预置文案。
 *
 * <p><b>为什么必须有兜底（《开发流程文档.md》5.5）：</b>AI 服务可能超时、欠费、断网，
 * 若直接返回 null，帖子详情页的 AI 回复位就是空白，答辩现场会很难看。
 * 用预置模板保证"页面上永远有内容"，同时模板内容本身也是 AI 生成标识的一部分。
 *
 * <p><b>⭐ 两类模板的优先级</b>：
 * <ol>
 *   <li><b>管理端配置的模板</b>（{@code PUT /ai/config} 的 {@code fallbackTemplates}）——
 *       运营可随时调整口径，不必改代码</li>
 *   <li><b>内置的按情绪分类模板</b>（下方 switch）—— 配置为空时的默认，
 *       保证"运营什么都不配，页面也不会空白"</li>
 * </ol>
 *
 * <p><b>⚠️ 配置模板里如果有一条是空白串，会被跳过</b>：
 * 否则会随机命中一条空文案，页面照样空白 —— 等于兜底失效。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiReplyTemplates {

    private final AiProperties properties;

    /**
     * 按情绪标签返回一条兜底文案；标签未识别或为空时用通用文案。
     *
     * @param emotionTag 发帖人自选的情绪标签，可为 null
     * @return 兜底文案（永不返回 null，也永不返回空白串）
     */
    public String fallback(String emotionTag) {
        // ---- ① 优先用管理端配置的模板 ----
        List<String> configured = properties.getFallbackTemplates();
        if (configured != null && !configured.isEmpty()) {
            // ⭐ 随机挑一条：固定用第一条会让每个焦虑的帖子下面都是同一句话，
            //    用户连着看几条就能看出是模板 —— 那比"没有回复"更糟
            int start = ThreadLocalRandom.current().nextInt(configured.size());
            for (int i = 0; i < configured.size(); i++) {
                String text = configured.get((start + i) % configured.size());
                if (text != null && !text.isBlank()) {
                    return text;
                }
            }
            // 配了但全是空白 → 落到内置模板（并告警：管理端配错了）
            log.warn("[暖心回复] 配置的兜底模板全部为空，回退到内置模板");
        }

        // ---- ② 内置的按情绪分类模板 ----
        if (emotionTag == null) {
            emotionTag = "";
        }
        return switch (emotionTag) {
            case "anxious", "help" -> "看到你愿意把这些说出来，已经很不容易了。别给自己太大压力，慢慢来，一切都会好起来的。";
            case "sad" -> "你的感受是真实的，难过的时候不必硬撑。给自己一点时间，也记得身边总有人愿意听你说。";
            case "angry" -> "情绪上头的时候先深呼吸，别让一时的冲动伤到自己。你已经做得很好了。";
            default -> "谢谢你愿意在这里分享。无论现在怎样，都请记得照顾好自己。";
        };
    }
}
