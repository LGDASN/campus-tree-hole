package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * **二级回复**在评论列表中的展示项 —— 对应 {@code GET /posts/{id}/comments}（3.5.2）。
 *
 * <p><b>⭐ 为什么回复用独立的 DTO，而不复用一级评论的 {@link CommentItemResponse}</b>
 *
 * <p>因为两者**字段不同、且层级不同**：
 * <table border="1">
 *   <caption>一级 vs 二级</caption>
 *   <tr><th></th><th>一级评论</th><th>二级回复</th></tr>
 *   <tr><td>有 {@code replies}</td><td>✅（内嵌回复）</td><td>❌ <b>结构上不可能有</b></td></tr>
 *   <tr><td>有 {@code isAuthor}</td><td>✅</td><td>❌ 不需要（前端不标"楼主"给回复）</td></tr>
 *   <tr><td>有 {@code replyToName}</td><td>❌</td><td>✅（{@code @} 谁）</td></tr>
 * </table>
 *
 * <p><b>⭐⭐ 让回复在类型上就无法包含 {@code replies}，是对"层级只允许两级"的第二道保险</b>：
 * 3.5.1 已经在写入侧拦住了第三层，这里再从<b>出参结构上</b>排除它的可能 ——
 * 即使将来有人误写了数据，接口也无法把它渲染成三层。
 * <b>写侧与读侧各设一道，比只靠写侧更稳妥。</b>
 */
@Data
public class CommentReplyResponse {

    private Long commentId;

    /** 回复者的匿名昵称（该帖内的稳定昵称） */
    private String displayName;

    /** 回复者的头像种子（前端本地生成几何头像） */
    private String avatarSeed;

    /**
     * 回复正文。
     *
     * <p><b>⚠️ 注意：这里<b>不含</b> {@code @某某} 前缀</b> ——
     * 文档示例里的 {@code "回复 @午后的海鸥：谢谢"} 是**前端拼接**的结果。
     *
     * <p>服务端只返回正文与 {@link #replyToName}，
     * 由前端决定用什么形式呈现（{@code @名字}、{@code 回复 名字：}、或点击跳转）。
     * <b>把展示形式留给前端，服务端只提供事实</b> ——
     * 否则将来改文案要动接口，且多端会各自不一致。
     */
    private String content;

    /**
     * 被回复者的匿名昵称（{@code @} 的对象）。
     *
     * <p><b>⭐ 它是"午后的海鸥"这样的匿名昵称，绝不是真实姓名</b>（BR-071）。
     *
     * <p><b>⚠️ 可能为 {@code null}</b>：若被回复的那条评论已被删除，
     * 服务端拿不到昵称。此时前端应只展示正文、不显示 {@code @} ——
     * <b>而不是显示"@{@code null}"或空字符串。</b>
     */
    private String replyToName;

    /** 该回复的点赞数（来自 {@code like_record}，{@code target_type = 'comment'}） */
    private Integer likeCount;

    private LocalDateTime createdAt;
}
