package com.campus.treehole.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 操作日志里出现过的操作类型 —— {@code GET /admin/operation-logs/actions}。
 *
 * <p><b>⭐ 为什么筛选项不写死在前端</b>：
 * 操作类型会随后端新增功能持续增加（如本学期新增的 {@code DELETE_SCHOOL}）。
 * 前端写死一份列表，结果是<b>新操作的日志查不出来</b>，而且不会报错 ——
 * 管理员会以为"没人做过这个操作"。
 *
 * <p>这里直接从 {@code operation_log} 聚合真实出现过的 action，
 * 前端按需展示并带上条数（顺便能看出哪类操作最频繁）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OperationLogActionResponse {

    /** 操作类型（如 {@code EDIT_USER_STATUS}） */
    private String action;

    /** 该类型日志条数 */
    private Long count;
}
