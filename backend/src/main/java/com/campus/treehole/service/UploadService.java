package com.campus.treehole.service;

import com.campus.treehole.dto.response.UploadResponse;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传服务（《接口文档.md》3.2.1）。
 *
 * <p><b>本服务只做"落磁盘 + 返回路径"，不写任何业务表</b>：
 * 图片与帖子的关联在发帖时写入 {@code post_image}。
 * 这样"传了图但没发帖"不会产生孤儿记录 ——
 * 磁盘上会有未被引用的文件，由定时任务按天清理，属可接受代价。
 */
public interface UploadService {

    /**
     * 上传图片 —— 对应 {@code POST /upload/image}（3.2.1）。
     *
     * <p><b>⭐⭐ 本方法的核心是"必须剥离 EXIF"</b>：
     * 手机照片默认带 GPS 坐标，不剥离则"用户匿名发一张宿舍照片，
     * 任何人下载原图就能定位到具体楼栋"——整套匿名机制当场失效。
     *
     * <p><b>剥离失败必须拒绝（不是放行后标记）</b>：
     * 这是不可逆的风险，与"用户体验下降"完全不对等。
     *
     * @param file multipart 文件
     * @return 主图与缩略图的相对路径、处理后大小、真实 MIME
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 未选择文件 · {@code 20005} 超过大小 / 真实 MIME 不在白名单 /
     *         图片损坏 / EXIF 剥离验证失败 · {@code 20001} 单位时间上传超限
     */
    UploadResponse upload(MultipartFile file);
}
