package com.campus.treehole.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Web 配置 —— CORS 跨域 + 上传图片静态资源映射。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）：config 包禁止写业务逻辑。</b>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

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
}
