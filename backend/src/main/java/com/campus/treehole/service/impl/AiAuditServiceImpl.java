package com.campus.treehole.service.impl;

import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.service.AiAuditService;
import com.campus.treehole.task.AiAuditAsyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * AI 内容识别业务实现（《开发流程文档.md》阶段五任务 2）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 本类只做三件事：判开关 → 判事务 → 投递</h2>
 *
 * <p>真正的识别在 {@link AiAuditAsyncService}（另一个 Bean），
 * 这样 {@code @Async} 才能经过代理生效。
 *
 * <h2>⭐⭐ 为什么必须等事务提交（本类最关键的一段）</h2>
 *
 * <p>发帖流程是 {@code @Transactional} 的。若在事务里直接投递异步任务：
 * <pre>
 *   请求线程：[BEGIN] insert post → 投递异步任务 → 提交
 *   异步线程：                ↑ 此刻可能已经开跑 → select post → **查不到！**
 * </pre>
 * 结果就是<b>"AI 识别偶发不生效"</b> —— 只在并发/负载高时出现，
 * 本地测试几乎复现不了，排查时也完全看不出哪里错了。
 *
 * <p>做法是用 {@link TransactionSynchronizationManager} 注册 {@code afterCommit} 钩子：
 * <b>事务提交成功后才投递</b>；没有事务时（例如测试里直接调）立即投递。
 *
 * <p><b>⚠️ 事务回滚时钩子不会执行</b> —— 这正是我们要的：
 * 帖子根本没落库，识别它毫无意义。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAuditServiceImpl implements AiAuditService {

    private final AiProperties properties;
    private final AiAuditAsyncService aiAuditAsyncService;

    @Override
    public void auditAsync(String targetType, Long targetId, String content) {
        // ---- 1. 开关：关闭时连线程都不进 ----
        if (!available()) {
            // ⭐ 用 debug 而不是 info：关闭 AI 是**正常状态**（默认就是关的），
            //    每发一条帖打一条 info 会把日志淹掉
            log.debug("[AI识别] 已关闭，跳过：{}#{}", targetType, targetId);
            return;
        }
        if (targetId == null || content == null || content.isBlank()) {
            return;
        }

        // ---- 2. 事务：提交后再投递 ----
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                dispatch(targetType, targetId, content);
                            }
                        });
            } else {
                // 没有事务（例如单测直接调、或将来某条非事务路径）→ 立即投递
                dispatch(targetType, targetId, content);
            }
        } catch (Exception e) {
            // ⭐⭐⭐ 绝不向外抛：这是发帖流程里的"顺手登记"，
            //    在这里抛异常会让**发帖失败**，而 AI 只是增强能力
            log.error("[AI识别] 投递失败（不影响发帖）：{}#{}", targetType, targetId, e);
        }
    }

    /**
     * 真正的投递（在事务提交之后，或没有事务时）。
     *
     * <p><b>⚠️ 再包一层 try-catch</b>：{@code afterCommit} 里抛出的异常
     * 会被 Spring 记成"事务提交后的回调失败"，行为依版本而异，
     * 而且此时<b>事务已经提交了</b>，抛异常只会污染日志。
     */
    private void dispatch(String targetType, Long targetId, String content) {
        try {
            aiAuditAsyncService.audit(targetType, targetId, content);
        } catch (Exception e) {
            // ⭐ 例如线程池已关闭（应用停机中）—— 丢弃即可
            log.warn("[AI识别] 任务提交被丢弃（应用可能正在停机）：{}#{}", targetType, targetId);
        }
    }

    /**
     * 识别是否可用：<b>开关打开 且 配了 api-key</b>。
     *
     * <p><b>⭐ 为什么还要判 api-key</b>：开关打开但没配 key 是**部署常见状态**
     * （application.yml 里 api-key 读环境变量，默认空）。
     * 若不判，每条内容都会投递任务、发起一次注定 401 的 HTTP 请求 ——
     * 白白消耗线程与连接，还会把日志刷满 401。
     *
     * <p><b>⚠️ 不做网络连通性预检</b>：那是额外的外部依赖探测，
     * 反而会在 AI 服务抖动时把发帖链路拖慢。
     */
    @Override
    public boolean available() {
        return properties.isAuditEnabled()
                && properties.getApiKey() != null
                && !properties.getApiKey().isBlank();
    }
}
