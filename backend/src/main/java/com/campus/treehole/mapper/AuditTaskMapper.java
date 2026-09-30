package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.AuditTask;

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
}
