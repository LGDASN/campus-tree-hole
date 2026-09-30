package com.campus.treehole.enums;

import lombok.Getter;

import java.util.Set;

/**
 * 情绪标签 —— 对应 {@code post.emotion_tag}（10 类）
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>用途</b>：
 * <ol>
 *   <li>首页按情绪筛选（{@code idx_emotion} 索引）</li>
 *   <li>AI 暖心回复的语境提示 —— 让回复更贴合用户情绪</li>
 *   <li>{@link #isNegative()} 决定是否触发 AI 暖心回复（负面情绪才需要安慰）</li>
 * </ol>
 *
 * <p><b>⚠️ 与 AI 的分工</b>：{@code ai_label.emotion_source} 区分情绪标签是
 * "用户手选（user）"还是"AI 推断（ai）"。用户手选优先级更高 ——
 * 本人对自己情绪的标注比机器猜测可信。
 */
@Getter
public enum EmotionTag {

    /** 不标注（默认） */
    NONE("none", "不标注"),

    /** 开心 */
    HAPPY("happy", "开心"),

    /** 焦虑 */
    ANXIOUS("anxious", "焦虑"),

    /** 难过 */
    SAD("sad", "难过"),

    /** 生气 */
    ANGRY("angry", "生气"),

    /** 求助 */
    HELP("help", "求助"),

    /** 表白 */
    CONFESS("confess", "表白"),

    /** 吐槽 */
    COMPLAIN("complain", "吐槽"),

    /** 感谢 */
    THANK("thank", "感谢"),

    /** 摸鱼 */
    SLACK("slack", "摸鱼");

    /**
     * ⭐ 负面情绪集合 —— 只有这些标签会触发 AI 暖心回复。
     *
     * <p>不包含 {@code complain}（吐槽）与 {@code angry}（生气）：
     * 吐槽需要的是共鸣而非安慰，生气时 AI 安慰反而可能火上浇油 ——
     * 这类内容更适合由真人评论回应。
     */
    private static final Set<EmotionTag> NEGATIVE = Set.of(ANXIOUS, SAD, HELP);

    private final String code;
    private final String label;

    EmotionTag(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 是否为需要 AI 安慰的负面情绪 */
    public boolean isNegative() {
        return NEGATIVE.contains(this);
    }

    public static EmotionTag fromCode(String code) {
        for (EmotionTag v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
