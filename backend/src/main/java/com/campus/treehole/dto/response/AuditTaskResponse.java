package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 审核队列列表项 —— 对应 {@code GET /audit/tasks}（3.8.1）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 本 DTO 是「审核端零身份泄露」这条硬约束的正面战场</h2>
 *
 * <p>审核员是学生助理或兼职人员，<b>他们的职责是判断"内容是否违规"，不是"谁发的"</b>。
 * 若审核台能看到真实账号，会立刻产生两个问题：
 * <ol>
 *   <li><b>审核员可能因为认识某人而区别对待</b></li>
 *   <li><b>一旦审核员账号被盗或滥用，所有发帖人身份一次性暴露</b></li>
 * </ol>
 * <b>权限隔离不是"多一层麻烦"，而是匿名产品能成立的前提。</b>
 *
 * <p>因此本类<b>刻意不含 {@code userId}</b>，且查询层<b>禁止 JOIN {@code user} 表</b>。
 * {@code NoIdentityLeakTest} 会反射检查本类的字段名，防止后续有人"顺手加个 userId 方便调试"。
 *
 * <hr>
 *
 * <h2>⭐ 两个"看起来违规"但必须存在的字段（已论证，见测试白名单）</h2>
 *
 * <table border="1">
 *   <caption>为什么这两个字段可以给审核员</caption>
 *   <tr><th>字段</th><th>理由</th></tr>
 *   <tr>
 *     <td>{@link #anonymousIdentityId}</td>
 *     <td><b>它是"贴抛身份"，不是"人"</b>：同一用户在不同帖子里是不同的
 *         {@code anonymousIdentityId}。审核员需要它来<b>把同一身份在同一帖内的多条内容归组</b>
 *         （例如"这个人在这个帖子里连续攻击了三个人"），
 *         而<b>它无法反查出真实的 {@code userId}</b>（反查只允许走
 *         {@code AuthService.ownerIdOfPost}，且那是处置流程，不是展示）</td>
 *   </tr>
 *   <tr>
 *     <td>{@link #machineScore}</td>
 *     <td>AI 识别的风险分 —— 审核员<b>必须</b>据此判断风险程度、
 *         决定处理顺序。<b>对普通用户绝不能暴露</b>（"你被打了 0.87 分"），
 *         但对审核员是必要信息</td>
 *   </tr>
 * </table>
 */
@Data
public class AuditTaskResponse {

    private Long taskId;

    /** {@code post} / {@code comment} */
    private String targetType;

    private Long targetId;

    /** 来源：{@code word}（敏感词）/ {@code report}（举报）/ {@code ai}（AI 识别） */
    private String source;

    /** 优先级：{@code urgent} / {@code high} / {@code medium} / {@code low} */
    private String priority;

    /** AI 风险分 0~1；{@code source != ai} 时为 {@code null} */
    private BigDecimal machineScore;

    /**
     * 内容作者的**贴抛匿名身份 ID**。
     *
     * <p>⚠️ 它是"这个帖子里的这个身份"，<b>不是"这个人"</b> ——
     * 同一用户在不同帖子里的此 ID 不同。见类注释的论证。
     */
    private Long anonymousIdentityId;

    /** 匿名昵称（审核员需要它判断上下文，如「这个昵称在本帖里连续攻击」） */
    private String displayName;

    /**
     * 内容摘要（服务端截断）。
     *
     * <p><b>⭐ 为什么列表只给摘要</b>：队列一次可能返回 20 条，若每条都带全文，
     * 响应体会明显变重，而审核员在列表页只需要"扫一眼判断要不要点进去"。
     * 全文在任务详情（3.8.2）里给。
     */
    private String contentPreview;

    /** 图片数量（审核员据此判断是否需要看图；图片本身在详情页给） */
    private Integer imageCount;

    /**
     * 该内容被举报的次数（<b>不限状态</b>，反映"被举报过多少次"）。
     *
     * <p>{@code source = report} 的任务一定有值；其它来源若该内容恰好也被举报过，
     * 同样会带上 —— 这对审核员是有用的上下文。
     */
    private Integer reportCount;

    /**
     * 去重后的举报理由集合（如 {@code ["bullying","abuse"]}）。
     *
     * <p><b>⭐ 让审核员一眼看到"3 个人举报，理由是霸凌和辱骂"</b>，
     * 而不必自己去翻举报列表。
     */
    private List<String> reportReasons;

    /**
     * 处理截止时间（{@code urgent} = 创建后 15 分钟）。
     *
     * <p>供前端做超时高亮（FR-AUDIT-009）。
     */
    private LocalDateTime deadlineAt;

    private LocalDateTime createdAt;
}
