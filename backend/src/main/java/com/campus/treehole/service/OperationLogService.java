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
}
