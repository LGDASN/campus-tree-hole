package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 审核端的**内容视图** —— 对应 {@code GET /audit/tasks/{id}}（3.8.2）的内容部分。
 *
 * <p><b>⭐⭐⭐ 本类是「审核端零身份泄露」的 DTO 分离落地</b>
 * （《开发流程文档.md》阶段四任务 12）：
 * <b>只含 {@code anonymousIdentityId} 与 {@code displayName}，绝不含 {@code userId}</b>。
 *
 * <p>它被 {@link AuditTaskDetailResponse} 继承，因此审核详情页整个响应体
 * 都在这一层的保护之下 —— 而不是"详情里另外拼了一个含 userId 的对象"。
 *
 * <p><b>⚠️ 本类刻意不含完整 IP，只含省级 {@code ipRegion}</b>（NFR-S-010、E-02）。
 */
@Data
public class AuditPostVO {

    /** {@code post} / {@code comment} */
    private String targetType;

    private Long targetId;

    /**
     * 内容作者的**贴抛匿名身份 ID**。
     *
     * <p>⚠️ 它是"这个帖子里的这个身份"，不是"这个人" ——
     * 同一用户在不同帖子里的此 ID 不同，因此<b>无法跨帖关联</b>。
     * 审核员靠它把同一身份在本帖内的多条内容归组（判断连续攻击）。
     */
    private Long anonymousIdentityId;

    /** 匿名昵称（审核所需的最小信息：能看到"谁在这个语境里说了什么"） */
    private String displayName;

    /** 完整内容（详情页给全文；列表页才截断） */
    private String content;

    /** 图片 URL 列表 */
    private List<String> images;

    /** 情绪标签（用户手选） */
    private String emotionTag;

    /**
     * IP 归属地 —— **只到省级**。
     *
     * <p><b>⚠️ 绝不返回完整 IP</b>：完整 IP 可定位到具体楼栋，
     * 在校园场景下几乎等同于真实身份（NFR-S-010）。
     */
    private String ipRegion;

    /** 内容当前状态（{@code postStatus}），审核员据此避免重复处置或误判 */
    private String postStatus;

    /**
     * 该作者的**累计违规次数**。
     *
     * <p><b>⭐⭐ 为什么是"次数"而不是"用户 ID"</b>（文档 3.8.2）：
     * 审核员需要"这个人是不是惯犯"来判断处置力度，
     * 但<b>不需要知道他是谁</b>。
     * <b>用聚合信息替代身份信息，是隐私与治理的平衡点。</b>
     */
    private Integer previousViolations;

    /** 内容创建时间 */
    private LocalDateTime createdAt;
}
