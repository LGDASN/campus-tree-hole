package com.campus.treehole.security.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 登录校验注解 —— 要求已登录（任意角色）。
 *
 * <p>由 {@link com.campus.treehole.security.AuthInterceptor} 统一拦截校验。
 * 未携带 token / token 无效 / token 过期 → 返回 {@code 10002}。
 *
 * <p>用法（标在 Controller 方法或类上）：
 * <pre>{@code
 * @RequireLogin
 * @GetMapping("/user/me")
 * public Result<UserInfoResponse> me() { ... }
 * }</pre>
 *
 * <p><b>设计说明：本项目不用 Spring Security 框架</b>（《开发组件清单.md》2.2），
 * 只用三个注解 + 一个拦截器实现鉴权，学习与排错成本低得多。
 * 另外两个注解：{@link RequireAuditor}、{@link RequireAdmin}。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireLogin {
}
