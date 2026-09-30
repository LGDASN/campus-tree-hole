package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 帖子图片 —— 对应表 {@code post_image}（见《数据库设计.md》第二章第 4 节）。
 *
 * <p><b>⭐⭐ {@link #exifStripped} 是本项目最容易被忽略、但后果最严重的字段。</b>
 *
 * <p>手机拍摄的照片默认带 GPS 坐标。如果不剥离 EXIF，
 * 用户匿名发的每一张图都能被精确定位 —— <b>帖子文字匿了，图片把人卖了</b>。
 *
 * <p><b>上传流程的三条硬要求</b>（见《开发流程文档.md》阶段二）：
 * <ol>
 *   <li>用 {@code metadata-extractor} 读取并剥离 EXIF，再经 {@code Thumbnailator} 重写图片</li>
 *   <li><b>剥离失败必须剔除该图并告警</b>（{@link #exifStripped} 为 0 的图不得进入发布流程）——
 *       宁可用不了图，也不能让带 GPS 的图流出。这是不可逆风险</li>
 *   <li>{@link #mimeType} 必须服务端探测真实类型，<b>不信任文件扩展名</b>
 *       （{@code .exe} 改名 {@code .jpg} 是最基础的绕过手段）</li>
 * </ol>
 *
 * <p>验证方式：上传含 GPS 的图片后下载，用工具检查 EXIF 应全部为空（T-ANON-030）。
 */
@Data
@TableName("post_image")
public class PostImage {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 帖子 ID（逻辑外键 → post.id） */
    private Long postId;

    /** 图片相对路径，如 {@code /uploads/2026/11/xxx.jpg} —— 存相对路径，换机器不用改库 */
    private String url;

    /** 缩略图路径（列表页用，避免加载原图） */
    private String thumbUrl;

    /** 文件大小（字节） */
    private Integer sizeBytes;

    /** ⭐ 真实 MIME 类型（服务端探测，不信任扩展名）：image/jpeg、image/png、image/webp、image/gif */
    private String mimeType;

    /**
     * ⭐ EXIF 是否已剥离（1=已剥离）。
     *
     * <p><b>0 表示剥离失败</b>，该图必须被剔除并告警，不得进入发布流程。
     */
    private Boolean exifStripped;

    /** 展示顺序 */
    private Integer sortOrder;

    private LocalDateTime createdAt;
}
