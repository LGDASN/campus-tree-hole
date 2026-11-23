package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.request.AuditHandleRequest;
import com.campus.treehole.dto.response.AuditHandleResponse;
import com.campus.treehole.dto.response.AuditTaskDetailResponse;
import com.campus.treehole.dto.response.AuditReasonResponse;
import com.campus.treehole.dto.response.AuditTaskResponse;

import java.util.List;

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

    /**
     * 审核任务详情 —— {@code GET /audit/tasks/{id}}（3.8.2）。
     *
     * <p><b>⭐⭐⭐ 出参绝不含 {@code userId}</b>，且<b>举报列表连 {@code reporterId} 都不含</b>：
     * 审核员判断"举报是否成立"只需要理由与证据，<b>不需要知道是谁举报的</b>
     * （BR-030「举报人身份永久不可见」）。
     * <b>举报一旦可被识别，举报量会立刻崩塌</b> —— 而治理闭环完全依赖举报这个入口。
     *
     * <p><b>⭐ {@code previousViolations} 用"次数"代替"身份"</b>：
     * 审核员需要"这个人是不是惯犯"来判断处置力度，但不需要知道他是谁。
     *
     * @param taskId 任务 ID
     * @return 任务详情（含完整内容、图片、AI 结果、历史举报）
     * @throws com.campus.treehole.common.exception.BizException {@code 10004} 任务不存在
     */
    AuditTaskDetailResponse getTaskDetail(Long taskId);

    /**
     * 处置 —— {@code POST /audit/tasks/{id}/handle}（3.8.3）。
     *
     * <p><b>⭐⭐⭐ 并发处置用条件更新（乐观锁），不加锁</b>：
     * {@code WHERE id = ? AND status <> 'done'}，受影响行数为 0 即
     * "已被他人处理"，返回 {@code 20006}。
     * <b>不能用"先查状态再更新"</b> —— 那中间有窗口，两人都会"成功"。
     *
     * <p><b>⭐ 处置必须留痕</b>（FR-AUDIT-007）：写 {@code operation_log} 含前后快照，
     * 由控制器的 {@code @LogOperation} + AOP 完成，<b>不允许手工 insert</b>。
     *
     * <p><b>⭐ 处置后重算 {@code destroy_at}</b>（BR-061）：
     * 被屏蔽的帖子暂停 TTL 计时；恢复发布时按原 {@code ttl_seconds} 重新计算销毁时间。
     *
     * @param taskId      任务 ID
     * @param auditorId   处置人（写进 {@code audit_task.assignee_id}）
     * @param request     处置结果、理由、禁言天数
     * @return 处置后的内容状态 + 是否已通知作者
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 任务不存在 · {@code 20006} 已被他人处置 ·
     *         {@code 10001} 结果/理由非法、{@code ban} 缺 {@code banDays}
     */
    AuditHandleResponse handleTask(Long taskId, Long auditorId, AuditHandleRequest request);

    /**
     * 处置理由模板列表 —— {@code GET /audit/reasons}（3.8.4）。
     *
     * <p><b>⭐ 为什么做成模板而不是让审核员自由填写</b>（文档 3.8.4）：
     * 自由文本会导致三种问题：
     * <ol>
     *   <li>作者收到的理由<b>表述不一</b>，难以理解</li>
     *   <li><b>无法按理由统计</b>（"屏蔽原因分布"这类治理看板做不出来）</li>
     *   <li>审核员写理由耗时，<b>于是倾向于随便填</b></li>
     * </ol>
     *
     * <p><b>⭐ 为什么由后端返回而不是前端写死</b>：
     * 便于运营调整口径。若前端各写一份，两端迟早不一致 ——
     * 而理由会<b>同步发给作者</b>，前后端说法不同会直接伤害用户信任。
     *
     * <p><b>⚠️ 本接口是只读的</b>：不记 {@code operation_log}
     * （审核员每次打开处置面板都会调它，记日志会把审计表刷满）。
     *
     * @return 模板列表（顺序固定，前端按返回顺序渲染）
     */
    List<AuditReasonResponse> listReasons();

    /**
     * 审核视角取一条**帖子** —— {@code GET /audit/posts/{id}}（3.8.5）。
     *
     * <p><b>⭐ 为什么需要它</b>：普通详情接口对"已屏蔽 / 待审"的内容只对作者开放，
     * 审核员点进去会拿到 {@code 20002} —— 于是"想处置一条已屏蔽的帖子"反而没有入口。
     * 本方法返回 {@link com.campus.treehole.dto.response.AuditPostVO}（**无 userId**），
     * **任何状态都可读**（含 blocked / pending / self_only）。
     *
     * @throws com.campus.treehole.common.exception.BizException {@code 10004} 帖子不存在
     */
    com.campus.treehole.dto.response.AuditPostVO getPostForAudit(Long postId);

    /**
     * 不经任务、直接对一条帖子执行处置 —— {@code POST /audit/posts/{id}/disposition}（3.8.6）。
     *
     * <p><b>⭐ 为什么需要它</b>：审核入口过去只有"审核任务"一条路 ——
     * 没有任务（AI 未命中、没人举报，但审核员自己发现了）就**无法处置**。
     * 本方法让审核员/管理员看到违规内容即可处理，与任务处置走**同一套**处置逻辑
     * （四档结果、理由必填、通知作者、审计留痕、admin 保护）。
     *
     * <p>若该内容存在 {@code pending} 任务，会一并置为 {@code done}，
     * 避免队列里留下一条"内容已处置、任务还挂着"的僵尸任务。
     */
    AuditHandleResponse disposeDirectly(String targetType, Long targetId,
                                        Long auditorId, AuditHandleRequest request);

    /**
     * ⭐ AI 自动处置（3.10）：风险分达到"自动屏蔽"阈值时，**发布后立即限制**该内容。
     *
     * <p><b>分级策略</b>：
     * <ul>
     *   <li>{@code auditThreshold}（默认 0.7）≤ 分 &lt; {@code autoBlockThreshold}（默认 0.9）
     *       → 只建人工任务（人工判断）</li>
     *   <li>分 ≥ {@code autoBlockThreshold} → **自动 {@code blocked}** + 通知作者 +
     *       写审计日志 + 保留 urgent 任务**供复核**</li>
     * </ul>
     *
     * <p><b>为什么"自动处置"不等于"自动定罪"</b>：只改状态、不删数据，
     * 审核员在任务里点 {@code pass} 就能恢复 —— 这是"宁可先限制、事后复核"能成立的前提。
     * 自动处置同样受"不能处置管理员"的约束。
     *
     * @return 是否真的执行了处置（未达阈值 / 内容已不可见 / 目标是管理员 → false）
     */
    boolean autoBlockByAi(String targetType, Long targetId, double riskScore);
}
