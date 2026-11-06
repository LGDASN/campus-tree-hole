package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.AuditTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 审核任务 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐⭐ 队列排序必须用 {@code FIELD()}，不能直接 {@code orderByAsc(AuditTask::getPriority)}</b>
 *
 * <p>{@code priority} 是 VARCHAR，按字符串排序会得到<b>字典序</b>：
 * <pre>
 *   high &lt; low &lt; medium &lt; urgent     ← 完全错误，且不报错，极难发现
 * </pre>
 * 正确写法（顺序常量取自 {@code AuditPriority.codesInOrder()}，不要在代码里硬编码）：
 * <pre>{@code
 * String field = String.join("','", AuditPriority.codesInOrder());
 * auditTaskMapper.selectList(new LambdaQueryWrapper<AuditTask>()
 *         .eq(AuditTask::getStatus, "pending")
 *         .last("ORDER BY FIELD(priority,'" + field + "'), created_at ASC"));
 * }</pre>
 * 用 {@code @Select} 注解或 XML 写死 {@code FIELD('urgent','high',...)} 也行，
 * 但那样枚举与 SQL 两处顺序可能不一致，<b>改枚举时容易漏改 SQL</b>。
 *
 * <p><b>⭐ 并发处置靠条件更新（乐观锁）</b>：
 * <pre>{@code
 * int rows = auditTaskMapper.update(null, new LambdaUpdateWrapper<AuditTask>()
 *         .eq(AuditTask::getId, taskId)
 *         .ne(AuditTask::getStatus, "done")          // ⭐ 幂等判据
 *         .set(AuditTask::getStatus, "done")
 *         .set(AuditTask::getResult, result)
 *         .set(AuditTask::getReason, reason)
 *         .set(AuditTask::getAssigneeId, auditorId));
 * if (rows == 0) {
 *     throw new BizException(ErrorCode.AUDIT_TASK_HANDLED);   // 20006：已被他人处置
 * }
 * }</pre>
 * 这样两个审核员同时点"处置"时只有一人成功，另一人收到明确提示，
 * 而不是两人都"成功"导致重复扣分或重复通知。
 */
public interface AuditTaskMapper extends BaseMapper<AuditTask> {

    /**
     * 统计某用户的**累计违规次数**（审核详情页 {@code previousViolations}，3.8.2）。
     *
     * <p><b>⭐⭐ 为什么返回"次数"而不是"用户"</b>（文档 3.8.2）：
     * 审核员需要"这个人是不是惯犯"来判断<b>处置力度</b>，
     * 但<b>不需要知道他是谁</b> —— 用聚合信息替代身份信息，是隐私与治理的平衡点。
     *
     * <p><b>⭐ 为什么可以接受这个 JOIN</b>：
     * 它 JOIN 的是 {@code anonymous_identity} 与 {@code post}，
     * <b>不碰 {@code user} 表</b>（审核模块的硬约束是"禁止 JOIN user"，
     * 见 {@code NoIdentityLeakTest.auditModuleNeverTouchesUserTable}）。
     * 入参 {@code userId} 由处置流程（反查入口）提供，本查询只输出<b>一个整数</b>。
     *
     * <p><b>⚠️ 只统计"已产生处置"的任务</b>：{@code status='done'} 且结果属于
     * {@code limit / block / ban}。若把 {@code pass} 也算进去，
     * "违规次数"会把被误判后平反的内容也算上，审核员据此加重处置就会冤枉人。
     *
     * <p>⚠️ 关联条件里的 {@code p.id = t.target_id} <b>必须同时在 ON 里限定
     * {@code t.target_type = 'post'}</b>：漏掉会把"评论任务的 target_id"
     * 误当成帖子 id 去关联，统计出完全无关的数字（且不报错）。
     *
     * @param userId 内容作者的 userId（由 {@code AuthService} 的反查入口提供）
     * @return 累计违规次数（0 表示无前科）
     */
    @Select("SELECT COUNT(*) FROM audit_task t "
            + "JOIN post p ON p.id = t.target_id AND t.target_type = 'post' "
            + "JOIN anonymous_identity ai ON ai.id = p.anonymous_identity_id "
            + "WHERE ai.user_id = #{userId} AND t.status = 'done' "
            + "AND t.result IN ('limit','block','ban')")
    int countPreviousViolations(@Param("userId") Long userId);

    /**
     * **条件更新**任务为已处置（乐观锁，3.8.3）。
     *
     * <p><b>⭐⭐ 为什么用条件更新而不是加锁</b>（文档 3.8.3）：
     * 两个审核员同时点"处置"时，<b>只有一人应成功</b>，另一人必须收到
     * "已被他人处理"（{@code 20006}）。做法是
     * {@code WHERE id = ? AND status <> 'done'}：
     * 受影响行数为 0 就说明它已经是 {@code done} 了。
     * <b>用条件更新比加锁简单得多，且天然幂等</b>。
     *
     * <p><b>⚠️ 为什么不先 {@code selectById} 判断状态再更新</b>：
     * 那中间有一个窗口，两人都读到 {@code pending}、都去更新 ——
     * 这就是典型的"先查后写"竞态，两边都会"成功"。
     *
     * <p><b>⚠️ {@code reason} 必须非空</b>（{@code operation_log.reason} 是 NOT NULL，
     * 且这里存的是"给作者看的处置理由"，空值会让作者只看到"被处置了"却不知为何）。
     *
     * @return 实际影响行数（0 = 已被他人处置）
     */
    @Update("UPDATE audit_task SET status = 'done', result = #{result}, reason = #{reason}, "
            + "assignee_id = #{assigneeId}, updated_at = NOW(3) "
            + "WHERE id = #{id} AND status <> 'done'")
    int markDoneIfPending(@Param("id") Long id,
                          @Param("result") String result,
                          @Param("reason") String reason,
                          @Param("assigneeId") Long assigneeId);
}
