package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * **一级评论**在评论列表中的展示项 —— 对应 {@code GET /posts/{id}/comments}（3.5.2）。
 *
 * <p><b>⭐⭐ 本 DTO 同样不含任何身份标识</b>（由 {@code NoIdentityLeakTest} 自动断言）：
 * 不含 {@code userId}、**不含 {@code anonymousIdentityId}**、不含 {@code phone} / {@code ip}。
 *
 * <p><b>⭐ 尤其是 {@code anonymousIdentityId}</b>：与帖子列表同理 ——
 * 它是**稳定主键**，爬虫按它分组就能把同一人在多个帖子下的评论串成完整时间线，
 * 昵称的随机化会被完全绕过。前端渲染只需要 {@code displayName} + {@code avatarSeed}。
 */
@Data
public class CommentItemResponse {

    private Long commentId;

    /** 评论者的匿名昵称（该帖内的稳定昵称） */
    private String displayName;

    /** 评论者的头像种子（前端本地生成几何头像） */
    private String avatarSeed;

    /** 评论正文（已按 {@code replace} 档打码） */
    private String content;

    /**
     * ⭐ **该评论者是不是本帖的楼主**（BR-042）—— 前端据此打"楼主"标签。
     *
     * <p><b>⭐⭐ 判定依据是"身份是否相同"，而不是反查 userId</b>：
     * 评论复用该帖的匿名身份，楼主的身份就是 {@code post.anonymous_identity_id}。
     * 因此 {@code comment.anonymousIdentityId == post.anonymousIdentityId}
     * 即说明"这条评论是楼主发的"。
     *
     * <p>这比"反查评论者 userId、再反查帖子作者 userId、比较两者"更直接，
     * 且<b>不需要任何身份反查</b>（少一次敏感操作）。
     *
     * <p><b>⚠️ 这个标记只说明"此人是本帖楼主"，不暴露楼主在其他帖子的身份</b> ——
     * 它只是一个布尔值，拿不到任何可用于关联的信息。
     */
    private Boolean isAuthor;

    /** 该评论的点赞数（来自 {@code like_record}，{@code target_type = 'comment'}） */
    private Integer likeCount;

    private LocalDateTime createdAt;

    /**
     * 内嵌的二级回复（**最多 3 条**，见 {@code CommentService.listComments} 的说明）。
     *
     * <p><b>⭐ 为什么内嵌</b>：一次请求拿到两层结构，前端不必为每条一级评论再查一次回复
     * （那会是 N+1 次请求）。
     *
     * <p><b>⚠️ 为什么限制 3 条</b>：内嵌的代价是<b>单页数据量偏大</b> ——
     * 一页 10 条一级评论，若每条带 50 条回复，单次响应就有 500 条。
     * 限制 3 条让响应体大小可预期。
     *
     * <p><b>⚠️ 无回复时是空数组，不是 {@code null}</b>：
     * 前端可以直接 {@code v-for} 而不用判空。
     */
    private List<CommentReplyResponse> replies;
}
