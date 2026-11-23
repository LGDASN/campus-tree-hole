package com.campus.treehole.service;

import com.campus.treehole.entity.OperationLog;

/**
 * 操作日志写入服务 —— {@code operation_log} 的<b>唯一写入入口</b>（FR-ADMIN-003）。
 *
 * <p><b>⭐⭐ 本表只增不改不删</b>（NFR-S-010）：审计日志的价值就在<b>不可篡改</b>。
 * 如果管理端能删日志，日志就失去全部意义 —— 滥用者的第一步就是删掉自己的记录。
 * 因此本接口<b>刻意只提供 record 一个方法</b>，没有 update / delete。
 *
 * <p><b>⭐ 调用方式：由 {@code OperationLogAspect} 自动调用，业务代码不应直接用它</b>。
 * 在方法上标 {@code @LogOperation(action=..., target=...)} 即可，
 * 切面会负责取操作人、理由、目标与前后快照。
 * <b>直接注入本服务手工写日志，等于绕过了统一入口</b>，会被评审判为缺陷。
 */
public interface OperationLogService {

    /**
     * 记录一条操作日志。
     *
     * <p><b>⚠️ 本方法允许 {@code entry} 的部分字段为空</b>（如 {@code config} 类操作没有 targetId），
     * 但 {@code operatorId} / {@code action} / {@code reason} <b>必须非空</b> ——
     * 数据库中这三列是 {@code NOT NULL}，且"无理由的处置等于无法追责"。
     *
     * <p><b>⭐ 失败不抛异常</b>：写日志失败绝不能让管理操作本身失败。
     * 设想管理员正在封禁一个恶意账号，日志表恰好写不进去 ——
     * 此时<b>拒绝执行封禁</b>显然比"封禁成功但少一条日志"更糟。
     * 因此内部捕获异常并记 error 日志，由运维从应用日志里发现。
     *
     * @param entry 日志内容（operatorId / action / reason 必须已填）
     */
    void record(OperationLog entry);
    // ==================================================================================
    //  查询（3.11.3）
    // ==================================================================================

    /**
     * 操作日志列表 —— {@code GET /admin/operation-logs}（3.11.3）。
     *
     * <p><b>⭐⭐⭐ 只读，本项目<b>不提供</b>删除日志的接口</b>：
     * 审计日志的价值就在不可篡改 —— 如果管理端能删日志，
     * <b>滥用者第一步就是删掉自己的记录</b>，日志就失去了全部意义。
     *
     * <p><b>⭐⭐ 支持按 {@code targetId} 反查</b>：回答"这条帖子被谁动过、按什么理由"
     * 是审计的核心场景，靠 {@code idx_target} 索引。
     *
     * @param operatorId 操作人（可空）
     * @param action     操作类型（可空）
     * @param targetType 目标类型（可空）
     * @param targetId   目标 ID（可空）
     * @param startTime  起始时间（可空，含）
     * @param endTime    结束时间（可空，含）
     * @param page       页码（从 1 起）
     * @param size       每页条数（默认 20、最大 100）
     * @return 普通分页结果
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 参数非法（含时间区间颠倒）
     */
    com.campus.treehole.common.result.PageResult<com.campus.treehole.dto.response.OperationLogResponse> listLogs(
            Long operatorId, String action, String targetType, Long targetId,
            java.time.LocalDateTime startTime, java.time.LocalDateTime endTime,
            Integer page, Integer size);

    // ==================================================================================
    //  导出与筛选项（只读）
    // ==================================================================================

    /**
     * 按当前筛选条件导出 CSV —— {@code GET /admin/operation-logs/export}。
     *
     * <p><b>⭐ 导出沿用与列表完全相同的筛选条件</b>：否则管理员看到的列表与下载的文件
     * 对不上，却无法判断是哪一边错了 —— 这在审计场景里是不可接受的。
     *
     * <p>单次上限 {@value #EXPORT_MAX} 条（超出置 {@code truncated=true}）。
     * 导出是只读操作，<b>不写库、不提供删除入口</b>。
     */
    com.campus.treehole.dto.response.OperationLogExportResponse exportLogs(
            Long operatorId, String action, String targetType, Long targetId,
            java.time.LocalDateTime startTime, java.time.LocalDateTime endTime);

    /**
     * 日志中出现过的操作类型（含条数）—— {@code GET /admin/operation-logs/actions}。
     *
     * <p>前端筛选项由此动态生成，避免"新增了操作类型但筛不到"的静默缺陷。
     */
    java.util.List<com.campus.treehole.dto.response.OperationLogActionResponse> listActions();

    /** 单次导出行数上限（CSV 文本随响应下发，必须有上限） */
    int EXPORT_MAX = 10000;
}