package com.campus.treehole.security.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 审核员校验注解 —— 要求已登录 且 {@code role} ∈ {auditor, admin}。
 *
 * <p>由 {@link com.campus.treehole.security.AuthInterceptor} 统一拦截校验：
 * <ul>
 *   <li>未登录 → {@code 10002}</li>
 *   <li>已登录但角色不足 → {@code 10003}</li>
 * </ul>
 *
 * <p><b>⭐ 为什么 admin 也能通过审核员校验</b>：管理员权限包含审核员权限
 * （见《接口文档.md》1.5 节三级鉴权注解表）。<b>但反过来不成立</b> ——
 * auditor 不能访问标了 {@link RequireAdmin} 的接口。
 *
 * <p><b>⭐ 使用本注解时必须同时遵守的约束（《接口文档.md》3.8 节）</b>：
 * 审核相关接口的<b>出参必须是 {@code AuditPostVO}，只含 anonymousIdentityId 与 displayName，
 * 绝不含 userId</b>；对应 Mapper 禁止 JOIN user 表。
 * 否则审核员就能看到发帖人真实身份，匿名隔离设计失效（答辩会现场抓包验证）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireAuditor {
}
