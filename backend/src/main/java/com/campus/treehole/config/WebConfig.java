package com.campus.treehole.config;

import com.campus.treehole.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Web 配置 —— CORS 跨域 + 上传图片静态资源映射 + 鉴权拦截器注册。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）：config 包禁止写业务逻辑。</b>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    /** 鉴权拦截器（校验 @RequireLogin / @RequireAuditor / @RequireAdmin） */
    private final AuthInterceptor authInterceptor;

    /** 图片存放目录（application.yml 的 treehole.upload.dir） */
    @Value("${treehole.upload.dir:./uploads}")
    private String uploadDir;

    /** 对外访问前缀（application.yml 的 treehole.upload.url-prefix） */
    @Value("${treehole.upload.url-prefix:/uploads}")
    private String uploadUrlPrefix;

    /**
     * 上传图片的静态资源映射。
     *
     * <p>前端拿到的 {@code /uploads/2026/11/xxx.jpg} 由这里映射到本机磁盘目录。
     * 因为 context-path 是 {@code /api/v1}，实际访问地址是 {@code /api/v1/uploads/...}。
     *
     * <p>注意：本方式为"谁都能访问"，适合校内演示。
     * 若将来要改成"私有读 + 签名 URL"，需换成一个 Controller 做鉴权后流式返回。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 目录不存在时先创建，避免首次上传报错
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (Exception e) {
            log.warn("上传目录创建失败：{}，原因={}", dir, e.getMessage());
        }
        String location = "file:" + dir + "/";
        registry.addResourceHandler(uploadUrlPrefix + "/**")
                .addResourceLocations(location);
        log.info("上传目录已映射：{} -> {}", uploadUrlPrefix + "/**", location);
    }

    /**
     * CORS 跨域配置。
     *
     * <p>前后端分离时前端跑在 5173（Vite 默认），后端 8080，属于跨域。
     * 开发期用 {@code allowedOriginPatterns("*")} 最省事；
     * <b>注意不能用 {@code allowedOrigins("*")} 搭配 {@code allowCredentials(true)}</b>，
     * Spring 会直接抛异常（这是常见踩坑点）。
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }

    /**
     * 注册鉴权拦截器。
     *
     * <p><b>⭐ 排除路径说明（每一条都有原因，不要随手删）</b>：
     * <ul>
     *   <li>{@code /health} —— 健康检查，运维与前端探活需要匿名可访问</li>
     *   <li>{@code /doc.html}、{@code /webjars/**}、{@code /v3/api-docs/**}、{@code /swagger-ui/**}
     *       —— Knife4j 接口文档自身的静态资源，被拦截会导致文档页打不开</li>
     *   <li>{@code /uploads/**} —— 用户上传的图片，浏览器用 {@code <img>} 直接加载，
     *       <b>不会带 Authorization 头</b>，拦截会导致图片全部 401</li>
     *   <li>{@code /error} —— Spring Boot 默认错误页，拦截会掩盖真实错误</li>
     * </ul>
     *
     * <p>注意：公开的业务接口（如首页信息流 {@code GET /posts}）<b>不需要在此排除</b> ——
     * 它们本身没标三级注解，拦截器会自动放行（见 {@link AuthInterceptor#preHandle}）。
     * 这里排除的只是"非业务接口"。
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/health",
                        "/doc.html",
                        "/webjars/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-resources/**",
                        "/uploads/**",
                        "/error"
                );
        log.info("鉴权拦截器已注册（校验 @RequireLogin / @RequireAuditor / @RequireAdmin）");
    }
}
