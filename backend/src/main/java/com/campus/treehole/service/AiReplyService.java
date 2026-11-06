package com.campus.treehole.service;

import com.campus.treehole.entity.AiReply;

/**
 * 暖心回复业务接口。
 *
 * <p><b>职责边界（《开发流程文档.md》4.2）：业务侧只允许调本接口</b>，
 * 不许在 Post/Comment Service 里直接调 {@code AiReplyClient} 或写 HTTP。
 *
 * <p><b>触发条件（负面情绪 + 无评论）由调用方判断</b>：本方法刻意不查库判断
 * "是否该生成"，而是接收帖子内容与情绪标签入参 —— 因为发帖主链路（PostService）尚在阶段三实现，
 * 届时由它在发帖异步流程里判断"是否命中负面情绪且无评论"后调用本方法。
 * 当前阶段通过测试手动触发即可验证"生成 + 落库"整条链路。
 */
public interface AiReplyService {

    /**
     * 为一条帖子生成暖心回复并落库。
     *
     * @param postId     帖子 ID（逻辑外键）
     * @param content    帖子正文
     * @param emotionTag 发帖人自选的情绪标签，可为 null
     * @return 落库后的回复记录；功能未启用时返回 {@code null}
     */
    AiReply generateAndSave(Long postId, String content, String emotionTag);
    /**
     * 按触发条件决定是否生成暖心回复（异步，不阻塞调用方）。
     *
     * <p><b>⭐⭐ 触发条件（《开发流程文档.md》阶段五任务 3）</b>：
     * <ol>
     *   <li><b>命中拦截级</b>（{@code intercept} / {@code reject}）—— 内容被拦了，
     *       发帖人此刻最需要一个缓和的回应</li>
     *   <li><b>或情绪为负面</b>（{@code anxious} / {@code sad} / {@code angry} / {@code help}）</li>
     * </ol>
     * 且必须满足：
     * <ul>
     *   <li><b>该帖子还没有评论</b> —— 已经有真人回应时，AI 再插话会显得多余且打扰</li>
     *   <li><b>功能已开启</b>（{@code treehole.ai.reply-enabled}）</li>
     *   <li><b>未超日限额</b>（{@code reply-daily-limit}，防止额度被一夜刷光）</li>
     * </ul>
     *
     * <p><b>⚠️ 本方法不会抛异常</b>：暖回复是增强能力，失败绝不能让发帖失败。
     *
     * @param postId       帖子 ID
     * @param content      帖子正文
     * @param emotionTag   发帖人自选的情绪标签（可空）
     * @param filterAction 敏感词检测的最终动作（log/replace/intercept/reject，可空）
     */
    void triggerIfEligible(Long postId, String content, String emotionTag, String filterAction);
}