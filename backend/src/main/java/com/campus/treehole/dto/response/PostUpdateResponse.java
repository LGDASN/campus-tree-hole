package com.campus.treehole.dto.response;

import lombok.Data;

import java.util.List;

/**
 * 编辑帖子响应 —— 对应 {@code PUT /posts/{id}}（《接口文档.md》3.4.2）。
 *
 * <p><b>⭐⭐ 为什么响应里要带这么多字段（而不只是 {@code postId} + {@code status}）</b>
 *
 * <p>编辑有两种结果，前端需要据此做<b>完全不同</b>的事：
 * <ol>
 *   <li><b>编辑成功</b>：需要把界面更新成"新内容"——
 *       而 {@code replace} 档会改写正文，<b>前端必须用服务端返回的正文覆盖本地输入框</b>，
 *       否则用户看到的还是自己输入的原文，与库里的不一致（刷新后才"发现被改过"）</li>
 *   <li><b>编辑被拒</b>（命中 {@code reject} 或 {@code intercept} 档）：
 *       需要告诉用户"你的修改没生效，原内容仍然在线"，
 *       并<b>把编辑框恢复成原内容</b> —— 这需要返回 {@link #currentContent}</li>
 * </ol>
 *
 * <p>若只返回 {@code postId} + {@code status}，前端在"被拒"时无从知道原内容是什么，
 * 只能再发一次详情请求 —— 多一次往返，且中间有闪烁。
 */
@Data
public class PostUpdateResponse {

    /** 帖子 ID */
    private Long postId;

    /**
     * 本次编辑是否**实际生效**。
     *
     * <p>{@code false} 表示修改被拒绝（命中拦截或拒绝级词条），
     * 此时帖子的内容<b>仍是</b> {@link #currentContent}。
     *
     * <p><b>⭐ 为什么用布尔字段而不是"返回错误码"来区分</b>：
     * 命中 {@code intercept} 档时，若返回错误码，前端要把"编辑失败"和"接口出错"
     * 混在一起处理。<b>用 {@code applied} 明确区分"业务上没生效"与"调用出错"</b>，
     * 前者的提示文案是"内容正在审核，修改未生效"，后者是"网络错误，请重试"。
     */
    private Boolean applied;

    /** 帖子当前状态（编辑生效后为最新状态；未生效时是**原来**的状态） */
    private String status;

    /**
     * 帖子在库中的**当前正文**（编辑生效后 = 新正文；未生效 = 原正文）。
     *
     * <p><b>⭐ 前端应当用这个值覆盖编辑框</b>，而不是假设"我提交的就是库里的"——
     * {@code replace} 档会改写正文。
     */
    private String currentContent;

    /** 帖子当前的图片路径列表（顺序即展示顺序） */
    private List<String> currentImages;

    /** 帖子当前的情绪标签 */
    private String currentEmotionTag;

    /**
     * 修改未生效时的原因说明（供前端直接展示）。
     *
     * <p>{@code applied = true} 时为 {@code null}。
     */
    private String rejectReason;
}
