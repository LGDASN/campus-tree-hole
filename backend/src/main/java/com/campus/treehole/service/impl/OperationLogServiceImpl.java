package com.campus.treehole.service.impl;

import com.campus.treehole.entity.OperationLog;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

        LambdaQueryWrapper<OperationLog> wrapper = filterWrapper(
                operatorId, action, targetType, targetId, startTime, endTime);
        // 最新的在最前（审计习惯：先看最近发生了什么）
        wrapper.orderByDesc(OperationLog::getId);

        Page<OperationLog> p = operationLogMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);

        List<com.campus.treehole.dto.response.OperationLogResponse> items =
                new ArrayList<>(p.getRecords().size());
        for (OperationLog log : p.getRecords()) {
            items.add(toResponse(log));
        }
        return com.campus.treehole.common.result.PageResult.of(
                items, p.getTotal(), pageNo, pageSize);
    }

    /**
     * 构造筛选条件（列表与导出<b>共用</b>，保证"看到的"与"导出的"完全一致）。
     *
     * <p><b>⭐ 时间区间颠倒要报错而不是返回空列表</b>：管理员传反了却看到"没有记录"，
     * 会以为"这段时间没人动过"，而不是"我参数传错了"。
     */
    private LambdaQueryWrapper<OperationLog> filterWrapper(
            Long operatorId, String action, String targetType, Long targetId,
            LocalDateTime startTime, LocalDateTime endTime) {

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
        return wrapper;
    }

    private com.campus.treehole.dto.response.OperationLogResponse toResponse(OperationLog log) {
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
        return item;
    }

    // ==================================================================================
    //  导出与筛选项（只读）
    // ==================================================================================

    @Override
    public com.campus.treehole.dto.response.OperationLogExportResponse exportLogs(
            Long operatorId, String action, String targetType, Long targetId,
            LocalDateTime startTime, LocalDateTime endTime) {

        // total 用不带排序的条件单独查：带 ORDER BY 的 COUNT 虽然 MySQL 能跑，
        // 但没必要把一个聚合查询变成可能受排序影响的行为
        Long totalObj = operationLogMapper.selectCount(
                filterWrapper(operatorId, action, targetType, targetId, startTime, endTime));
        long total = totalObj == null ? 0L : totalObj;

        LambdaQueryWrapper<OperationLog> wrapper = filterWrapper(
                operatorId, action, targetType, targetId, startTime, endTime);
        wrapper.orderByDesc(OperationLog::getId);
        // ⭐ 多取一条用于判断"是否被截断"，避免把"刚好 10000 条"误报成截断
        wrapper.last("LIMIT " + (EXPORT_MAX + 1));
        List<OperationLog> rows = operationLogMapper.selectList(wrapper);

        boolean truncated = rows.size() > EXPORT_MAX;
        if (truncated) {
            rows = rows.subList(0, EXPORT_MAX);
        }

        String csv = toCsv(rows);
        com.campus.treehole.dto.response.OperationLogExportResponse resp =
                new com.campus.treehole.dto.response.OperationLogExportResponse();
        resp.setContent(csv);
        resp.setTotal(total);
        resp.setExported(rows.size());
        resp.setTruncated(truncated);
        resp.setFileName("operation-logs-"
                + LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                + ".csv");
        log.info("操作日志导出：operatorId={}, action={}, targetType={}, targetId={}, 导出={}条, 截断={}",
                operatorId, action, targetType, targetId, rows.size(), truncated);
        return resp;
    }

    @Override
    public List<com.campus.treehole.dto.response.OperationLogActionResponse> listActions() {
        List<Map<String, Object>> rows = operationLogMapper.countByAction();
        List<com.campus.treehole.dto.response.OperationLogActionResponse> result = new ArrayList<>();
        if (rows == null) {
            return result;
        }
        for (Map<String, Object> row : rows) {
            Object action = firstNonNull(row, "action", "ACTION");
            if (action == null) {
                continue;
            }
            Object cnt = firstNonNull(row, "cnt", "CNT", "count", "COUNT");
            long count = cnt instanceof Number n ? n.longValue() : 0L;
            result.add(new com.campus.treehole.dto.response.OperationLogActionResponse(
                    String.valueOf(action), count));
        }
        return result;
    }

    /**
     * 生成 CSV 文本。
     *
     * <p><b>⭐ 必须转义</b>：理由与快照里可能出现英文逗号、双引号、换行 ——
     * 不转义会让一条日志在 Excel 里被拆成好几列/好几行，导出文件看起来"数据错乱"。
     * 规则按 RFC 4180：含特殊字符的字段用双引号包裹，内部双引号写两次。
     *
     * <p><b>⭐ 带 UTF-8 BOM</b>：否则 Windows 版 Excel 直接用 GBK 打开，中文全是乱码。
     */
    private String toCsv(List<OperationLog> rows) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("日志ID,时间,操作人ID,操作人角色,操作类型,目标类型,目标ID,操作理由,变更前快照,变更后快照\r\n");
        java.time.format.DateTimeFormatter fmt =
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        for (OperationLog log : rows) {
            sb.append(csvCell(log.getId() == null ? null : String.valueOf(log.getId()))).append(',');
            sb.append(csvCell(log.getCreatedAt() == null ? null : fmt.format(log.getCreatedAt()))).append(',');
            sb.append(csvCell(log.getOperatorId() == null ? null : String.valueOf(log.getOperatorId()))).append(',');
            sb.append(csvCell(log.getOperatorRole())).append(',');
            sb.append(csvCell(log.getAction())).append(',');
            sb.append(csvCell(log.getTargetType())).append(',');
            sb.append(csvCell(log.getTargetId() == null ? null : String.valueOf(log.getTargetId()))).append(',');
            sb.append(csvCell(log.getReason())).append(',');
            sb.append(csvCell(log.getBeforeSnapshot())).append(',');
            sb.append(csvCell(log.getAfterSnapshot())).append("\r\n");
        }
        return sb.toString();
    }

    private static String csvCell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static Object firstNonNull(Map<String, Object> row, String... keys) {
        for (String k : keys) {
            Object v = row.get(k);
            if (v != null) {
                return v;
            }
        }
        return null;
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