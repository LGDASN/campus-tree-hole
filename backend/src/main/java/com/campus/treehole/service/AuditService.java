package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.AuditTaskResponse;

/**
 * 审核服务（《接口文档.md》3.8）—— 治理闭环的核心。
 *
 * <p><b>当前实现范围</b>：审核队列 3.8.1。任务详情/处置（3.8.2/3.8.3）与处置理由（3.8.4）后续补充。
 *
 * <p><b>⭐⭐⭐ 本服务的最高约束：审核端零身份泄露</b>
 * （《项目结构文档.md》硬约束、《开发流程文档.md》阶段四任务 12）。
 * 所有出参<b>不得含 {@code userId}</b>，相关查询<b>禁止 JOIN {@code user} 表</b>。
 * 审核员的职责是判断"内容是否违规"，不是"谁发的"。
 */
public interface AuditService {

    /**
     * 审核队列 —— {@code GET /audit/tasks}（3.8.1）。
     *
     * <p><b>⭐⭐ 排序必须用 {@code FIELD()} 显式指定优先级顺序</b>：
     * {@code priority} 是 VARCHAR，直接 {@code ORDER BY priority} 会得到
     * <b>字典序</b>{@code high < low < medium < urgent} ——
     * <b>最紧急的 urgent 会排到最后，而且不报错，极其隐蔽</b>。
     * 正确顺序：{@code urgent > high > medium > low}，
     * 同优先级内按 {@code created_at ASC}（<b>先来的先处理</b>）。
     *
     * <p><b>⚠️ 游标语义（本项目的一处实现取舍，已写入接口文档）</b>：
     * 排序是「"优先级 + 时间"的复合序」，而契约里的 {@code cursor} 只有一个 long。
     * 因此本实现把 {@code cursor} 定义为「上一页最后一条任务的 ID」，
     * 服务端在翻页时<b>反查该任务的优先级权重</b>，据
     * {@code (rank, id)} 复合条件定位下一页：
     * <pre>
     *   WHERE FIELD(priority,...) &gt; cursorRank
     *      OR (FIELD(priority,...) = cursorRank AND id &gt; cursorId)
     * </pre>
     * 这样才能保证<b>跨页不重不漏</b>。
     * 若只用 {@code id > cursor}，一个"id 更小但优先级更高"的任务会被永久跳过。
     *
     * @param status   状态筛选，默认 {@code pending}
     * @param source   来源筛选（可空）
     * @param priority 优先级筛选（可空）
     * @param cursor   游标（上一页最后一条任务 ID），首页传 {@code null}
     * @param size     每页条数，默认 20、最大 100
     * @return 游标分页的审核任务列表
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 状态/来源/优先级取值非法、`size` 或 `cursor` 非法
     */
    CursorResult<AuditTaskResponse> listTasks(String status, String source, String priority,
                                              Long cursor, Integer size);
}
