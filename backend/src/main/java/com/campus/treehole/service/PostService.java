package com.campus.treehole.service;

import com.campus.treehole.dto.request.PostCreateRequest;
import com.campus.treehole.dto.response.PostCreateResponse;

/**
 * 帖子服务（《接口文档.md》3.4）—— 本项目的核心业务。
 *
 * <p><b>当前实现范围</b>：发布树洞 3.4.1。
 * 编辑 / 删除 / 详情 / 首页列表 / 搜索在后续任务中补充。
 */
public interface PostService {

    /**
     * 发布树洞 —— 对应 {@code POST /posts}（3.4.1）。
     *
     * <p><b>⭐⭐ 四档检测结果的语义（BR-010 / BR-016）</b>：
     * <table border="1">
     *   <caption>四档结果</caption>
     *   <tr><th>动作</th><th>返回</th><th>状态</th></tr>
     *   <tr><td>{@code log}</td><td>{@code code=0}</td><td>{@code published}</td></tr>
     *   <tr><td>{@code replace}</td><td>{@code code=0}</td><td>{@code published}</td></tr>
     *   <tr><td>{@code intercept}</td><td><b>{@code code=0}</b></td><td><b>{@code pending}</b></td></tr>
     *   <tr><td>{@code reject}</td><td>{@code 10001}</td><td>不落库</td></tr>
     * </table>
     *
     * <p><b>⭐ 事务边界</b>：{@code anonymous_identity}（若无则插入）+ {@code post}
     * + {@code post_image} + {@code audit_task}（若 {@code intercept}）
     * 必须在<b>同一事务</b>内。若身份插入成功而帖子插入失败，事务回滚，
     * <b>不留孤儿身份</b>——否则用户下次发帖会复用到"没有对应帖子"的身份。
     *
     * <p><b>⭐ 为什么主链路不调 AI</b>：敏感词检测是同步的（AC 自动机，与词库规模无关）；
     * AI 识别是异步的（1-5 秒）。若把 AI 放进主链路，发帖要等 5 秒，且 AI 一挂就无法发帖。
     * <b>当前设计下 AI 挂掉只损失识别能力，不损失可用性</b>（FR-AI-007）。
     *
     * @param request 发帖请求
     * @return 新帖 ID、状态、匿名昵称、销毁时间
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 命中 reject 级词条 / 参数非法 ·
     *         {@code 10007} 账号被禁言 ·
     *         {@code 20001} 超过发帖频率限制 ·
     *         {@code 20005} 引用了无效的图片路径
     */
    PostCreateResponse createPost(PostCreateRequest request);
}
