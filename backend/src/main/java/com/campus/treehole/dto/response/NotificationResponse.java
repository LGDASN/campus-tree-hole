package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知列表项 —— {@code GET /notifications}（3.7.1）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 本 DTO 里<b>没有"谁做的"字段</b>，这是刻意的</h2>
 *
 * <p>{@link #title} 写的是「有人回复了你的树洞」，不是「今晚的橘猫回复了你」。
 *
 * <p><b>为什么连匿名昵称都不给</b>：
 * 昵称虽然是匿名的，但<b>通知是最容易被忽略的泄露通道</b> ——
 * 把昵称写进通知，等于给了用户一条「谁在什么时候活跃」的时间序列。
 * 多条通知串起来，就能推断出"这个昵称每天晚上 11 点在线"。
 *
 * <p><b>而通知的天然形态就是"谁对谁做了什么"</b>，所以这里才是最需要克制的地方：
 * 内容本身不需要知道对方是谁，只要知道"有人互动了"就够了。
 *
 * <h2>⚠️ 本 DTO 因此不含</h2>
 * 任何 {@code senderId} / {@code senderName} / {@code displayName} / {@code avatarSeed}。
 * 由 {@code NoIdentityLeakTest} 自动断言。
 */
@Data
public class NotificationResponse {

    private Long notificationId;

    /**
     * 类型：{@code comment} / {@code reply} / {@code like} / {@code favorite} /
     * {@code audit} / {@code report} / {@code system}。
     *
     * <p>前端据它决定图标与跳转方式。
     */
    private String type;

    /**
     * 标题（<b>不含任何对方身份信息</b>）。
     *
     * <p>例如：{@code 有人回复了你的树洞}、{@code 5 人赞了你的树洞}、{@code 你的内容已被屏蔽}。
     */
    private String title;

    /**
     * 正文。
     *
     * <p><b>⭐ 点赞/收藏类通知为空串</b>：聚合通知只需标题，正文无意义 ——
     * 硬塞一句"很多人喜欢你的内容"只会增加噪音。
     *
     * <p><b>⭐ 审核类通知必须带理由</b>（FR-NOTI-003）：
     * 例如「原因：包含人身攻击内容」。<b>不写理由的处置是治理机制里最伤用户信任的做法</b>。
     */
    private String content;

    /** 跳转目标类型（{@code post} / {@code comment}，可为 null） */
    private String targetType;

    /** 跳转目标 ID（可为 null） */
    private Long targetId;

    private Boolean isRead;

    private LocalDateTime createdAt;
}
