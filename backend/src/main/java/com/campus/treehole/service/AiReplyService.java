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
}
