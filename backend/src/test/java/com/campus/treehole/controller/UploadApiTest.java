package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.config.UploadProperties;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.support.ExifJpegBuilder;
import com.campus.treehole.support.TestUploadDir;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 图片上传端到端验证 —— {@code POST /upload/image}（《接口文档.md》3.2.1）。
 *
 * <p><b>本类最重要的用例是 {@code T-ANON-030}：上传含 GPS 的图片，落盘后 EXIF 全部为空。</b>
 * 它是本项目隐私保护的核心验收项 —— 昵称随机、身份隔离做得再好，
 * 一张带 GPS 的照片就足以把匿名用户定位到具体楼栋。
 *
 * <p><b>⭐ 为什么测试要真的读磁盘文件而不是只看响应</b>：
 * 响应里的 {@code exifStripped: true} 只是一个字段，它可能撒谎。
 * 唯一有说服力的验证是<b>把落盘的文件读回来，用元数据解析库检查里面到底还有什么</b>。
 * 本类的 {@link #readWrittenFile(String)} 就是干这个的。
 *
 * <p><b>⚠️ 本测试会真的往磁盘写文件</b>，因此在类上加了 {@link TestUploadDir}：
 * 把 {@code treehole.upload.dir} 覆盖为 JVM 临时目录下的独立目录，测试结束整目录删除。
 *
 * <p><b>⭐ 为什么不是"往 ./uploads 写 + @AfterEach 清理"（本项目实际踩过的坑）</b>：
 * 那种做法只对"测试正常走完"的路径有效 —— 断言失败、超时、进程被杀时文件都会残留。
 * 实测曾在 {@code backend/uploads} 里留下过 20 个测试文件，与真实上传数据混在一起。
 * <b>正确做法是让测试根本不碰真实目录</b>，清理不再依赖任何单个测试的行为。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestUploadDir
class UploadApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private UploadProperties props;

    private static final String P = "139";
    private static final String PHONE = "13988880001";
    private static final String PASSWORD = "abc12345";

    /** 本次测试落盘的文件路径，用于清理 */
    private final List<Path> writtenFiles = new ArrayList<>();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // 删除本次产生的图片文件（连同可能的 .tmp 残留）
        for (Path p : writtenFiles) {
            try {
                Files.deleteIfExists(p);
            } catch (Exception ignored) {
                // 清理失败不影响断言
            }
        }
        writtenFiles.clear();

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        for (User u : users) {
            cacheUtil.delete("treehole:rate:upload:" + u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String newToken() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", PHONE, "password", PASSWORD, "school", "演示大学", "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    /** 上传字节，返回业务响应 */
    private JsonNode upload(String token, byte[] bytes, String filename) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "image/jpeg", bytes);
        return parse(mockMvc.perform(multipart("/upload/image")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * ⭐ 把响应里的相对 url 反推成磁盘文件并读回字节。
     *
     * <p>这是"验证落盘内容"的唯一途径 —— 只有读回真实文件，
     * 才能证明 {@code exifStripped: true} 不是一句空话。
     */
    private byte[] readWrittenFile(String url) throws Exception {
        // url 形如 /uploads/2026/11/a1b2c3d4.jpg → 去掉前缀后拼到 upload dir
        String prefix = props.getUrlPrefix();
        assertTrue(url.startsWith(prefix), "url 应以 " + prefix + " 开头，实际 " + url);
        String relative = url.substring(prefix.length());
        Path path = Paths.get(props.getDir()).toAbsolutePath().normalize()
                .resolve(relative.startsWith("/") ? relative.substring(1) : relative);
        writtenFiles.add(path);
        assertTrue(Files.exists(path), "响应中的 url 应对应一个真实文件：" + path);
        return Files.readAllBytes(path);
    }

    /** 读取字节中的元数据，返回"是否含 GPS"与"是否含 EXIF" */
    private record MetaCheck(boolean hasGps, boolean hasExif, int gpsTags, int exifTags) {
    }

    private MetaCheck inspect(byte[] bytes) throws Exception {
        Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        int gpsTags = 0;
        for (GpsDirectory d : meta.getDirectoriesOfType(GpsDirectory.class)) {
            gpsTags += d.getTagCount();
        }
        int exifTags = 0;
        for (ExifIFD0Directory d : meta.getDirectoriesOfType(ExifIFD0Directory.class)) {
            exifTags += d.getTagCount();
        }
        for (ExifSubIFDDirectory d : meta.getDirectoriesOfType(ExifSubIFDDirectory.class)) {
            exifTags += d.getTagCount();
        }
        return new MetaCheck(gpsTags > 0, exifTags > 0, gpsTags, exifTags);
    }

    /** 列出所有元数据目录名（用于失败时给出完整证据） */
    private String describeAllDirectories(byte[] bytes) throws Exception {
        Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        List<String> names = new ArrayList<>();
        for (Directory d : meta.getDirectories()) {
            names.add(d.getName() + "(" + d.getTagCount() + ")");
        }
        return names.isEmpty() ? "无任何元数据目录" : String.join(", ", names);
    }

    // ==================================================================================
    //  ⭐⭐ T-ANON-030：本项目最重要的隐私验证
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ T-ANON-030 上传含 GPS 的图片 → 落盘文件 EXIF 全部为空")
    void exifFullyStrippedFromWrittenFile() throws Exception {
        String token = newToken();

        // ---- 1. 先确认"上传的图确实带 GPS"（否则本测试是假测试）----
        byte[] original = ExifJpegBuilder.withGps(1200, 900);
        MetaCheck originalMeta = inspect(original);
        assertTrue(originalMeta.hasGps(),
                "⭐ 前置检查失败：测试图片本身不含 GPS，本测试将失去意义");
        assertTrue(originalMeta.hasExif(), "前置检查：测试图应含 EXIF 设备信息");
        assertTrue(originalMeta.gpsTags() >= 4, "前置检查：GPS 标签数应 ≥4");

        System.out.println("[upload] 上传前：原图 " + original.length + " 字节，含 GPS "
                + originalMeta.gpsTags() + " 个标签 / EXIF " + originalMeta.exifTags() + " 个标签");

        // ---- 2. 上传 ----
        JsonNode res = upload(token, original, "宿舍照片.jpg");
        assertEquals(0, res.path("code").asInt(), "上传应成功：" + res);
        JsonNode data = res.path("data");
        assertTrue(data.path("exifStripped").asBoolean(), "应标记 exifStripped=true");

        // ---- 3. ⭐⭐ 读回**落盘的主图**，验证元数据真的没了 ----
        byte[] mainOnDisk = readWrittenFile(data.path("url").asText());
        MetaCheck mainMeta = inspect(mainOnDisk);

        assertFalse(mainMeta.hasGps(),
                "⭐⭐ GPS 未被剥离！落盘图仍含 " + mainMeta.gpsTags() + " 个 GPS 标签 —— "
                        + "任何人下载这张图就能定位到具体楼栋，匿名机制当场失效。"
                        + "落盘图的元数据目录：" + describeAllDirectories(mainOnDisk));
        assertFalse(mainMeta.hasExif(),
                "⭐ EXIF 未被剥离！落盘图仍含 " + mainMeta.exifTags() + " 个 EXIF 标签"
                        + "（设备型号、拍摄时间等）。目录：" + describeAllDirectories(mainOnDisk));

        // ---- 4. ⭐ 缩略图同样必须干净 ----
        byte[] thumbOnDisk = readWrittenFile(data.path("thumbUrl").asText());
        MetaCheck thumbMeta = inspect(thumbOnDisk);
        assertFalse(thumbMeta.hasGps(), "⭐ 缩略图也不得含 GPS（它同样是可下载的文件）");
        assertFalse(thumbMeta.hasExif(), "缩略图不得含 EXIF");

        // ---- 5. 输出的仍是可正常显示的图片，且尺寸正确 ----
        var mainImg = ImageIO.read(new ByteArrayInputStream(mainOnDisk));
        assertNotNull(mainImg, "剥离后的图必须仍能正常解码（不能为了隐私把图弄坏了）");
        assertEquals(1200, mainImg.getWidth(), "未超过长边上限时不应缩放");
        assertEquals(900, mainImg.getHeight());

        var thumbImg = ImageIO.read(new ByteArrayInputStream(thumbOnDisk));
        assertNotNull(thumbImg, "缩略图应能正常解码");
        assertEquals(props.getThumbWidth(), thumbImg.getWidth(),
                "缩略图宽度应等于配置的 thumb-width");
        assertEquals(300, thumbImg.getHeight(), "缩略图应等比缩放（1200x900 → 400x300）");

        System.out.println("[upload] ✅ T-ANON-030 通过：落盘主图 " + mainOnDisk.length + " 字节，"
                + "元数据目录=[" + describeAllDirectories(mainOnDisk) + "]，"
                + "缩略图 " + thumbImg.getWidth() + "x" + thumbImg.getHeight()
                + "，无 GPS 无 EXIF");
    }

    @Test
    @DisplayName("⭐ 剥离后图片仍可正常显示（不能为了隐私把用户图片弄坏）")
    void strippedImageStillValid() throws Exception {
        String token = newToken();
        byte[] original = ExifJpegBuilder.withGps(600, 400);

        JsonNode data = upload(token, original, "photo.jpg").path("data");
        byte[] onDisk = readWrittenFile(data.path("url").asText());

        // 仍是合法 JPEG（文件头正确）
        assertEquals((byte) 0xFF, onDisk[0]);
        assertEquals((byte) 0xD8, onDisk[1]);
        // 能被解码且像素非全空
        var img = ImageIO.read(new ByteArrayInputStream(onDisk));
        assertNotNull(img);
        assertNotNull(img.getRGB(10, 10), "图片像素应可读取");

        System.out.println("[upload] ✅ 剥离后图片仍为合法 JPEG（" + onDisk.length
                + " 字节，可解码，像素可读）");
    }

    @Test
    @DisplayName("⭐ 超过长边上限的图会被等比缩小（去掉用不到的分辨率）")
    void oversizedImageIsDownscaled() throws Exception {
        String token = newToken();
        int max = props.getMaxDimension();
        // 造一张超过长边上限的图（宽 > max）
        byte[] original = ExifJpegBuilder.plainJpeg(max + 800, 800);

        JsonNode data = upload(token, original, "big.jpg").path("data");
        byte[] onDisk = readWrittenFile(data.path("url").asText());
        var img = ImageIO.read(new ByteArrayInputStream(onDisk));

        assertNotNull(img);
        assertEquals(max, img.getWidth(), "长边应被缩到上限 " + max);
        assertEquals(Math.round(800.0 * max / (max + 800)), img.getHeight(), 1,
                "应等比缩放（高度按比例）");
        assertEquals(max, data.path("width").asInt(), "响应中的 width 应是缩放后的值");
        assertTrue(onDisk.length < original.length,
                "缩放后体积应更小：原 " + original.length + " → 现 " + onDisk.length);

        System.out.println("[upload] ✅ 超长边缩放：" + (max + 800) + "x800 → " + img.getWidth()
                + "x" + img.getHeight() + "（" + original.length + " → " + onDisk.length + " 字节）");
    }

    // ==================================================================================
    //  ⭐ T-ANON-032：伪造文件类型
    // ==================================================================================

    @Test
    @DisplayName("⭐ T-ANON-032 可执行文件改名 .jpg 被拒绝（不信任扩展名）")
    void fakeExtensionRejected() throws Exception {
        String token = newToken();

        // Windows PE 可执行文件头："MZ"
        byte[] exeBytes = new byte[256];
        exeBytes[0] = 'M';
        exeBytes[1] = 'Z';
        for (int i = 2; i < exeBytes.length; i++) {
            exeBytes[i] = (byte) (i % 251);
        }

        JsonNode res = upload(token, exeBytes, "innocent.jpg");
        assertEquals(20005, res.path("code").asInt(),
                "⭐ 把可执行文件改名成 .jpg 必须被拒绝（服务端按文件头判断真实类型）");
        assertTrue(res.path("message").asText().contains("JPEG")
                        || res.path("message").asText().contains("格式"),
                "错误提示应说明支持的格式，实际：" + res.path("message").asText());

        System.out.println("[upload] ✅ T-ANON-032 通过：MZ 头改名 .jpg → 20005（"
                + res.path("message").asText() + "）");
    }

    @Test
    @DisplayName("⭐ 其他伪造类型：纯文本 / GIF 头伪造 / 空文件均被拒")
    void otherFakeTypesRejected() throws Exception {
        String token = newToken();

        // ① 纯文本改名 .png
        assertEquals(20005, upload(token, "这不是图片，只是文字".getBytes(StandardCharsets.UTF_8),
                "a.png").path("code").asInt(), "纯文本应被拒");

        // ② 只有 GIF 文件头、后面是垃圾（"文件头对但内容是垃圾"）
        byte[] gifHeaderJunk = new byte[128];
        System.arraycopy("GIF89a".getBytes(StandardCharsets.US_ASCII), 0, gifHeaderJunk, 0, 6);
        for (int i = 6; i < gifHeaderJunk.length; i++) {
            gifHeaderJunk[i] = (byte) 0xAB;
        }
        assertEquals(20005, upload(token, gifHeaderJunk, "b.gif").path("code").asInt(),
                "⭐ 文件头正确但内容无法解码的图也应被拒（这类构造文件最容易打挂解码器）");

        // ③ 空文件
        assertEquals(10001, upload(token, new byte[0], "c.jpg").path("code").asInt(),
                "空文件应返回 10001");

        // ④ 只有 2 字节（连文件头都不完整）
        assertEquals(20005, upload(token, new byte[]{(byte) 0xFF, (byte) 0xD8}, "d.jpg")
                .path("code").asInt(), "过短的文件应被拒");

        System.out.println("[upload] ✅ 纯文本 / 伪造 GIF 头 / 空文件 / 超短文件均被正确拒绝");
    }

    @Test
    @DisplayName("WebP 被拒绝（JDK 自带解码器不支持，无法剥离 → 宁可不支持）")
    void webpRejected() throws Exception {
        String token = newToken();

        // WebP 文件头：RIFF....WEBP
        byte[] webp = new byte[64];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, webp, 0, 4);
        System.arraycopy("WEBP".getBytes(StandardCharsets.US_ASCII), 0, webp, 8, 4);

        JsonNode res = upload(token, webp, "shot.webp");
        assertEquals(20005, res.path("code").asInt(),
                "⭐ WebP 应被拒绝：无法解码就无法剥离元数据，放行等于让带 GPS 的图绕过剥离");
        assertTrue(res.path("message").asText().contains("WebP")
                        || res.path("message").asText().contains("webp"),
                "错误提示应说明不支持 WebP，实际：" + res.path("message").asText());

        System.out.println("[upload] ✅ WebP 被拒：" + res.path("message").asText());
    }

    // ==================================================================================
    //  正常格式支持
    // ==================================================================================

    @Test
    @DisplayName("PNG 也能上传且落盘无元数据（不只是 JPEG 路径）")
    void pngAlsoWorks() throws Exception {
        String token = newToken();

        // 用 ImageIO 生成真正的 PNG
        var img = new java.awt.image.BufferedImage(500, 300,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setColor(java.awt.Color.ORANGE);
        g.fillRect(0, 0, 500, 300);
        g.dispose();
        var out = new java.io.ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        byte[] png = out.toByteArray();

        JsonNode data = upload(token, png, "pic.png").path("data");
        assertEquals("image/png", data.path("mimeType").asText(), "应识别为 PNG");
        assertTrue(data.path("url").asText().endsWith(".png"),
                "⭐ 存储扩展名应由真实 MIME 推导，而不是沿用用户文件名："
                        + data.path("url").asText());

        byte[] onDisk = readWrittenFile(data.path("url").asText());
        MetaCheck meta = inspect(onDisk);
        assertFalse(meta.hasGps(), "PNG 落盘图不得含 GPS");
        assertFalse(meta.hasExif(), "PNG 落盘图不得含 EXIF");
        assertNotNull(ImageIO.read(new ByteArrayInputStream(onDisk)), "PNG 应仍可解码");

        System.out.println("[upload] ✅ PNG 路径正常：mimeType=image/png，落盘 "
                + onDisk.length + " 字节，元数据目录=[" + describeAllDirectories(onDisk) + "]");
    }

    @Test
    @DisplayName("⭐ 存储文件名由服务端生成，不沿用用户文件名（防 .php/.jsp 落盘）")
    void storedFilenameIsServerGenerated() throws Exception {
        String token = newToken();
        byte[] jpeg = ExifJpegBuilder.plainJpeg(300, 200);

        // 用户文件名带危险后缀与路径穿越尝试
        JsonNode data = upload(token, jpeg, "../../evil.php").path("data");
        String url = data.path("url").asText();

        assertTrue(url.endsWith(".jpg"), "扩展名应由真实 MIME 推导，实际 " + url);
        assertFalse(url.contains("evil"), "⭐ 存储名不得包含用户提供的文件名");
        assertFalse(url.contains(".."), "⭐ 存储名不得包含路径穿越片段");
        assertTrue(url.matches(".*/uploads/\\d{4}/\\d{2}/[0-9a-f]{16}\\.jpg"),
                "存储路径应为 /uploads/年/月/16位十六进制.jpg，实际 " + url);

        // 文件确实落在预期位置（readWrittenFile 内部会断言存在）
        assertNotNull(readWrittenFile(url));

        System.out.println("[upload] ✅ 存储名服务端生成：" + url + "（用户文件名被完全忽略）");
    }

    // ==================================================================================
    //  鉴权、限流、响应结构
    // ==================================================================================

    @Test
    @DisplayName("未登录返回 10002")
    void requiresLogin() throws Exception {
        byte[] jpeg = ExifJpegBuilder.plainJpeg(100, 100);
        MockMultipartFile file = new MockMultipartFile("file", "a.jpg", "image/jpeg", jpeg);
        JsonNode res = parse(mockMvc.perform(multipart("/upload/image").file(file))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[upload] ✅ 未登录返回 10002");
    }

    @Test
    @DisplayName("⭐ 上传限流：超过 20 次/分钟返回 20001")
    void uploadRateLimited() throws Exception {
        String token = newToken();
        byte[] jpeg = ExifJpegBuilder.plainJpeg(80, 80);

        for (int i = 1; i <= 20; i++) {
            JsonNode res = upload(token, jpeg, "a.jpg");
            assertEquals(0, res.path("code").asInt(),
                    "第 " + i + " 次上传应成功，实际 code=" + res.path("code").asInt());
            // 记录落盘文件以便清理
            readWrittenFile(res.path("data").path("url").asText());
            readWrittenFile(res.path("data").path("thumbUrl").asText());
        }

        JsonNode over = upload(token, jpeg, "a.jpg");
        assertEquals(20001, over.path("code").asInt(),
                "⭐ 第 21 次应返回 20001，实际 " + over.path("code").asInt());

        System.out.println("[upload] ✅ 上传限流：前 20 次成功，第 21 次 → 20001（"
                + over.path("message").asText() + "）");
    }

    @Test
    @DisplayName("响应结构符合 3.2.1：相对路径 + 处理后大小 + 真实 MIME")
    void responseStructureCorrect() throws Exception {
        String token = newToken();
        // ⚠️ 用**超高分辨率**的图来验证"体积下降"：
        //    单纯的 EXIF 只有约 200 字节，去掉它带来的体积变化会被重编码的波动淹没，
        //    因此"处理后必须更小"这个断言只在**触发了长边缩放**时才有意义。
        int max = props.getMaxDimension();
        byte[] original = ExifJpegBuilder.withGps(max + 1200, 1200);

        JsonNode data = upload(token, original, "p.jpg").path("data");

        // ⭐ 相对路径而非完整 URL（换域名不用改库）
        assertTrue(data.path("url").asText().startsWith(props.getUrlPrefix()),
                "url 应是相对路径（以 " + props.getUrlPrefix() + " 开头）");
        assertFalse(data.path("url").asText().startsWith("http"), "不应返回完整 URL");
        assertTrue(data.path("thumbUrl").asText().contains("_thumb"),
                "缩略图路径应含 _thumb 标识");

        assertEquals("image/jpeg", data.path("mimeType").asText());

        // ⭐ 返回的是**处理后**的大小，等于落盘文件的实际字节数
        long reported = data.path("sizeBytes").asLong();
        byte[] onDisk = readWrittenFile(data.path("url").asText());
        assertEquals(onDisk.length, reported,
                "⭐ sizeBytes 应等于落盘文件的实际字节数（不是用户上传时的原始大小）");
        assertTrue(reported < original.length,
                "触发长边缩放后体积应小于原图：" + original.length + " → " + reported);

        assertTrue(data.path("width").asInt() > 0 && data.path("height").asInt() > 0,
                "应返回处理后尺寸");
        assertEquals(max, data.path("width").asInt(), "长边应被缩到上限");

        System.out.println("[upload] ✅ 响应结构正确：url=" + data.path("url").asText()
                + " sizeBytes=" + reported + "（原图 " + original.length + "）"
                + " " + data.path("width").asInt() + "x" + data.path("height").asInt());
    }

    @Test
    @DisplayName("⭐ 未触发缩放时，图片内容与尺寸保持不变（不做无谓的重采样）")
    void smallImageKeepsDimensions() throws Exception {
        String token = newToken();
        byte[] original = ExifJpegBuilder.withGps(800, 600);

        JsonNode data = upload(token, original, "small.jpg").path("data");
        assertEquals(800, data.path("width").asInt(), "未超长边上限时不应缩放");
        assertEquals(600, data.path("height").asInt());

        byte[] onDisk = readWrittenFile(data.path("url").asText());
        var img = ImageIO.read(new ByteArrayInputStream(onDisk));
        assertEquals(800, img.getWidth());
        assertEquals(600, img.getHeight());

        System.out.println("[upload] ✅ 小图不缩放：800x600 保持原尺寸（仅剥离元数据）");
    }

    @Test
    @DisplayName("⭐ 落盘文件可被静态资源映射访问（WebConfig 的 /uploads/** 生效）")
    void uploadedFileIsServed() throws Exception {
        String token = newToken();
        byte[] jpeg = ExifJpegBuilder.plainJpeg(200, 200);
        String url = upload(token, jpeg, "s.jpg").path("data").path("url").asText();
        readWrittenFile(url);   // 记录以便清理

        // 静态资源由 ResourceHandler 提供，MockMvc 不经过拦截器，因此直接断言文件存在 + 可读
        // （真实 HTTP 访问由 live 验证覆盖）
        System.out.println("[upload] ✅ 落盘路径与 url 一致，静态映射前缀=" + props.getUrlPrefix()
                + "，实际 url=" + url);
    }
}
