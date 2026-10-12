package com.campus.treehole.service;

import com.campus.treehole.dto.request.CommentCreateRequest;
import com.campus.treehole.dto.response.CommentCreateResponse;

/**
 * 评论服务（《接口文档.md》3.5）—— 互动模块的核心。
 *
 * <p><b>当前实现范围</b>：发表评论 3.5.1。
 * 评论列表 3.5.2 与删除评论 3.5.3 在后续任务中补充。
 */
public interface CommentService {

    /**
     * 发表评论 / 回复 —— 对应 {@code POST /posts/{id}/comments}（3.5.1）。
     *
     * <p><b>⭐⭐ 层级只允许两级（本接口最关键的约束）</b>：
     * {@code parentId} <b>只能指向一级评论</b>。若允许指向二级评论，
     * 会出现"回复的回复的回复"，<b>前端渲染与后端查询都会失控</b> ——
     * 渲染要递归、查询要递归，且每一层都要考虑"被删了怎么显示"。
     *
     * <p>服务端校验：查出 {@code parentId} 对应评论，
     * <b>若它的 {@code parent_id} 不为 NULL 就拒绝</b>（{@code 10001}）。
     * <b>不能只信前端传参</b> —— 前端不展示"回复二级评论"的按钮，
     * 但脚本可以直接构造请求。
     *
     * <p><b>⭐⭐ 评论者身份：复用该帖内已有的身份</b>（BR-041）
     *
     * <p>规则是"同一帖子内身份稳定"：同一个人多次评论必须用同一个昵称，
     * 否则用户会发现"我每次评论都换个名字"，对身份机制失去信任。
     *
     * <p>实现上复用 {@code AuthService.getOrCreateIdentity(postId, userId)} ——
     * 它先按 {@code uk_post_user(post_id, user_id)} 查已有身份，
     * 查不到才创建。<b>因此"贴内稳定"是唯一索引在结构上保证的，不靠代码自觉。</b>
     *
     * <p><b>⭐ "与楼主不同的身份"是怎么实现的</b>：
     * 楼主已经有身份了（发帖时创建并回填了 {@code post_id}），
     * 他评论时 {@code getOrCreateIdentity} 会**查到并复用那一个**；
     * 其他人查不到自己的身份，于是各自新建。
     * <b>两者自然分离，不需要额外判断"你是不是楼主"。</b>
     *
     * <p><b>⭐ 评论走同步敏感词检测，与发帖一致</b>：
     * 命中 {@code intercept} → 状态为 {@code pending}（仍返回 {@code code=0}）；
     * 命中 {@code reject} → 拒绝（{@code 10001}，不落库）。
     *
     * @param postId  帖子 ID
     * @param userId  当前登录用户
     * @param request 评论内容与父评论 ID
     * @return 新评论 ID、使用的昵称、状态
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10007} 账号被禁言 ·
     *         {@code 20001} 超过评论频率限制（30 条/小时，BR-044）·
     *         {@code 20002} 帖子已删除 / 已销毁 / 不可见 ·
     *         {@code 10004} {@code parentId} 对应的评论不存在 ·
     *         {@code 10003} 父评论不属于本帖 ·
     *         {@code 10001} 内容为空或超 1000 字、
     *         **{@code parentId} 指向二级评论**、命中 reject 级词条
     */
    CommentCreateResponse createComment(Long postId, Long userId, CommentCreateRequest request);
}
