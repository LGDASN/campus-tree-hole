package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 点赞 / 收藏的响应 —— 对应 3.5.4（点赞）与 3.5.5（收藏）。
 *
 * <p><b>⭐ 为什么两个接口共用一个 DTO</b>：
 * 点赞与收藏在数据层是同一张表（{@code like_record}，靠 {@code type} 区分），
 * 行为完全同构（幂等 + 原子自增）。用一个 DTO 可以：
 * <ul>
 *   <li>共用一套 Service 逻辑（见 {@code PostServiceImpl.toggleInteraction}）</li>
 *   <li>前端共用一套处理代码（只有字段名不同）</li>
 * </ul>
 *
 * <p><b>⚠️ 但每个接口只填自己那一个字段</b> —— 以严格遵循已定的接口契约：
 * <ul>
 *   <li>{@code POST /posts/{id}/like} → 只返回 {@code liked} + {@code likeCount}</li>
 *   <li>{@code POST /posts/{id}/favorite} → 只返回 {@code favorited} + {@code favoriteCount}</li>
 * </ul>
 * 另一个字段为 {@code null}（Jackson 默认不序列化，因此不会出现在 JSON 里）。
 *
 * <p><b>⭐ 为什么要把"最新计数"和"状态"一起返回</b>：
 * 前端点赞后需要立刻更新按钮状态与数字。若不返回计数，
 * 前端只能自己 {@code +1}，那样在"别人也同时点赞"时会显示错误数字
 * （用户刷新后数字会跳变）。<b>由服务端返回权威值，前端不必猜。</b>
 */
@Data
public class PostInteractionResponse {

    /**
     * 操作后的点赞状态。
     *
     * <p>点赞接口返回此项；收藏接口返回 {@code null}。
     */
    private Boolean liked;

    /**
     * 操作后的点赞总数（数据库中的权威值，不是"前端自己 +1"）。
     */
    private Integer likeCount;

    /**
     * 操作后的收藏状态。
     *
     * <p>收藏接口返回此项；点赞接口返回 {@code null}。
     */
    private Boolean favorited;

    /**
     * 操作后的收藏总数（数据库中的权威值）。
     */
    private Integer favoriteCount;
}
