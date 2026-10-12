package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * AI 暖心回复的展示视图 —— 内嵌在帖子详情（3.4.5）中返回。
 *
 * <p><b>⭐⭐ 本 DTO 存在的唯一理由是"标识不能漏"</b>
 *
 * <p>《互联网信息服务深度合成管理规定》第 17 条要求：深度合成内容必须**显著标识**。
 * 这是法定义务，不是产品选择。
 *
 * <p>因此本 DTO 把标识做成**两个不可为空的字段**，而不是让前端写死一句文案：
 * <ul>
 *   <li>{@link #isAiGenerated} —— 机读标识（前端可据此决定渲染样式）</li>
 *   <li>{@link #aiDisclosureText} —— 展示用文案（前端直接渲染）</li>
 * </ul>
 *
 * <p><b>⭐ 为什么"把标识放在响应里"比"前端写死文案"更安全</b>：
 * <ol>
 *   <li>前端写死文案时，<b>漏标只会在用户看到界面时才被发现</b>；
 *       放在响应里则可以在接口层用测试断言（本项目用
 *       {@code PostDetailApiTest} 的标识用例兜住）</li>
 *   <li>将来若要调整文案（比如改成"AI 生成内容，仅供参考"），
 *       改服务端一处即可，不必等前端发版</li>
 *   <li>多端（Web / 小程序 / 未来的 App）不会各自写一套文案而出现不一致</li>
 * </ol>
 *
 * <p><b>⚠️ 本 DTO 刻意不含 {@code postId} / {@code provider} / {@code reviewStatus}</b>：
 * <ul>
 *   <li>它内嵌在帖子详情里，{@code postId} 由外层提供，重复返回只是冗余</li>
 *   <li>{@code provider}（服务商与版本）是**运维信息** ——
 *       暴露"我们用的是哪家 AI"对用户没有价值，却给攻击者提供了线索</li>
 *   <li>{@code reviewStatus} 是**审核内部状态** ——
 *       用户不需要知道"这条 AI 回复还在不在审核队列里"；
 *       未过审的回复<b>根本不应该出现在这个 DTO 里</b>（见下方说明）</li>
 * </ul>
 *
 * <p><b>⭐⭐ 只有 {@code review_status = 'passed'} 的回复才会被返回</b>：
 * 与用户的帖子一样，AI 回复本身也须过审（见 {@code ai_reply.review_status} 的列注释）。
 * <b>把"未过审的 AI 内容"展示给用户是完全不可接受的</b> ——
 * 那意味着 AI 生成的内容在没有任何人工确认的情况下直接公开。
 */
@Data
public class AiReplyVO {

    /** 回复 ID（前端可用于"这条回复有帮助吗"的反馈接口） */
    private Long replyId;

    /** 回复正文 */
    private String content;

    /**
     * ⭐ **恒为 {@code true}** —— 机读的"本内容由 AI 生成"标识。
     *
     * <p><b>⚠️ 禁止改为 {@code false}</b>：它对应数据库列
     * {@code ai_reply.is_ai_generated}（恒为 1，见该列注释"禁止改写为 0（法定义务）"）。
     */
    private Boolean isAiGenerated;

    /**
     * ⭐ **不可为空** —— 展示用标识文案（当前为"本回复由 AI 生成"）。
     *
     * <p>前端**必须**把它渲染在回复旁边。这是法定义务。
     */
    private String aiDisclosureText;
}
