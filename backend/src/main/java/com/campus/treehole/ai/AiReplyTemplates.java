package com.campus.treehole.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 暖心回复兜底模板 —— AI 调用失败时的预置文案。
 *
 * <p><b>为什么必须有兜底（《开发流程文档.md》5.5）：</b>AI 服务可能超时、欠费、断网，
 * 若直接返回 null，帖子详情页的 AI 回复位就是空白，答辩现场会很难看。
 * 用预置模板保证"页面上永远有内容"，同时模板内容本身也是 AI 生成标识的一部分。
 */
@Slf4j
@Component
public class AiReplyTemplates {

    /**
     * 按情绪标签返回一条兜底文案；标签未识别或为空时用通用文案。
     *
     * @param emotionTag 发帖人自选的情绪标签，可为 null
     * @return 兜底文案（永不返回 null）
     */
    public String fallback(String emotionTag) {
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
