package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.OperationLog;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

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

    /**
     * 聚合日志里真实出现过的操作类型与条数。
     *
     * <p><b>⭐ 为什么用显式 {@code @Select} 而不是 {@code QueryWrapper.groupBy}</b>：
     * 本项目实测 MyBatis-Plus 的 groupBy 返回结构不可靠（见
     * {@code UserMapper.countGroupBySchool} 的注释），而筛选下拉框一旦读错，
     * 表现是"筛选项少了"——<b>不报错，但审计时查不到东西</b>。
     *
     * <p>⚠️ 只读聚合，不改变"日志只增不删"的约束。
     */
    @Select("SELECT action, COUNT(*) AS cnt FROM operation_log "
            + "GROUP BY action ORDER BY cnt DESC, action ASC")
    List<Map<String, Object>> countByAction();
}
