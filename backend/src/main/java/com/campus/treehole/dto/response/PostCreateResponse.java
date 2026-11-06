package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 发布树洞响应 —— 对应 {@code POST /posts}（《接口文档.md》3.4.1）。
 *
 * <p><b>⭐⭐ 本响应最关键的一点：{@code intercept} 档也返回 {@code code=0}</b>
 *
 * <p>四档检测结果的语义（BR-010 / BR-016）：
 * <table border="1">
 *   <caption>四档检测结果</caption>
 *   <tr><th>敏感词动作</th><th>接口返回</th><th>{@link #status}</th><th>用户侧提示</th></tr>
 *   <tr><td>{@code log}</td><td>{@code code=0}</td><td>{@code published}</td><td>无提示</td></tr>
 *   <tr><td>{@code replace}</td><td>{@code code=0}</td><td>{@code published}</td>
 *       <td>无提示（命中处已替换为 {@code *}）</td></tr>
 *   <tr><td>{@code intercept}</td><td><b>{@code code=0}</b></td><td><b>{@code pending}</b></td>
 *       <td>"内容正在审核，通过后自动发布"</td></tr>
 *   <tr><td>{@code reject}</td><td>{@code code=10001}</td><td>不落库</td>
 *       <td>"内容包含违规信息，请修改后重试"</td></tr>
 * </table>
 *
 * <p><b>⭐ 为什么 {@code intercept} 必须返回成功码</b>：它是"受理成功、等待审核"，
 * 不是失败。若返回错误码，用户会以为发帖失败而<b>反复重试</b>，
 * 产生大量重复待审内容 —— 审核员面对一堆重复内容，实际治理效率反而下降。
 */
@Data
public class PostCreateResponse {

    /** 新帖 ID */
    private Long postId;

    /**
     * 帖子状态：{@code published}（已发布）/ {@code pending}（待审）。
     *
     * <p><b>前端据此展示不同提示</b>：{@code pending} 时必须告知
     * "内容正在审核，通过后自动发布"—— 否则用户会以为帖子发丢了。
     */
    private String status;

    /**
     * 本次使用的匿名昵称。
     *
     * <p>返回它是为了让前端能立即确认"我以什么身份发出去了"——
     * 与发布前预览的身份一致时，用户对匿名机制的信任感会更强。
     */
    private String displayName;

    /**
     * 定时销毁时间；{@code ttl = 0}（永久）时为 {@code null}。
     *
     * <p><b>⚠️ 刻意返回给前端</b>：用户应当明确知道"这条内容什么时候会消失"，
     * 而不是某天突然发现帖子没了。这是 TTL 机制的体验补偿。
     */
    private LocalDateTime destroyAt;

    /**
     * 是否因命中敏感词而转待审。
     *
     * <p>与 {@code status == pending} 语义重复，但保留它是为了<b>区分"转待审的原因"</b>——
     * 将来还可能有"AI 判定高风险转待审""新用户前 N 帖必审"等其他原因，
     * 那时前端需要知道"这次是因为内容命中词库"。
     */
    private Boolean needsAudit;
}
