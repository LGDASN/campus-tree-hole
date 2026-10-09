package com.campus.treehole.service.impl;

import com.campus.treehole.entity.OperationLog;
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
}
