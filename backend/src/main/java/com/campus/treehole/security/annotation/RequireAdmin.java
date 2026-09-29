package com.campus.treehole.security.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 管理员校验注解 —— 要求已登录 且 {@code role = admin}。
 *
 * <p>由 {@link com.campus.treehole.security.AuthInterceptor} 统一拦截校验：
 * <ul>
 *   <li>未登录 → {@code 10002}</li>
 *   <li>已登录但非管理员 → {@code 10003}</li>
 * </ul>
 *
 * <p>管理员账号由 {@code seed.sql} 插入，<b>不开放注册入口</b>
 * （见《数据库设计.md》第二章第 1 节）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireAdmin {
}
