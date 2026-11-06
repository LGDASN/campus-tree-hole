package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 删除评论响应 —— 对应 {@code DELETE /comments/{id}}（《接口文档.md》3.5.3）。
 *
 * <p><b>⭐ 为什么不直接返回 {@code Result<Void>}</b>
 *
 * <p>契约上两者都可以（文档给的是 {@code data: null}），但本类多做两件对项目有实际价值的事：
 *
 * <p><b>① 让操作日志能记下"删了什么"</b>（FR-INT-005 要求"保留操作日志"）：
 * {@code @LogOperation} 切面从<b>返回值</b>取 {@code after_snapshot} 与 {@code target_id}。
 * 若返回 {@code Void}，那条审计日志的 {@code target_id} 会是 null ——
 * <b>不报错，但审计时查不到"这条日志说的是哪条评论"</b>（切面注释里称这种情况为
 * "需要靠 {@code Snapshotable} 补上"）。
 *
 * <p><b>② 告诉调用方"连带删了几条回复"</b>：
 * 删除一级评论会级联删掉其下的二级回复。若响应里不体现，
 * 用户（和前端）会以为"只删了我那一条"，<b>而实际上别人的回复也一起消失了</b>。
 * 把这个数字显式返回，前端才能给出诚实的提示
 * （例如"已删除，同时移除了 3 条回复"）。
 *
 * <p><b>⭐⭐ 快照只含"变更了什么"，绝不含评论正文</b>：
 * {@code operation_log} 是长期留存的审计表，
 * <b>把用户内容全文复制进去等于让"已删除"的内容在日志里永久可读</b> ——
 * 那会让软删除的隐私承诺失效。
 */
@Data
public class CommentDeleteResponse implements OperationLogAspect.Snapshotable {

    /** 被删除的评论 ID */
    private Long commentId;

    /**
     * **连带删除的二级回复条数**（仅当删的是一级评论时可能非 0）。
     *
     * <p>删二级回复时恒为 0。
     */
    private Integer deletedReplyCount;

    private LocalDateTime deletedAt;

    /**
     * 变更后快照 —— **只含变更字段，不含评论正文**。
     *
     * <p>格式与 {@code SchoolCreateResponse} 一致（手工拼 JSON，
     * 避免为一个三字段对象引入序列化依赖）。
     */
    @Override
    public String toSnapshotJson() {
        return "{\"id\":" + commentId
                + ",\"status\":\"deleted\""
                + ",\"deletedReplyCount\":" + (deletedReplyCount == null ? 0 : deletedReplyCount)
                + "}";
    }

    /** 目标 ID —— 让审计日志的 {@code target_id} 指向被删的评论 */
    @Override
    public Long toTargetId() {
        return commentId;
    }
}
