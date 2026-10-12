package com.campus.treehole.dto.request;

import lombok.Data;

/**
 * 点赞 / 取消点赞（以及收藏 / 取消收藏）请求 —— 对应 3.5.4 / 3.5.5。
 *
 * <p><b>⭐ 为什么用一个 {@code cancel} 布尔值，而不是拆成两个接口</b>
 * （如 {@code POST /like} + {@code DELETE /like}）：
 * <ul>
 *   <li>点赞 / 取消是**同一个按钮的两个状态**，前端一次点击就知道该发什么，
 *       不必先判断当前状态再选接口 —— 少一次状态判断，
 *       也就少一处"前端以为的状态"与"服务端的真实状态"不一致的可能</li>
 *   <li>幂等语义更容易统一：无论 {@code cancel} 是 true 还是 false，
 *       <b>重复请求都返回当前状态</b>（见 Service 的说明）</li>
 * </ul>
 *
 * <p><b>⚠️ {@code cancel} 为 {@code null} 时按 {@code false}（点赞）处理</b>：
 * 文档写明"否（默认）"。这样前端可以省略请求体只发一个空 {@code POST} ——
 * 对"点个赞"这种高频轻量操作，少传一个字段是有意义的。
 */
@Data
public class InteractionRequest {

    /**
     * {@code false}（默认）= 点赞 / 收藏；{@code true} = 取消。
     *
     * <p><b>⭐ 语义是"我要取消"而不是"我要切换"</b>：
     * 它是**声明式**的（我要达到"未点赞"这个状态），因此天然幂等 ——
     * 已经是未点赞状态时再传 {@code cancel=true} 也不报错、计数不变。
     */
    private Boolean cancel;

    /** 是否要取消（{@code null} 视为 {@code false}） */
    public boolean isCancel() {
        return Boolean.TRUE.equals(cancel);
    }
}
