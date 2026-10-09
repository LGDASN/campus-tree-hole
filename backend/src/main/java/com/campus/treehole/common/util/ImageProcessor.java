package com.campus.treehole.common.util;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.config.UploadProperties;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.geometry.Positions;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 图片处理 —— <b>EXIF 剥离、真实 MIME 校验、缩略图生成</b>。
 *
 * <p>对应《开发流程文档.md》阶段二"图片上传的四个必须"，也是本项目<b>最重要的隐私保护环节</b>。
 *
 * <p><b>⭐⭐ 为什么 EXIF 剥离是"必须有"而不是"最好有"</b>：
 * 手机拍摄的照片默认写入 <b>GPS 坐标</b>、设备型号、拍摄时间。
 * 若原样存储，用户匿名发一张宿舍照片，<b>任何人下载原图就能定位到具体楼栋</b> ——
 * 这会让整套匿名机制当场失效：昵称随机、身份隔离做得再好，
 * 一张照片就足以定位到人。
 *
 * <p><b>实现策略：解码 → 重编码，而不是"从元数据里删掉 GPS 字段"</b>。
 * 后者的思路是"修补"，只要有任何一个 EXIF 字段被遗漏（设备序列号、镜头型号、
 * 甚至缩略图里嵌套的原始 EXIF），泄露依然发生；
 * 前者是<b>从像素重新生成一张全新的图</b> —— 新图天然不含任何来源信息。
 * <b>这是"白名单"思路战胜"黑名单"思路的地方。</b>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageProcessor {

    private final UploadProperties props;

    /** 主图重编码质量（JPEG）—— 0.85 在肉眼几乎无损与体积之间平衡良好 */
    private static final double OUTPUT_QUALITY = 0.85;

    /**
     * 处理结果。
     *
     * @param mainBytes 剥离元数据后的主图字节
     * @param thumbBytes 缩略图字节
     * @param width 主图宽度（重编码后）
     * @param height 主图高度（重编码后）
     */
    public record Processed(byte[] mainBytes, byte[] thumbBytes, int width, int height) {
    }

    /**
     * 校验并处理图片。
     *
     * <p><b>执行顺序（顺序即安全，不要重排）</b>：
     * <ol>
     *   <li><b>真实 MIME 校验</b> —— 在解码之前做。不是图片的字节没必要进入解码链路
     *       （解码是最容易被恶意构造的输入打挂的环节）</li>
     *   <li><b>解码</b> —— 解码失败说明图片损坏；同时也挡掉"文件头对但内容是垃圾"的构造文件</li>
     *   <li><b>重编码</b> —— <b>这一步是剥离的关键</b></li>
     *   <li><b>⭐ 剥离结果验证</b> —— 重新读一遍输出图的元数据，确认 GPS/EXIF 目录真的没了</li>
     * </ol>
     *
     * @param raw 原始文件字节
     * @return 处理结果
     * @throws BizException {@code 20005} MIME 不在白名单 / 超过大小 / 解码失败 / 剥离验证失败
     */
    public Processed process(byte[] raw) {
        // ---- 1. 大小与真实 MIME 校验 ----
        if (raw == null || raw.length == 0) {
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "未选择文件或文件为空");
        }
        if (raw.length > props.getMaxSizeBytes()) {
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED,
                    "图片超过 " + (props.getMaxSizeBytes() / 1024 / 1024) + "MB 上限");
        }

        String mime = ImageTypeDetector.detect(raw);
        if (!ImageTypeDetector.isAllowed(mime)) {
            // ⚠️ 错误信息里说明"看的是真实类型"，避免用户困惑"我明明是 .jpg"
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED,
                    "仅支持 JPEG / PNG / GIF 格式的图片（服务端按文件真实类型判断，不认扩展名，且不支持 WebP）");
        }

        // ---- 2. 解码 ----
        BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(raw));
        } catch (IOException e) {
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "图片损坏，无法解析");
        }
        if (source == null) {
            // ImageIO 对"文件头正确但内容无法解码"的输入返回 null 而不是抛异常
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "图片损坏，无法解析");
        }
        if (source.getWidth() <= 0 || source.getHeight() <= 0) {
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "图片尺寸非法");
        }

        log.debug("图片解码成功：{}x{}，真实类型 {}，原始大小 {} 字节",
                source.getWidth(), source.getHeight(), mime, raw.length);

        // ---- 3. 重编码（剥离元数据的关键步骤）----
        byte[] mainBytes;
        byte[] thumbBytes;
        int outWidth;
        int outHeight;
        try {
            // 3.1 主图：长边限制 + 重编码。
            //     outputFormat 由**真实 MIME** 决定（不是用户文件名），保证输出格式可控。
            String outputFormat = ImageTypeDetector.extensionOf(mime);
            var mainBuilder = Thumbnails.of(source).outputFormat(outputFormat);

            if (mime.equals("image/jpeg")) {
                // JPEG 用质量 0.85 重编码（体积与观感平衡）
                mainBuilder = mainBuilder.outputQuality(OUTPUT_QUALITY);
            }
            // 只有超过长边上限时才缩放；否则保持原尺寸（避免无谓的重采样损失）
            int maxDim = props.getMaxDimension();
            if (Math.max(source.getWidth(), source.getHeight()) > maxDim) {
                mainBuilder = mainBuilder.size(maxDim, maxDim).keepAspectRatio(true);
            } else {
                mainBuilder = mainBuilder.scale(1.0);
            }

            var mainOut = new java.io.ByteArrayOutputStream();
            mainBuilder.toOutputStream(mainOut);
            mainBytes = mainOut.toByteArray();

            // 3.2 缩略图：宽度固定为 thumbWidth，等比缩放（列表页用）
            int thumbW = Math.min(props.getThumbWidth(), source.getWidth());
            var thumbBuilder = Thumbnails.of(source)
                    .width(thumbW)
                    .outputFormat(outputFormat);
            if (mime.equals("image/jpeg")) {
                thumbBuilder = thumbBuilder.outputQuality(OUTPUT_QUALITY);
            }
            var thumbOut = new java.io.ByteArrayOutputStream();
            thumbBuilder.toOutputStream(thumbOut);
            thumbBytes = thumbOut.toByteArray();

            // 3.3 取重编码后的真实尺寸（缩放可能发生）
            BufferedImage check = ImageIO.read(new ByteArrayInputStream(mainBytes));
            outWidth = check == null ? source.getWidth() : check.getWidth();
            outHeight = check == null ? source.getHeight() : check.getHeight();
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("图片重编码失败：type={}, size={}, 原因={}", mime, raw.length, e.getMessage());
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "图片处理失败，请换一张试试");
        }

        // ---- 4. ⭐ 剥离结果验证（本项目最关键的一次断言）----
        //    "我们调用了重编码"不等于"元数据真的没了"。必须读一遍输出图来证明。
        verifyStripped(mainBytes, raw);

        return new Processed(mainBytes, thumbBytes, outWidth, outHeight);
    }

    /**
     * ⭐ 验证重编码后的图片确实不含 GPS 与 EXIF 元数据。
     *
     * <p><b>为什么必须验证而不是"相信重编码"</b>：
     * {@code Thumbnailator} 输出时理论上不带元数据，但这是一个<b>依赖第三方库行为</b>的假设。
     * 一旦某次升级、某种格式的特殊分支、或某张图的异常结构让元数据保留下来，
     * 泄露就会<b>静默发生</b>——接口照样返回 {@code exifStripped: true}，
     * 而用户以为安全的照片其实带着家庭住址。
     *
     * <p><b>所以这里做的是"事后检查"而不是"事前假设"</b>：重新读输出图的元数据，
     * 只要还能看到 GPS 目录，就拒绝这张图（{@code 20005}）。
     * <b>宁可用不了图，也不能让一张带 GPS 的图流出去</b> —— 这是不可逆的风险，
     * 与"用户体验下降"完全不对等。
     *
     * @param outputBytes 重编码后的图片字节
     * @param originalBytes 原图字节（仅用于日志中说明"原图确实带了什么"）
     */
    private void verifyStripped(byte[] outputBytes, byte[] originalBytes) {
        Metadata meta;
        try {
            meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(outputBytes));
        } catch (Exception e) {
            // 读不出元数据有两种可能：① 输出图确实没有元数据（读取器抛异常）
            //                      ② 输出图损坏
            // ② 会让图片本身无法显示，属于更严重的问题，不能默默当作"剥离成功"。
            // 用 ImageIO 再解一次：能解码说明图是好的，读不出元数据是①，放行。
            if (canDecode(outputBytes)) {
                log.debug("输出图无法读取元数据（说明已无元数据），且图片可正常解码 —— 视为剥离成功");
                return;
            }
            log.error("⭐ EXIF 剥离验证失败：输出图既读不出元数据也无法解码，拒绝该图");
            throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED, "图片处理失败，请换一张试试");
        }

        // ① GPS 目录必须为空 —— 这是最致命的一类元数据（直接定位到楼栋）
        var gpsDirs = meta.getDirectoriesOfType(GpsDirectory.class);
        for (GpsDirectory gps : gpsDirs) {
            if (!gps.isEmpty()) {
                log.error("⭐⭐ 严重：输出图仍含 GPS 目录（{} 个标签），已拒绝该图。"
                        + "原图大小 {} 字节", gps.getTagCount(), originalBytes.length);
                throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED,
                        "图片位置信息未能移除，出于隐私保护已拒绝该图");
            }
        }

        // ② EXIF 目录必须为空（设备型号、拍摄时间、序列号等）
        for (Class<? extends Directory> type : List.of(ExifIFD0Directory.class, ExifSubIFDDirectory.class)) {
            for (Directory dir : meta.getDirectoriesOfType(type)) {
                if (!dir.isEmpty()) {
                    log.error("⭐⭐ 严重：输出图仍含 {} 目录（{} 个标签），已拒绝该图",
                            dir.getName(), dir.getTagCount());
                    throw new BizException(ErrorCode.IMAGE_PROCESS_FAILED,
                            "图片设备信息未能移除，出于隐私保护已拒绝该图");
                }
            }
        }

        // ③ 记录剥离掉的标签数（便于运维核对剥离是否真的在工作）
        int removed = countSensitiveTags(originalBytes);
        log.debug("EXIF 剥离验证通过：输出图无 GPS 与 EXIF 元数据（原图含 {} 个敏感标签）", removed);
    }

    /**
     * 统计原图中的敏感标签数（仅用于日志，让"剥离生效"这件事在日志里可见）。
     *
     * <p>读取原图元数据失败不影响主流程 —— 原图只是"来源"，
     * 它带什么元数据不改变"输出图必须干净"这个结论。
     */
    private int countSensitiveTags(byte[] originalBytes) {
        try {
            Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(originalBytes));
            List<Directory> all = new ArrayList<>();
            meta.getDirectories().forEach(all::add);
            return all.stream().mapToInt(Directory::getTagCount).sum();
        } catch (Exception e) {
            return 0;
        }
    }

    /** 图片能否被正常解码（用于区分"无元数据"与"图损坏"） */
    private boolean canDecode(byte[] bytes) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            return img != null && img.getWidth() > 0 && img.getHeight() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 把字节写入文件（原子落地：先写临时文件再移动）。
     *
     * <p><b>⭐ 为什么要"先写临时文件再移动"</b>：直接写目标文件时，
     * 若写入过程中进程被杀/磁盘写满，会留下一个<b>半截的损坏文件</b>，
     * 而它的路径已经可能被返回给了前端。用临时文件 + 原子移动，
     * 保证"目标路径存在"就意味着"内容完整"。
     */
    public Path writeAtomically(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            // 某些文件系统不支持原子移动（如部分网络盘），退化为普通移动
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    /**
     * 计算"居中裁剪的正方形"缩略图参数（备用）。
     *
     * <p>当前上传接口用的是等比缩放（不裁剪），保留本方法是为了将来
     * 头像/九宫格视图需要方形缩略图时不用重新推导。
     */
    public static Positions centerPosition() {
        return Positions.CENTER;
    }
}
