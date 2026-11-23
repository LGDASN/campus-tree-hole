package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 「我的评论」列表项 —— {@code GET /user/comments}（3.1.7）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么必须带 {@link PostBrief}（所属帖子摘要）</h2>
 *
 * <p><b>评论脱离上下文没有意义</b>—— 用户看到「抱抱，期末周大家都这样」
 * 想不起来自己是在回哪个帖。
 *
 * <p><b>⭐ 而且必须由本接口一次带出来</b>：若只返回 {@code postId}，
 * 前端要为列表里<b>每条评论</b>再发一次请求取摘要 —— <b>这是典型的 N+1</b>。
 */
@Data
public class MyCommentItemResponse {

    private Long commentId;

    private String content;

    /** 该评论在帖子内使用的匿名昵称（**只给昵称，不给 identityId**） */
    private String displayName;

    /**
     * 父评论 ID（{@code null} 表示直接评论帖子）。
     *
     * <p><b>⭐ 为什么只返回 parentId 就够</b>：本项目评论最多二级，
     * 前端不需要树结构；有 parentId 就能在 UI 上标注"这是一条回复"。
     */
    private Long parentId;

    /** {@code published} / {@code pending} / {@code blocked} */
    private String status;

    private LocalDateTime createdAt;

    /** 所属帖子摘要 */
    private PostBrief post;

    /**
     * 帖子摘要。
     *
     * <p><b>⭐ {@code status} 一定要返回</b>：若原帖已被销毁（{@code destroyed}）
     * 或删除，评论的展示策略与外链行为都不同 ——
     * 前端应把该评论<b>置灰且不可点击跳转</b>，
     * 否则会跳到「内容已销毁」的页面，<b>体验很差</b>。
     *
     * <p><b>⚠️ {@code post} 可能为 {@code null}</b>：帖子被删除后，
     * 摘要就取不到了 —— 此时前端应显示"原帖已删除"。
     * <b>不要为了"数据完整"去伪造一个空帖子对象</b>：
     * 那会让前端无法区分"帖子还在但内容为空"与"帖子没了"。
     */
    @Data
    public static class PostBrief {

        private Long postId;

        /** ⭐ 原帖标题（评论列表用它代替"半截正文"，与列表/热门区口径一致） */
        private String title;

        /** 帖子正文摘要（截断到 30 字） */
        private String contentSnippet;

        /** 帖子状态：{@code published} / {@code pending} / {@code blocked} / {@code destroyed} */
        private String status;
    }
}
