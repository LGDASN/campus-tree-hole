package com.campus.treehole.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * JWT 认证过滤器 —— 解析 {@code Authorization: Bearer <token>}，把登录用户写入 {@link UserContext}。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）：过滤器负责"识别你是谁"，不负责"你能不能访问"。</b>
 * 权限判断在 {@link AuthInterceptor} 里做。这样分工的好处：
 * 本过滤器对所有请求一视同仁地尝试解析 token，未登录的请求也能进入，
 * 从而支持"首页/帖子详情允许游客浏览、但登录后能看到 liked 状态"这类接口
 * （见《接口文档.md》3.4.4 的 liked / favorited 字段）。
 *
 * <p><b>⭐ 两个关键设计点</b>：
 * <ol>
 *   <li><b>token 无效不在这里拦截</b>：解析失败只意味着"未登录"，直接放行。
 *       真正需要登录的接口由 {@code @RequireLogin} 拦截并返回 10002。
 *       若在这里直接返回 401，游客就无法浏览公开内容了。</li>
 *   <li><b>clear 必须写在 finally 里</b>：Tomcat 复用线程，若不清除，
 *       下一个请求会拿到上一个请求的登录态 —— 最严重的越权漏洞。</li>
 * </ol>
 *
 * <p>{@code @Order(1)} 保证它在其他过滤器之前执行。
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String token = JwtUtil.stripPrefix(request.getHeader("Authorization"));
            if (token != null) {
                CurrentUser user = jwtUtil.parse(token);
                if (user != null) {
                    UserContext.set(user);
                    if (log.isDebugEnabled()) {
                        log.debug("已识别登录用户：userId={}, role={}, uri={}",
                                user.getUserId(), user.getRole(), request.getRequestURI());
                    }
                }
                // 解析失败（过期/伪造）时什么都不做，视为未登录，继续放行
            }
            filterChain.doFilter(request, response);
        } finally {
            // ⭐ 必须清理。任何异常路径都要走到这里，否则会污染线程池中的下一个请求。
            UserContext.clear();
        }
    }
}
