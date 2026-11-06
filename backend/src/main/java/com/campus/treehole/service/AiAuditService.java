package com.campus.treehole.service;

/**
 * AI 内容识别业务接口（《开发流程文档.md》阶段五任务 2）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 核心设计：识别永远在"发帖事务提交之后"，且永远异步</h2>
 *
 * <p>本接口只有一个方法，但它承担了三条硬要求的落地：
 *
 * <ol>
 *   <li><b>不在发帖主链路</b>：调用方（{@code PostServiceImpl} / {@code CommentServiceImpl}）
 *       只是"登记一次识别"，<b>立刻返回</b>。AI 调用的耗时与失败都不影响推送结果</li>
 *   <li><b>必须等事务提交</b>：识别任务要按 ID 去读帖子正文。若在事务<b>提交前</b>
 *       就把任务扔进异步线程，异步线程可能<b>读不到那条还没提交的帖子</b> ——
 *       表现为"AI 识别偶发不生效"，且只在并发高时出现，极难复现。
 *       因此本方法内部用 {@code TransactionSynchronization.afterCommit} 挂钩子</li>
 *   <li><b>开关关闭时连线程都不进</b>：{@code treehole.ai.audit-enabled=false} 时
 *       直接 return（日志 debug），<b>不投递任务、不建线程池任务、不打网络</b> ——
 *       这是"关闭 AI 后系统完全正常"这条验收标准的实现方式</li>
 * </ol>
 *
 * <h2>⚠️ 本方法从不抛异常</h2>
 *
 * <p>它是发帖流程里的"顺手登记"，<b>失败绝不能让发帖失败</b>。
 * 因此实现里所有异常都被吞掉并记日志。
 */
public interface AiAuditService {

    /**
     * 登记一次内容识别（异步执行，不阻塞调用方）。
     *
     * <p><b>⭐ 调用时机</b>：内容已落库、事务尚未提交时即可调用 ——
     * 本方法会自动延迟到事务提交后执行。
     *
     * <p><b>⚠️ 本方法不会抛异常</b>，调用方无需 try-catch。
     *
     * @param targetType {@code post} / {@code comment}
     * @param targetId   内容 ID
     * @param content    内容正文（由调用方传入，避免异步线程再查一次库；
     *                   若为 {@code null}/空则直接跳过）
     */
    void auditAsync(String targetType, Long targetId, String content);

    /**
     * 识别功能是否可用（开关打开 <b>且</b> 有 api-key）。
     *
     * <p><b>⭐ 为什么要单独暴露这个方法</b>：调用方（例如暖心回复的触发判断）
     * 需要知道"现在值不值得走 AI 流程"，避免在开关关闭时还去查库、算条件、投递任务。
     * <b>让调用方提前短路，比让它走完流程再被丢弃更省。</b>
     *
     * @return {@code true} 表示已开启且配置了 key
     */
    boolean available();
}
