package com.campus.treehole.security;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.security.annotation.RequireAuditor;
import com.campus.treehole.security.annotation.RequireLogin;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 鉴权拦截器 —— 校验 {@code @RequireLogin} / {@code @RequireAuditor} / {@code @RequireAdmin}
 * 三级注解（《接口文档.md》1.5 节）。
 *
 * <table border="1">
 *   <caption>三级鉴权规则</caption>
 *   <tr><th>注解</th><th>要求</th><th>不满足时返回</th></tr>
 *   <tr><td>{@code @RequireLogin}</td><td>已登录（任意角色）</td><td>{@code 10002}</td></tr>
 *   <tr><td>{@code @RequireAuditor}</td><td>已登录 且 role ∈ {auditor, admin}</td><td>未登录 10002 / 角色不足 10003</td></tr>
 *   <tr><td>{@code @RequireAdmin}</td><td>已登录 且 role = admin</td><td>未登录 10002 / 非管理员 10003</td></tr>
 * </table>
 *
 * <p><b>注解查找顺序：先方法、后类</b>。这样类上标 {@code @RequireLogin} 做统一兜底，
 * 个别方法可以标更严格的 {@code @RequireAdmin} 覆盖（方法级优先）。
 *
 * <p><b>为什么抛异常而不是直接写响应</b>：抛出 {@link BizException} 后由
 * {@code GlobalExceptionHandler} 统一转成 {@code Result} 返回 ——
 * 保证所有错误响应格式一致（《接口文档.md》1.2 节），且不会漏掉任何分支。
 */
@Slf4j
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 静态资源、错误页等非 Controller 方法直接放行
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        // 先看方法，再看类（方法级优先）
        RequireAdmin requireAdmin = findAnnotation(handlerMethod, RequireAdmin.class);
        RequireAuditor requireAuditor = findAnnotation(handlerMethod, RequireAuditor.class);
        RequireLogin requireLogin = findAnnotation(handlerMethod, RequireLogin.class);

        // 三个注解都没标 → 公开接口，放行
        if (requireAdmin == null && requireAuditor == null && requireLogin == null) {
            return true;
        }

        // ---- 第一关：必须已登录（三个注解都要求） ----
        CurrentUser user = UserContext.get();
        if (user == null) {
            log.debug("鉴权失败（10002 未登录）：{} {}", request.getMethod(), request.getRequestURI());
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        // ---- 第二关：角色校验 ----
        if (requireAdmin != null && !user.isAdmin()) {
            log.warn("鉴权失败（10003 非管理员）：userId={}, role={}, uri={}",
                    user.getUserId(), user.getRole(), request.getRequestURI());
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        if (requireAuditor != null && !user.isAuditor()) {
            log.warn("鉴权失败（10003 非审核员）：userId={}, role={}, uri={}",
                    user.getUserId(), user.getRole(), request.getRequestURI());
            throw new BizException(ErrorCode.FORBIDDEN);
        }

        return true;
    }

    /** 方法级优先，其次类级 */
    private <A extends java.lang.annotation.Annotation> A findAnnotation(HandlerMethod method, Class<A> type) {
        A annotation = method.getMethodAnnotation(type);
        if (annotation != null) {
            return annotation;
        }
        return method.getBeanType().getAnnotation(type);
    }
}
