package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 图片上传记录 —— 对应表 {@code upload_record}（见《数据库设计.md》第二章第 15 节）。
 *
 * <p><b>⭐ 为什么"上传"这件事需要独立留痕（本项目实现发帖时发现的真实缺口）</b>：
 *
 * <p>接口 3.2.1 的设计是"只落磁盘、不写业务表"，以避免"传了图但没发帖"产生孤儿记录。
 * 但那带来两个无法回避的问题：
 * <ol>
 *   <li><b>元数据传不过来</b>：发帖（3.4.1）的 {@code images} 是**字符串数组**（只有 url），
 *       而 {@code post_image} 需要 `thumb_url` / `size_bytes` / `mime_type` ——
 *       仅凭一个 url 无法填出这些列</li>
 *   <li><b>无法校验归属</b>：3.2.1 承诺"引用了不属于本人会话的图片路径 → 20005"，
 *       但没有这张表时，<b>服务端根本不知道某个 url 是谁传的</b> ——
 *       任何人都能用别人上传的图片路径发帖</li>
 * </ol>
 *
 * <p>本表同时解决第三个问题：<b>孤儿文件回收</b>——
 * {@code referenced=0} 且超过 24 小时的文件可以安全清理。
 *
 * <p><b>⚠️ 与 {@code post_image} 的分工</b>：
 * <ul>
 *   <li>{@code upload_record}：记"上传过什么"（谁传的、元数据、是否被引用）</li>
 *   <li>{@code post_image}：记"某个帖子用了哪几张"（含排序）</li>
 * </ul>
 * 一张图可能上传后从未被使用，那时只有本表有记录 —— 这是正常的，不是数据不一致。
 */
@Data
@TableName("upload_record")
public class UploadRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 上传者 ID —— <b>归属校验的唯一依据</b> */
    private Long userId;

    /** 主图相对路径（发帖时回传的就是它） */
    private String url;

    /** 缩略图相对路径（发帖时写入 {@code post_image.thumb_url}） */
    private String thumbUrl;

    /** 处理后的文件大小（写入 {@code post_image.size_bytes}） */
    private Long sizeBytes;

    /** 服务端探测的真实 MIME（写入 {@code post_image.mime_type}） */
    private String mimeType;

    /** 是否已剥离 EXIF。本项目恒为 {@code 1} —— 剥离失败会被拒绝上传，不会走到这里 */
    private Integer exifStripped;

    /**
     * 是否已被某个帖子引用（孤儿清理依据）。
     *
     * <p><b>⚠️ 本字段是"尽力而为"的标记，不是强一致约束</b>：
     * 帖子被删除后这里不会自动改回 0（那需要额外的级联逻辑）。
     * 因此孤儿清理任务应"以 {@code post_image} 是否引用为准"再做一次核对，
     * <b>不能只看本字段就删文件</b>。
     */
    private Integer referenced;

    private LocalDateTime createdAt;
}
