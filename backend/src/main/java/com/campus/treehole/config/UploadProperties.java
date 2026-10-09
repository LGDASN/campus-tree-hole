package com.campus.treehole.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 图片上传配置 —— 绑定 {@code treehole.upload}（见 application.yml）。
 *
 * <p>对应密钥在 {@code application.yml} 中：
 * <pre>
 * treehole:
 *   upload:
 *     dir: ./uploads          # 存放目录（已在 .gitignore 中排除）
 *     url-prefix: /uploads    # 对外访问前缀（WebConfig 映射为静态资源）
 *     max-count: 9            # 单帖最多 9 张
 *     thumb-width: 400        # 缩略图宽度
 * </pre>
 */
@Slf4j
@Component
@ConfigurationProperties(prefix = "treehole.upload")
public class UploadProperties {

    /** 图片存放目录（相对项目根目录） */
    private String dir = "./uploads";

    /** 对外访问前缀 */
    private String urlPrefix = "/uploads";

    /** 单帖最多图片数（FR-POST-002） */
    private int maxCount = 9;

    /** 缩略图宽度（像素） */
    private int thumbWidth = 400;

    /**
     * 单张图片大小上限（字节）。
     *
     * <p><b>⚠️ 与 {@code spring.servlet.multipart.max-file-size: 10MB} 是两个独立的限制</b>：
     * Spring 的限制在 <b>multipart 解析阶段</b>触发，抛的是 {@code MaxUploadSizeExceededException}
     * （由 {@code GlobalExceptionHandler} 兜底成 20005）；
     * 本字段在 <b>业务层流式读取时</b>再次校验，保证即使有人绕过分层配置（或将来改用
     * 非 multipart 上传），限制依然成立。<b>安全边界不能只依赖一层配置。</b>
     */
    private long maxSizeBytes = 10L * 1024 * 1024;

    /**
     * 图片长边上限（像素）。
     *
     * <p><b>⭐ 为什么需要它</b>：手机原图常有 4000×3000 以上，单张 3-8MB。
     * 一个帖子 9 张就是几十 MB 的存储与带宽 —— 校内演示环境的磁盘与带宽都有限。
     * 更重要的是：<b>原始分辨率对"树洞配图"没有任何价值</b>，
     * 用户拍的是随手照，展示尺寸最多也就千像素级。
     *
     * <p>超过此长边时等比缩小。<b>这不是"压缩画质"，而是"去掉用不到的分辨率"。</b>
     */
    private int maxDimension = 1920;

    /**
     * 启动时解析并创建上传目录。
     *
     * <p><b>⭐ 为什么在启动时就建目录</b>：若等到第一次上传才创建，
     * 一旦目录不可写（磁盘满、权限不足、路径写错），错误会出现在<b>用户上传时</b>——
     * 变成"功能上线了才发现用不了"。启动即验证是更早、更便宜的失败。
     */
    @PostConstruct
    public void init() {
        try {
            Path dirPath = Paths.get(dir).toAbsolutePath().normalize();
            Files.createDirectories(dirPath);
            if (!Files.isWritable(dirPath)) {
                log.error("⚠️ 上传目录不可写：{} —— 所有图片上传都会失败，请检查磁盘与权限", dirPath);
            } else {
                log.info("上传目录就绪：{}（对外前缀 {}，单张上限 {}MB，长边上限 {}px）",
                        dirPath, urlPrefix, maxSizeBytes / 1024 / 1024, maxDimension);
            }
        } catch (Exception e) {
            log.error("⚠️ 上传目录创建失败：{}，原因={} —— 图片上传功能将不可用", dir, e.getMessage());
        }
    }

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = dir;
    }

    public String getUrlPrefix() {
        return urlPrefix;
    }

    public void setUrlPrefix(String urlPrefix) {
        this.urlPrefix = urlPrefix;
    }

    public int getMaxCount() {
        return maxCount;
    }

    public void setMaxCount(int maxCount) {
        this.maxCount = maxCount;
    }

    public int getThumbWidth() {
        return thumbWidth;
    }

    public void setThumbWidth(int thumbWidth) {
        this.thumbWidth = thumbWidth;
    }

    public long getMaxSizeBytes() {
        return maxSizeBytes;
    }

    public void setMaxSizeBytes(long maxSizeBytes) {
        this.maxSizeBytes = maxSizeBytes;
    }

    public int getMaxDimension() {
        return maxDimension;
    }

    public void setMaxDimension(int maxDimension) {
        this.maxDimension = maxDimension;
    }
}
