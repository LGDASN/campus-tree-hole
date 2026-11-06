package com.campus.treehole.service.impl;

import com.campus.treehole.entity.OperationLog;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import com.campus.treehole.mapper.OperationLogMapper;
import com.campus.treehole.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 操作日志写入实现（FR-ADMIN-003）。
 *
 * <p><b>⚠️ 本类刻意只依赖 {@code OperationLogMapper}，不依赖任何业务 Mapper</b>：
 * 日志写入必须尽可能"不失败"。依赖越少，因为别的东西出问题而写不进去的概率越低。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OperationLogServiceImpl implements OperationLogService {

    /** 理由截断长度，与 {@code operation_log.reason VARCHAR(500)} 一致 */
    private static final int REASON_MAX = 500;

    private final OperationLogMapper operationLogMapper;

    @Override
    public void record(OperationLog entry) {
        if (entry == null || entry.getAction() == null || entry.getOperatorId() == null) {
            // 走到这里说明切面取值失败（理论上不可达）。记 error 便于发现，但不抛异常 ——
            // 日志写不进去不应该让已经执行成功的管理操作变成失败。
            log.error("操作日志内容不完整，已跳过写入：action={}, operatorId={}",
                    entry == null ? null : entry.getAction(),
                    entry == null ? null : entry.getOperatorId());
            return;
        }

        // ⚠️ 兜底：数据库 reason 是 NOT NULL，且长度上限 500。
        //    这里主动截断而不是依赖数据库报错 —— 一条过长的理由不该让整条日志丢失。
        if (entry.getReason() == null || entry.getReason().isBlank()) {
            entry.setReason("未填写理由");
        } else if (entry.getReason().length() > REASON_MAX) {
            entry.setReason(entry.getReason().substring(0, REASON_MAX));
        }

        try {
            operationLogMapper.insert(entry);
            log.info("操作日志已记录：action={}, target={}#{}, operatorId={}",
                    entry.getAction(), entry.getTargetType(), entry.getTargetId(), entry.getOperatorId());
        } catch (Exception e) {
            // ⭐ 刻意吞掉异常（见接口注释的说明）：
            //    "管理操作成功但少一条日志" 远好于 "因为日志写不进去而拒绝执行管理操作"。
            log.error("⭐ 操作日志写入失败（不影响业务操作）：action={}, target={}#{}, 原因={}",
                    entry.getAction(), entry.getTargetType(), entry.getTargetId(), e.getMessage(), e);
        }
    }
    // ==================================================================================
    //  3.11.3 操作日志查询（只读）
    // ==================================================================================

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    @Override
    public com.campus.treehole.common.result.PageResult<com.campus.treehole.dto.response.OperationLogResponse> listLogs(
            Long operatorId, String action, String targetType, Long targetId,
            LocalDateTime startTime, LocalDateTime endTime, Integer page, Integer size) {

        int pageNo = normalizePage(page);
        int pageSize = normalizeSize(size);

        // ⭐ 时间区间颠倒要报错而不是返回空列表：
        //    管理员传反了却看到"没有记录"，会以为"这段时间没人动过"，而不是"我参数传错了"
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "startTime 不能晚于 endTime");
        }

        LambdaQueryWrapper<OperationLog> wrapper = new LambdaQueryWrapper<>();
        if (operatorId != null) {
            wrapper.eq(OperationLog::getOperatorId, operatorId);
        }
        if (action != null && !action.isBlank()) {
            wrapper.eq(OperationLog::getAction, action.trim());
        }
        if (targetType != null && !targetType.isBlank()) {
            wrapper.eq(OperationLog::getTargetType, targetType.trim());
        }
        if (targetId != null) {
            // ⭐ 按目标反查："这条帖子被谁动过" —— 审计的核心场景，走 idx_target
            wrapper.eq(OperationLog::getTargetId, targetId);
        }
        if (startTime != null) {
            wrapper.ge(OperationLog::getCreatedAt, startTime);
        }
        if (endTime != null) {
            wrapper.le(OperationLog::getCreatedAt, endTime);
        }
        // 最新的在最前（审计习惯：先看最近发生了什么）
        wrapper.orderByDesc(OperationLog::getId);

        Page<OperationLog> p = operationLogMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);

        List<com.campus.treehole.dto.response.OperationLogResponse> items =
                new ArrayList<>(p.getRecords().size());
        for (OperationLog log : p.getRecords()) {
            com.campus.treehole.dto.response.OperationLogResponse item =
                    new com.campus.treehole.dto.response.OperationLogResponse();
            item.setLogId(log.getId());
            item.setOperatorId(log.getOperatorId());
            item.setOperatorRole(log.getOperatorRole());
            item.setAction(log.getAction());
            item.setTargetType(log.getTargetType());
            item.setTargetId(log.getTargetId());
            item.setReason(log.getReason());
            // ⭐⭐ 快照**原样透传**：写入侧已约定只输出变更字段（不含内容全文）。
            //     这里绝不"顺便补全原文方便排查" —— 那会让 TTL 销毁失去意义。
            item.setBeforeSnapshot(log.getBeforeSnapshot());
            item.setAfterSnapshot(log.getAfterSnapshot());
            item.setCreatedAt(log.getCreatedAt());
            items.add(item);
        }
        return com.campus.treehole.common.result.PageResult.of(
                items, p.getTotal(), pageNo, pageSize);
    }

    private int normalizePage(Integer page) {
        if (page == null) {
            return 1;
        }
        if (page < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "page 必须从 1 开始");
        }
        return page;
    }

    private int normalizeSize(Integer size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > MAX_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + MAX_SIZE);
        }
        return size;
    }
}