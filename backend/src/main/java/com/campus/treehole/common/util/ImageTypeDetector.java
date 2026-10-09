package com.campus.treehole.common.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

/**
 * 图片类型探测与大小限制（不信任扩展名）。
 *
 * <p><b>⭐ 为什么必须看文件头而不是扩展名</b>：把 {@code evil.exe} 改名成 {@code cat.jpg}
 * 是最基础的绕过手段，任何"按扩展名判断"的校验都挡不住。
 * 真实类型只能从文件内容的 magic number 读出来。
 *
 * <p><b>⚠️ 本类刻意不包含 {@code image/webp}</b>：
 * WebP 虽然常见（手机截图、网页图片），但 <b>JDK 自带 ImageIO 不能解码 WebP</b>——
 * 要支持就得引入额外的解码库。而"剥离 EXIF"依赖的解码/重编码链路
 * （{@code Thumbnailator} 基于 ImageIO）也就无法工作。
 *
 * <p><b>本项目的取舍是：支持 JPEG / PNG / GIF 三种，拒绝 WebP，并明确告知用户。</b>
 * 理由：这三种覆盖了手机相册与截图的绝大多数场景；
 * 而<b>引入一个额外解码库只为多支持一种格式，与"匿名机制必须闭环"相比不值得</b>——
 * 若为支持 WebP 而放行"无法重编码"的图片，就等于让带 GPS 的图绕过剥离。
 * <b>宁可用不了某种格式，也不能让剥离失效。</b>
 */
public final class ImageTypeDetector {

    private ImageTypeDetector() {
    }

    /** JPEG 文件头：FF D8 FF */
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    /** PNG 文件头：89 50 4E 47 0D 0A 1A 0A */
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    /** GIF 文件头：GIF87a / GIF89a */
    private static final byte[] GIF_MAGIC = {'G', 'I', 'F', '8'};

    /** 白名单 MIME（与《接口文档.md》3.2.1 一致，但不含 webp） */
    private static final Set<String> ALLOWED = Set.of("image/jpeg", "image/png", "image/gif");

    /**
     * 从字节数组判断真实 MIME。
     *
     * @return MIME 字符串；无法识别时返回 {@code null}
     */
    public static String detect(byte[] head) {
        if (head == null || head.length < 4) {
            return null;
        }
        if (startsWith(head, JPEG_MAGIC)) {
            return "image/jpeg";
        }
        if (startsWith(head, PNG_MAGIC)) {
            return "image/png";
        }
        if (startsWith(head, GIF_MAGIC)) {
            return "image/gif";
        }
        return null;
    }

    /**
     * 从输入流探测真实 MIME（会消耗流的前若干字节，调用方需自行 reset 或重新获取流）。
     *
     * @return MIME 字符串；无法识别或流为空时返回 {@code null}
     */
    public static String detect(InputStream in) throws IOException {
        byte[] head = new byte[16];
        int read = 0;
        while (read < head.length) {
            int n = in.read(head, read, head.length - read);
            if (n < 0) {
                break;
            }
            read += n;
        }
        if (read <= 0) {
            return null;
        }
        byte[] actual = new byte[read];
        System.arraycopy(head, 0, actual, 0, read);
        return detect(actual);
    }

    /** 是否在白名单内 */
    public static boolean isAllowed(String mime) {
        return mime != null && ALLOWED.contains(mime);
    }

    /** 白名单（用于错误提示，让用户知道该传什么格式） */
    public static Set<String> allowedTypes() {
        return ALLOWED;
    }

    /**
     * MIME → 文件扩展名。
     *
     * <p><b>⚠️ 存储用扩展名由 MIME 推导，而不是沿用用户上传的文件名</b>：
     * 用户文件名可能带 {@code .php}、{@code .jsp} 之类的后缀，
     * 若原样落盘，在某些错误配置的服务器上可能被当作脚本执行。
     * <b>存储名完全由服务端决定，是消除这一类风险最简单的方式。</b>
     */
    public static String extensionOf(String mime) {
        if (mime == null) {
            return "bin";
        }
        return switch (mime) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/gif" -> "gif";
            default -> "bin";
        };
    }

    private static boolean startsWith(byte[] data, byte[] magic) {
        if (data.length < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (data[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }
}
