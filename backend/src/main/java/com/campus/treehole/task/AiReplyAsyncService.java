package com.campus.treehole.task;

import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.config.AsyncConfig;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.ai.AiReplyGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 暖心回复的**异步执行体**（《开发流程文档.md》阶段五任务 3）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么触发判断也放在异步线程里</h2>
 *
 * <p>「是否该生成」需要查两件事：<b>该帖子有没有评论</b>、<b>今天已生成多少条</b>。
 * 这两次查询本身很快，但它们<b>必须在事务提交之后</b>才准：
 *
 * <p>发帖事务还没提交时，`comment` 表里不会有这条帖子的评论（本来就没有），
 * 而 `ai_reply` 的日计数也不含本事务 —— 这两点恰好"碰巧正确"。
 * 但一旦将来有人把本方法挪到别的内容（如评论区）里复用，
 * "<b>在未提交的快照上判断</b>"就会变成真 bug。
 *
 * <p>因此与 {@code AiAuditAsyncService} 保持一致：
 * <b>登记 → 事务提交 → 异步判断 → 生成</b>，判断逻辑统一在提交后的线程里做。
 *
 * <h2>⭐⭐ 触发条件</h2>
 *
 * <ol>
 *   <li>内容被<b>拦截 / 拒绝</b>（{@code intercept} / {@code reject}）——
 *       发帖人此刻最需要一个缓和的回应；<b>或</b></li>
 *   <li>发帖人自选的情绪是<b>负面</b>（anxious / sad / angry / help）</li>
 * </ol>
 * <p>并且 <b>该帖子还没有评论</b> —— 已经有真人回应时，AI 再插话会显得多余又打扰。
 * 这一条是本功能<b>最容易被忽略、也最影响观感</b>的约束：
 * 一个 AI 在别人已经聊起来的帖子下面继续发"暖心话"，会立刻显得机械。
 *
 * <h2>⚠️ 本类异常一律吞掉</h2>
 *
 * <p>它是发帖流程的副作用，<b>任何失败都不该让用户看到错误</b>。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiReplyAsyncService {

    /** 触发暖心回复的负面情绪（与《接口文档.md》1.4 的情绪枚举对齐） */
    private static final Set<String> NEGATIVE_EMOTIONS = Set.of("anxious", "sad", "angry", "help");

    /** 触发暖心回复的检测动作（内容被拦了，用户最需要被安抚） */
    private static final Set<String> BLOCKING_ACTIONS = Set.of("intercept", "reject");

    private final AiReplyGenerator aiReplyGenerator;
    private final AiProperties properties;
    private final com.campus.treehole.mapper.CommentMapper commentMapper;
    private final com.campus.treehole.mapper.AiReplyMapper aiReplyMapper;

    /**
     * 判断条件并生成回复（异步）。
     *
     * <p><b>⚠️ 注意本方法调用的是 {@code AiReplyGenerator.generateAndSave} 而不是自己实现生成</b>：
     * 生成 + 兜底 + 过审 + 落库是一条完整链路，只应该有一处实现。
     * 本类只负责"该不该生成"这个判断。
     */
    @Async(AsyncConfig.AI_EXECUTOR)
    public void generateIfEligible(Long postId, String content, String emotionTag, String filterAction) {
        try {
            if (postId == null || content == null || content.isBlank()) {
                return;
            }

            // ---- ① 功能开关 ----
            if (!properties.isReplyEnabled()) {
                log.debug("[暖心回复] 功能关闭，跳过：postId={}", postId);
                return;
            }

            // ---- ② 触发条件：拦截级 或 负面情绪 ----
            boolean blocked = filterAction != null && BLOCKING_ACTIONS.contains(filterAction);
            boolean negative = emotionTag != null && NEGATIVE_EMOTIONS.contains(emotionTag);
            if (!blocked && !negative) {
                log.debug("[暖心回复] 不满足触发条件（action={}, emotion={}），跳过：postId={}",
                        filterAction, emotionTag, postId);
                return;
            }

            // ---- ③ 已有评论则不生成（最关键的一条）----
            Long commentCount = commentMapper.selectCount(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campus.treehole.entity.Comment>()
                            .eq(com.campus.treehole.entity.Comment::getPostId, postId));
            if (commentCount != null && commentCount > 0) {
                log.debug("[暖心回复] 帖子已有 {} 条评论，不再插话：postId={}", commentCount, postId);
                return;
            }

            // ---- ④ 已生成过则不重复（uk_post 兜底，这里先省一次 AI 调用）----
            Long existing = aiReplyMapper.selectCount(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campus.treehole.entity.AiReply>()
                            .eq(com.campus.treehole.entity.AiReply::getPostId, postId));
            if (existing != null && existing > 0) {
                log.debug("[暖心回复] 该帖子已有 AI 回复，跳过：postId={}", postId);
                return;
            }

            // ---- ⑤ 日限额 ----
            if (overDailyLimit()) {
                log.warn("[暖心回复] 已达日限额 {}，跳过：postId={}",
                        properties.getReplyDailyLimit(), postId);
                return;
            }

            // ---- ⑥ 生成（内部含兜底 + 过审 + 落库）----
            AiReply reply = aiReplyGenerator.generateAndSave(postId, content, emotionTag);
            if (reply != null) {
                log.info("[暖心回复] 已生成：postId={}, reviewStatus={}（只有 passed 才对外展示）",
                        postId, reply.getReviewStatus());
            }
        } catch (Exception e) {
            // ⭐ 副作用任务：任何异常都不该扩散
            log.error("[暖心回复] 执行失败（不影响发帖）：postId={}", postId, e);
        }
    }

    /**
     * 是否已达当日生成上限。
     *
     * <p><b>⭐ 为什么用数据库计数而不是 Redis 计数器</b>：
     * <ol>
     *   <li>本功能量与频率都低（只有负面情绪/被拦的帖子才触发），
     *       一条 {@code COUNT(*)} 走索引足够快</li>
     *   <li><b>Redis 不可用时不该让 AI 完全不工作</b> ——
     *       若用 Redis 计数，宕机期间要么全部跳过（功能失效）、
     *       要么当成 0（限额失效，可能一夜刷光额度）</li>
     * </ol>
     * 用一个<b>本身就有权威数据</b>的地方计数，比引入一个新的计数系统更可靠。
     */
    private boolean overDailyLimit() {
        int limit = properties.getReplyDailyLimit();
        if (limit <= 0) {
            // ⚠️ 0 或负数表示"不限额"还是"完全禁止"？本项目取**不限额**，
            //    因为 0 更像"没配置"；要关闭功能请用 reply-enabled=false
            return false;
        }
        Long today = aiReplyMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campus.treehole.entity.AiReply>()
                        .ge(com.campus.treehole.entity.AiReply::getCreatedAt,
                                java.time.LocalDate.now().atStartOfDay()));
        return today != null && today >= limit;
    }
}
