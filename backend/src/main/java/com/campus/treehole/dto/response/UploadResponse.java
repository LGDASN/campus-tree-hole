package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 图片上传响应 —— 对应 {@code POST /upload/image}（《接口文档.md》3.2.1）。
 *
 * <p><b>⭐ {@link #url} 与 {@link #thumbUrl} 都是相对路径</b>（如 {@code /uploads/2026/11/a1b2c3d4.jpg}），
 * 不是完整 URL。前端拼接 {@code baseURL} 展示。
 * 理由：换机器、换域名、换端口都不用改数据库（《数据库设计.md》约定）。
 */
@Data
public class UploadResponse {

    /** 主图相对路径（已剥离 EXIF） */
    private String url;

    /** 缩略图相对路径（列表页用，宽度见 {@code treehole.upload.thumb-width}） */
    private String thumbUrl;

    /** 重编码后的文件大小（字节）—— 注意是**处理后**的大小，不是用户上传时的原始大小 */
    private long sizeBytes;

    /** 服务端探测到的**真实** MIME（不是用户文件名的扩展名） */
    private String mimeType;

    /**
     * 是否已剥离 EXIF。
     *
     * <p><b>⭐ 本字段在本项目中恒为 {@code true}，而且这不是"乐观假设"，是经过验证的</b>：
     * 服务端在重编码之后会<b>重新读取输出图的元数据</b>，
     * 一旦发现仍存在 GPS 或 EXIF 目录，就<b>直接拒绝该图</b>（返回 {@code 20005}），
     * 根本不会走到返回响应这一步。
     *
     * <p>换句话说：<b>能拿到 {@code exifStripped: true} 的图，一定是干净的</b>——
     * 字段保留在契约里，是为了让前端能明确地向用户提示"已移除照片位置信息"，
     * 而不是因为它可能为 {@code false}。
     */
    private boolean exifStripped;

    /** 主图宽度（像素，重编码后的实际值） */
    private int width;

    /** 主图高度（像素） */
    private int height;
}
