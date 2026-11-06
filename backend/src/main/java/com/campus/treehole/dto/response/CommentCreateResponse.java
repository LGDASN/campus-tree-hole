package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 发表评论响应 —— 对应 {@code POST /posts/{id}/comments}（《接口文档.md》3.5.1）。
 *
 * <p><b>⭐ 为什么要返回 {@code displayName}</b>：
 * 前端需要立即渲染出"我以『午后的海鸥』的身份评论了" ——
 * 与发布前的预览形成闭环。
 *
 * <p>若不返回昵称，前端要么自己再查一次（多一次往返），
 * 要么显示成"评论成功"而不告诉用户用了什么身份 ——
 * <b>后者会让用户对匿名机制产生不确定感（"我这次是用哪个名字发的？"）。</b>
 *
 * <p><b>⚠️ 本 DTO 只含 4 个字段，刻意不含 {@code avatarSeed}</b>：
 * 发表成功后的即时渲染用不到头像（评论列表接口会返回），
 * <b>少返回一个字段就少一处将来可能泄露的东西</b>。
 * 若前端确实需要，再加也不迟 —— 而反过来（先返回、后来想撤）会破坏契约。
 */
@Data
public class CommentCreateResponse {

    /** 新评论 ID */
    private Long commentId;

    /**
     * 本次使用的匿名昵称。
     *
     * <p><b>⭐⭐ 它必须是"与该帖内其它发言一致"的昵称</b>：
     * 同一用户在同一个帖子内多次评论，昵称必须相同（BR-041）——
     * 否则用户会发现"我每次评论都换个名字"，从而对身份机制失去信任。
     * 这由复用 {@code getOrCreateIdentity(postId, userId)} 保证。
     */
    private String displayName;

    /**
     * 评论状态：{@code published} 或 {@code pending}（命中拦截级词条时）。
     *
     * <p><b>⭐ 与发帖同理，{@code pending} 时接口仍返回 {@code code=0}</b> ——
     * 它是"受理成功、等待审核"，不是失败。
     * 若返回错误码，用户会以为评论失败而反复重试，
     * <b>产生大量重复待审评论</b>。
     *
     * <p>前端据此展示"评论正在审核"。
     */
    private String status;

    private LocalDateTime createdAt;
}
