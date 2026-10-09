package com.campus.treehole.dto.request;

import lombok.Data;

/**
 * 隐私与通知偏好设置请求 —— 对应 {@code PUT /user/privacy}（《接口文档.md》3.1.9）。
 *
 * <p><b>⭐ {@link #auditNotify} 是一个"接受但不生效"的字段</b>：
 * 审核结果通知恒为开启（{@code FR-NOTI-005}）—— 它直接关系用户内容是否可见，
 * <b>属于必要告知，不是营销信息</b>。若允许关闭，用户会遇到
 * "帖子莫名不见了但没收到任何通知"的情形，这是产品体验与平台责任的共同底线。
 *
 * <p>因此本字段刻意保留在契约中（前端置灰展示，让用户知道"有这么一类通知，只是关不掉"），
 * 但**传 {@code false} 也按 {@code true} 处理**。
 *
 * <p><b>⭐ 三个开关都是"部分更新"语义</b>：未传的字段（{@code null}）保持原值不变，
 * 而不是被重置为默认值。原因见 {@code UserServiceImpl.updatePrivacy} 的说明。
 * 这也是它们**刻意不加 {@code @NotNull}** 的原因 —— 加了校验，"只改其中一项"就不可能了。
 */
@Data
public class PrivacySettingRequest {

    /** 是否接收点赞通知（不传 = 保持原值） */
    private Boolean likeNotify;

    /** 是否接收收藏通知（不传 = 保持原值） */
    private Boolean favoriteNotify;

    /** 是否接收评论通知（不传 = 保持原值） */
    private Boolean commentNotify;

    /**
     * 是否接收审核结果通知 —— <b>恒为 {@code true}，传 {@code false} 也被忽略</b>。
     *
     * <p>字段保留仅为契约完整性（前端需要展示一个置灰的开关）。
     */
    private Boolean auditNotify;
}
