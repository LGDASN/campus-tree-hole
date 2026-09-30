package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 审核任务 —— 对应表 {@code audit_task}（见《数据库设计.md》第二章第 8 节）。
 *
 * <p>汇总三个来源的待审内容：敏感词命中（{@code word}）/ 用户举报（{@code report}）/ AI 识别（{@code ai}）。
 *
 * <p><b>⭐⭐ {@link #priority} 绝不能直接 {@code ORDER BY}（最隐蔽的坑）</b>
 *
 * <p>它是 VARCHAR，直接按字符串排序会得到<b>字典序</b>：
 * <pre>
 *   high &lt; low &lt; medium &lt; urgent     ← 完全错误的顺序，不报错，极难发现
 * </pre>
 * 必须用 {@code FIELD()} 显式指定：
 * <pre>{@code
 * ORDER BY FIELD(priority,'urgent','high','medium','low'), created_at ASC
 * }</pre>
 * 顺序常量见 {@code AuditPriority.codesInOrder()}，<b>不要在 XML 里硬编码</b>。
 *
 * <p><b>⭐ {@link #status} 的并发处置靠条件更新</b>：
 * <pre>{@code
 * UPDATE audit_task SET status='done', result=?, reason=? WHERE id=? AND status <> 'done';
 * // 受影响行数=0 说明已被他人处置，返回 20006（AUDIT_TASK_HANDLED）
 * }</pre>
 * 这保证两个人同时点"处置"时只有一个人成功，另一个收到明确提示。
 */
@Data
@TableName("audit_task")
public class AuditTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 目标类型：post 帖子 / comment 评论 */
    private String targetType;

    /** 目标 ID */
    private Long targetId;

    /** 来源 —— 见 {@code AuditSource}（word/report/ai） */
    private String source;

    /** ⭐ 优先级 —— 见 {@code AuditPriority}（low/medium/high/urgent）。<b>排序必须用 FIELD()</b> */
    private String priority;

    /** AI 风险分 0~1（source=ai 时有值） */
    private BigDecimal machineScore;

    /** 状态：pending 待领取 / processing 处理中 / done 已完成 */
    private String status;

    /** 处理人 ID */
    private Long assigneeId;

    /** 超时时间点（urgent = 创建后 15 分钟，超时前端高亮提醒） */
    private LocalDateTime deadlineAt;

    /** 处置结果 —— 见 {@code AuditResult}（pass/limit/block/ban） */
    private String result;

    /** ⭐ 处置理由（必填，同步告知作者 —— 只处置不告知会激化矛盾） */
    private String reason;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /** 是否已超时未处理（供前端高亮） */
    public boolean isOverdue() {
        return deadlineAt != null
                && !"done".equals(status)
                && deadlineAt.isBefore(LocalDateTime.now());
    }
}
