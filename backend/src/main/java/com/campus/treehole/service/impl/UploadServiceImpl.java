package com.campus.treehole.service.impl;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.util.ImageProcessor;
import com.campus.treehole.common.util.ImageTypeDetector;
import com.campus.treehole.config.UploadProperties;
import com.campus.treehole.dto.response.UploadResponse;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.mapper.UploadRecordMapper;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.service.UploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 图片上传服务实现（《接口文档.md》3.2.1）。
 *
 * <p><b>⭐⭐ 这是本项目最重要的隐私保护接口</b>，
 * 对应《开发流程文档.md》阶段二"图片上传的四个必须"。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadServiceImpl implements UploadService {

    private final UploadProperties props;
    private final ImageProcessor imageProcessor;
    private final CacheUtil cacheUtil;
    private final com.campus.treehole.config.SystemParams systemParams;
    /** ⭐ 上传留痕 —— 发帖时的图片归属校验依据（见 UploadRecord 的说明） */
    private final UploadRecordMapper uploadRecordMapper;

    /** 上传限流：单用户每分钟最多 20 次（一个帖子 9 张，留出重传余量） */
    private static final int UPLOAD_LIMIT_PER_MINUTE = 20;

    /** 目录按年月分片：uploads/2026/11/ —— 避免单目录堆几万个文件 */
    private static final DateTimeFormatter MONTH_DIR = DateTimeFormatter.ofPattern("yyyy/MM");

    /**
     * 上传图片 —— 对应 {@code POST /upload/image}（3.2.1）。
     *
     * <p><b>执行顺序</b>：
     * <ol>
     *   <li>取当前用户（未登录抛 10002 —— 由 {@code @RequireLogin} 保证，此处再取一次用于限流与日志）</li>
     *   <li>限流（Redis，<b>按 userId 而非 IP</b>）</li>
     *   <li>读取字节并做 MIME / 大小 / 剥离三重处理（{@link ImageProcessor}）</li>
     *   <li>落盘（文件名由服务端生成，不用用户文件名）</li>
     *   <li>拼相对路径返回</li>
     * </ol>
     *
     * <p><b>⚠️ 任何一步失败都会清理已落盘的文件</b>：主图写完但缩略图失败时，
     * 若不清理就会留下一个永远不被引用的孤儿文件。
     */
    @Override
    public UploadResponse upload(MultipartFile file) {
        Long userId = UserContext.requireUserId();

        // ---- 1. 基本校验 ----
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择要上传的图片");
        }
        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "文件名不能为空");
        }

        // ---- 2. 限流（按 userId，不按 IP）----
        long used = cacheUtil.increment(CacheKeys.rateUpload(userId), Duration.ofMinutes(1));
        if (used == -1) {
            // Redis 不可用：降级放行。上传本身有大小与类型校验兜底，不因限流失效而拒绝服务。
            log.warn("[降级] 上传限流不可用（Redis 异常），本次放行");
        } else if (used > systemParams.getUploadRateLimit().getPerHour()) {
            log.warn("上传超限：userId={}, 本分钟第 {} 次", userId, used);
            throw new BizException(ErrorCode.RATE_LIMITED, "上传太频繁了，请稍后再试");
        }

        // ---- 3. 读取字节（大小上限已由 multipart 配置 + ImageProcessor 双重校验）----
        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            log.warn("读取上传文件失败：userId={}, name={}", userId, originalName);
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "文件读取失败，请重试");
        }

        // ---- 4. ⭐⭐ 核心：真实 MIME 校验 + EXIF 剥离 + 缩略图 ----
        ImageProcessor.Processed processed = imageProcessor.process(raw);

        // ⚠️ 用"真实 MIME"而不是 file.getContentType()（后者来自请求头，可被伪造）
        String realMime = ImageTypeDetector.detect(raw);
        String ext = ImageTypeDetector.extensionOf(realMime);

        // ---- 5. 落盘 ----
        // ⭐ 文件名完全由服务端生成：用户文件名可能带 .php/.jsp 之类后缀，
        //    原样落盘在错误配置的服务器上可能被当作脚本执行。
        String baseName = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String monthPath = LocalDate.now().format(MONTH_DIR);
        Path dir = Paths.get(props.getDir()).toAbsolutePath().normalize().resolve(monthPath);

        Path mainPath = dir.resolve(baseName + "." + ext);
        Path thumbPath = dir.resolve(baseName + "_thumb." + ext);

        List<Path> written = new ArrayList<>();
        try {
            imageProcessor.writeAtomically(mainPath, processed.mainBytes());
            written.add(mainPath);
            imageProcessor.writeAtomically(thumbPath, processed.thumbBytes());
            written.add(thumbPath);
        } catch (IOException e) {
            cleanup(written);
            log.error("图片落盘失败：userId={}, dir={}, 原因={}", userId, dir, e.getMessage());
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "图片保存失败，请重试");
        }

        // ---- 6. 拼相对路径 ----
        String prefix = props.getUrlPrefix();
        String url = prefix + "/" + monthPath + "/" + baseName + "." + ext;
        String thumbUrl = prefix + "/" + monthPath + "/" + baseName + "_thumb." + ext;

        log.info("图片上传成功：userId={}, 原图 {} 字节 → 处理后 {} 字节（{}x{}，{}），已剥离 EXIF",
                userId, raw.length, processed.mainBytes().length,
                processed.width(), processed.height(), realMime);

        // ---- 7. ⭐ 写上传留痕（解决三个问题，见 UploadRecord 的类注释）----
        //   ① 发帖时的**归属校验**（否则任何人可用别人上传的图片路径发帖）
        //   ② 发帖时补全 post_image 需要的 thumb_url / size_bytes / mime_type
        //      （3.4.1 的 images 字段只有 url，传不过来这些）
        //   ③ 孤儿文件回收（referenced=0 且超期的文件可清理）
        UploadRecord record = new UploadRecord();
        record.setUserId(userId);
        record.setUrl(url);
        record.setThumbUrl(thumbUrl);
        record.setSizeBytes((long) processed.mainBytes().length);
        record.setMimeType(realMime);
        record.setExifStripped(1);
        record.setReferenced(0);
        try {
            uploadRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 极端情况：同一路径已存在（uuid 碰撞，概率可忽略）。
            // 图片已落盘且可用，因此不因留痕失败而让整个上传失败 ——
            // 但要记 warn，因为发帖时会因"查不到归属"而拒绝这张图。
            log.warn("⭐ 上传记录写入冲突（同一 url 已存在），该图将无法用于发帖：url={}", url);
        }

        UploadResponse resp = new UploadResponse();
        resp.setUrl(url);
        resp.setThumbUrl(thumbUrl);
        // ⭐ 返回**处理后**的大小，不是用户上传时的原始大小 ——
        //    前端用这个值展示"图片已优化"更有意义，也避免用户以为"我的图被原样存了"
        resp.setSizeBytes(processed.mainBytes().length);
        resp.setMimeType(realMime);
        // ⭐ 恒为 true：能走到这里说明 ImageProcessor 的剥离验证已通过（否则早就抛 20005 了）
        resp.setExifStripped(true);
        resp.setWidth(processed.width());
        resp.setHeight(processed.height());
        return resp;
    }

    /**
     * 清理已写入的文件（失败回滚用）。
     *
     * <p>删除失败只记 warn 不抛异常 —— 此时正在处理另一个错误，
     * 再抛一个异常会掩盖真正的原因。
     */
    private void cleanup(List<Path> paths) {
        for (Path p : paths) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException e) {
                log.warn("清理残留文件失败（不影响主流程）：{}", p);
            }
        }
    }
}
