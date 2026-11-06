package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改用户账号状态 —— {@code PUT /admin/users/{id}/status}（3.11.2）。
 *
 * <p><b>⭐⭐ {@code reason} 必填且会同步告知用户</b>（BR-033）：
 * 用户收到「你被禁言 7 天」必须同时知道原因，
 * <b>否则只会引发申诉与投诉</b> —— 而申诉渠道本来就窄，
 * 用户申诉无门时就会转向公开抱怨，把一次小处置放大成信任危机。
 */
@Data
public class AdminUserStatusRequest {

    /**
     * 目标状态：{@code normal} / {@code muted} / {@code limited} / {@code banned}。
     *
     * <p>四者的区别（与《接口文档.md》1.4 对齐）：
     * <ul>
     *   <li>{@code normal} —— 正常</li>
     *   <li>{@code muted} —— 禁言：可浏览、<b>不可发帖/评论</b></li>
     *   <li>{@code limited} —— 限流：内容可发布但<b>不进首页列表</b>（比禁言温和）</li>
     *   <li>{@code banned} —— 封禁：<b>仅可登录查看原因</b></li>
     * </ul>
     */
    @NotBlank(message = "请选择账号状态")
    @Pattern(regexp = "normal|muted|limited|banned",
            message = "status 只能是 normal / muted / limited / banned")
    private String status;

    /**
     * 处置天数：{@code muted} / {@code banned} 时必填，1~365；{@code 0} 表示永久。
     *
     * <p><b>⚠️ 为什么不用注解校验"条件必填"</b>：这是<b>跨字段条件约束</b>
     * （看 {@code status} 才决定是否必填），Bean Validation 的注解表达不了。
     * 因此实际校验在 Service 层，见 {@code AdminServiceImpl}。
     */
    private Integer banDays;

    /** 处置原因（最长 500 字，<b>同步告知用户</b>） */
    @NotBlank(message = "请填写处置原因")
    @Size(max = 500, message = "处置原因不能超过 500 字")
    private String reason;
}
