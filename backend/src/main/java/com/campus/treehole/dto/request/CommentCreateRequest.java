package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 发表评论请求 —— 对应 {@code POST /posts/{id}/comments}（《接口文档.md》3.5.1）。
 *
 * <p><b>⭐ 支持两级：一级评论与二级回复用同一个接口</b>
 * （靠 {@link #parentId} 是否为空区分），而不是拆成两个接口：
 * 两者的字段、校验、检测、落库流程完全一致，
 * <b>拆开只会产生两套几乎重复的代码</b>。
 */
@Data
public class CommentCreateRequest {

    /**
     * 评论内容，1-1000 字。
     *
     * <p><b>⚠️ 上限 1000 字比帖子正文（2000 字）小</b>：
     * 评论是"回应"，不是"再发一帖"。限制更严可以抑制"用评论绕过发帖检测"的行为 ——
     * 否则用户可以把一条长内容拆成多条评论发出去。
     */
    @NotBlank(message = "请输入评论内容")
    @Size(max = 1000, message = "评论不能超过 1000 字")
    private String content;

    /**
     * 父评论 ID。
     *
     * <p><b>⭐ 不传 = 一级评论；传了 = 对该评论的回复（二级）</b>。
     *
     * <p><b>⭐⭐ 只允许指向**一级评论**</b> —— 这是本接口最关键的约束：
     * 若允许指向二级评论，会出现"回复的回复的回复"，
     * <b>前端渲染与后端查询都会失控</b>
     * （渲染要递归、查询要递归，而每一层都要考虑"被删了怎么显示"）。
     *
     * <p>服务端校验方式：查出 {@code parentId} 对应评论，
     * <b>若它的 {@code parent_id} 不为 NULL 就拒绝</b>（返回 {@code 10001}）。
     *
     * <p><b>⚠️ 不能只信前端传参</b>：前端不展示"回复二级评论"的按钮，
     * 但脚本可以直接构造请求。层级约束必须由服务端强制。
     */
    private Long parentId;
}
