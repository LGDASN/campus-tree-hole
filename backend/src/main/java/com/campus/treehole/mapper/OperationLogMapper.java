package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.OperationLog;

/**
 * 操作审计日志 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐⭐ 本 Mapper 只允许 {@code insert} 与查询，绝不允许 {@code delete} / {@code update}</b>
 * （NFR-S-010）。
 *
 * <p>审计日志的价值就在<b>不可篡改</b>：如果管理端能删日志，日志就失去全部意义 ——
 * 滥用者的第一步就是删掉自己的记录。
 * <b>代码评审时如果看到对 operation_log 的删除或修改，直接判为缺陷。</b>
 *
 * <p><b>⭐ 写入方式：统一走 {@code @OperationLog} 注解 + AOP 切面</b>，
 * 不许在各 Service 里手工 {@code insert}（会漏记、格式会不一致）。
 * 切面在方法返回后统一写入，包含操作人、角色、目标、理由与前后快照。
 *
 * <p><b>⚠️ 快照只记录变更的字段</b>（如 {@code {"status":"blocked"}}），
 * <b>刻意不把整篇内容抄进日志</b> ——
 * 日志长期保留，若抄了内容全文，等于内容"删了还在"，与 TTL 销毁机制直接冲突。
 */
public interface OperationLogMapper extends BaseMapper<OperationLog> {
}
