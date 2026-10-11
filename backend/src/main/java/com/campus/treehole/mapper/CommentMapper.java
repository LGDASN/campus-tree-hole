package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Comment;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 评论 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 二级评论的查询方式</b>：一次查出该帖全部评论，在 Service 层按
 * {@code parentId} 组装成两级树 —— 不要用递归查库（N+1 问题）。
 * 每个父评论只返回最近 3 条回复，其余前端点"展开更多"再取。
 *
 * <p><b>⚠️ 层级校验必须在写库前完成</b>：插入二级评论前要先查父评论，
 * 确认其 {@code parentId} 为 NULL（即父评论必须是一级评论），
 * <b>不能只信前端传参</b> —— 否则可以构造请求把评论挂到二级评论下，形成无限嵌套。
 */
public interface CommentMapper extends BaseMapper<Comment> {

    /**
     * ⭐ 批量软删除某帖下的**全部**评论（级联隐藏，见 3.4.3）。
     *
     * <p><b>⭐⭐ 为什么用一条 UPDATE 而不是"查出来再逐条删"</b>：
     * <ul>
     *   <li><b>性能</b>：查询 + N 次更新要 N+1 次数据库往返；
     *       一条 UPDATE 就够。评论多的帖子差异很明显</li>
     *   <li><b>正确性</b>：逐条删在并发下可能漏掉"查询之后新插入的评论"，
     *       形成孤儿评论；一条 UPDATE 的 WHERE 在<b>执行瞬间</b>求值，范围是精确的</li>
     * </ul>
     *
     * <p><b>⚠️ 为什么同时置 {@code status = 'deleted'}</b>：
     * 与 {@code PostMapper.softDeleteById} 同理 ——
     * 只改 {@code deleted_at} 会让 {@code status} 仍写 {@code 'published'}，
     * <b>同一行里两个字段互相矛盾</b>。
     *
     * <p><b>⚠️ {@code deleted_at IS NULL} 是幂等护栏</b>：
     * 重复调用（如并发删除、或删除后又删）不会覆盖首次的删除时间 ——
     * <b>首次删除时间是有意义的审计信息</b>，不该被后续调用刷掉。
     *
     * <p><b>⚠️ 只改评论的 {@code deleted_at}，不动 {@code post.comment_count}</b>：
     * 那是个展示用的冗余计数，帖子都删了，它的值不再有人看。
     * 而且扣减它需要知道"删了几条"，多一次查询、还可能与实际不一致。
     *
     * @param postId 帖子 ID
     * @return 被隐藏的评论条数（日志用；0 表示该帖本来就没有评论）
     */
    @Update("UPDATE comment SET status = 'deleted', deleted_at = NOW() "
            + "WHERE post_id = #{postId} AND deleted_at IS NULL")
    int softDeleteByPostId(@Param("postId") Long postId);
}
