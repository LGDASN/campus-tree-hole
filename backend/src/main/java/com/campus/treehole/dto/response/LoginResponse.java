package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 登录态响应 —— 注册（3.1.1）与登录（3.1.2）共用。
 *
 * <p><b>为什么两个接口共用一个出参类</b>：两者返回的都是"一次成功认证的结果"，
 * 字段完全一致（注册即登录）。拆成两个类会产生两份永远需要同步的重复代码 ——
 * 加一个字段就要改两处，漏改一处就是线上问题。
 *
 * <p><b>⚠️ 本类绝不允许出现 phone 字段</b>：注册/登录响应会被前端存入本地存储，
 * 返回手机号等于把它写进浏览器。用户端任何接口都不返回手机号原文（NFR-S-003）。
 */
@Data
public class LoginResponse {

    /** JWT（7 天有效）。前端后续请求放请求头 {@code Authorization: Bearer <token>} */
    private String token;

    /** 用户 ID */
    private Long userId;

    /**
     * 角色：user / auditor / admin（见 {@code UserRole}）。
     *
     * <p>前端据此决定是否展示管理端入口 —— 让前端少发一次探测请求。
     * <b>但真正的权限判定始终在后端</b>，前端隐藏入口只是体验优化，不是安全措施。
     */
    private String role;

    /** 所属学校（前端展示用，也便于确认内容可见范围） */
    private String school;

    /**
     * 账号状态：normal / muted / limited / banned（见 {@code UserStatus}）。
     *
     * <p>仅登录接口会带（注册时必为 {@code normal}）。
     * 让前端能立即提示"你已被禁言"，不必等用户点发帖才报错。
     */
    private String status;
}
