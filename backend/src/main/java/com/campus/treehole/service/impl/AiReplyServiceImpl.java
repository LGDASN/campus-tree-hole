package com.campus.treehole.service.impl;

import com.campus.treehole.ai.AiReplyGenerator;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.service.AiReplyService;
import com.campus.treehole.task.AiReplyAsyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 暖心回复业务实现（《开发流程文档.md》阶段五任务 3）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 本类只做两件事：<b>生成</b>（转给 {@link AiReplyGenerator}）与 <b>投递触发</b></h2>
 *
 * <p>生成逻辑放在 {@code ai/AiReplyGenerator} 这个叶子组件里，理由见该类注释 ——
 * 核心是<b>断掉 `Impl → AsyncService → Impl` 的循环依赖</b>。
 * 本类是"接口适配层"：对外提供 {@code AiReplyService} 的两个方法，
 * 内部把活分给生成器与异步服务。
 *
 * <h2>⚠️ 为什么 {@code @Lazy} 解决不了循环依赖（记一笔）</h2>
 *
 * <p>曾经尝试在 {@code AiReplyServiceImpl} 的
 * {@code private final AiReplyAsyncService} 字段上加 {@code @Lazy}，<b>启动仍然失败</b>：
 * Lombok 的 {@code @RequiredArgsConstructor} 生成的构造参数
 * <b>不会携带字段上的注解</b>（除非在 lombok.config 里配 {@code lombok.copyableAnnotations}）。
 * 所以注解看起来贴上了，实际没进构造器。
 *
 * <p><b>教训：环要断，不要给环打补丁。</b>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiReplyServiceImpl implements AiReplyService {

    private final AiReplyGenerator generator;
    private final AiReplyAsyncService aiReplyAsyncService;

    @Override
    public AiReply generateAndSave(Long postId, String content, String emotionTag) {
        return generator.generateAndSave(postId, content, emotionTag);
    }

    /**
     * 按触发条件决定是否生成（事务提交后投递到异步线程）。
     *
     * <p><b>⭐⭐ 为什么必须等事务提交</b>：触发判断要查「该帖子有没有评论」
     * 「今天已生成几条」。若在发帖事务<b>提交前</b>就投递，
     * 异步线程看到的是一份<b>还没有这条帖子的快照</b>，判断依据就错了。
     * 用 {@code TransactionSynchronization.afterCommit} 保证时序。
     *
     * <p><b>⚠️ 本方法不抛异常</b>：暖回复是发帖的副作用，失败不能让用户看到错误。
     */
    @Override
    public void triggerIfEligible(Long postId, String content, String emotionTag, String filterAction) {
        if (postId == null) {
            return;
        }
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        dispatch(postId, content, emotionTag, filterAction);
                    }
                });
            } else {
                dispatch(postId, content, emotionTag, filterAction);
            }
        } catch (Exception e) {
            log.error("[暖心回复] 投递失败（不影响发帖）：postId={}", postId, e);
        }
    }

    /** 真正的投递（提交后执行）—— 再包一层 try-catch：此时事务已提交，抛异常只会污染日志 */
    private void dispatch(Long postId, String content, String emotionTag, String filterAction) {
        try {
            aiReplyAsyncService.generateIfEligible(postId, content, emotionTag, filterAction);
        } catch (Exception e) {
            log.warn("[暖心回复] 任务提交被丢弃（应用可能正在停机）：postId={}", postId);
        }
    }
}
