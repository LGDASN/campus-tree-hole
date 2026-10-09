package com.campus.treehole.support;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自检：{@link ExifJpegBuilder} 造出来的图**确实带 GPS 与设备信息**。
 *
 * <p><b>⭐ 为什么必须先测构造器本身</b>：{@code T-ANON-030} 的验收标准是
 * "上传含 GPS 的图片，下载后 EXIF 全部为空"。
 * 若构造器造出来的图其实没有 GPS，那么"剥离测试"<b>无论实现对不对都会通过</b> ——
 * 这是典型的<b>假测试</b>，比没有测试更危险，因为它让人以为验证过了。
 *
 * <p>因此先用 {@code metadata-extractor}（与被测实现同一套读取库）反向确认：
 * 造出来的字节流解析后<b>必须能看到 GPS 目录且非空</b>。
 * 只有这一步通过，"剥离"才有意义。
 */
class ExifJpegBuilderTest {

    @Test
    @DisplayName("⭐ 构造器自检：造出的图确实含 GPS 坐标与设备型号")
    void builderActuallyProducesGps() throws Exception {
        byte[] jpeg = ExifJpegBuilder.withGps(200, 150);
        assertNotNull(jpeg);
        assertTrue(jpeg.length > 100, "应产出有效的 JPEG 字节");

        Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg));

        // ---- ① GPS 目录必须存在且非空 ----
        var gpsDirs = meta.getDirectoriesOfType(GpsDirectory.class);
        assertFalse(gpsDirs.isEmpty(), "⭐ 构造器应产出 GPS 目录（否则剥离测试是假测试）");
        GpsDirectory gps = gpsDirs.iterator().next();
        assertFalse(gps.isEmpty(), "GPS 目录不应为空");
        assertTrue(gps.getTagCount() >= 4, "GPS 目录应至少有 4 个标签，实际 " + gps.getTagCount());

        // ⭐ getGeoLocation() 是"能直接定位"的证明 —— 有经纬度就意味着能在地图上标出楼栋
        var geo = gps.getGeoLocation();
        assertNotNull(geo, "⭐ 应能解析出经纬度（这是最致命的一类元数据）");
        assertEquals(32.0 + 3.0 / 60 + 30.0 / 3600, geo.getLatitude(), 0.001,
                "纬度应接近构造时写入的 32°3'30\"");
        assertEquals(118.0 + 47.0 / 60 + 15.0 / 3600, geo.getLongitude(), 0.001,
                "经度应接近构造时写入的 118°47'15\"");

        // ---- ② 设备信息也必须存在 ----
        var ifd0 = meta.getDirectoriesOfType(ExifIFD0Directory.class);
        assertFalse(ifd0.isEmpty(), "应产出 IFD0 目录");
        String make = ifd0.iterator().next().getString(ExifIFD0Directory.TAG_MAKE);
        assertEquals("TestPhone", make, "应能读出设备厂商");

        // ---- ③ 拍摄时间 ----
        var subIfd = meta.getDirectoriesOfType(ExifSubIFDDirectory.class);
        assertFalse(subIfd.isEmpty(), "应产出 Exif SubIFD");
        assertTrue(subIfd.iterator().next().containsTag(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL),
                "应能读出拍摄时间");

        System.out.println("[exifBuilder] ✅ 构造器自检通过：含 GPS(" + geo.getLatitude() + ", "
                + geo.getLongitude() + ")、设备型号 " + make + "、拍摄时间；共 "
                + gps.getTagCount() + " 个 GPS 标签，" + jpeg.length + " 字节");
    }

    @Test
    @DisplayName("对照组：不带 EXIF 的普通 JPEG 解析后无 GPS 目录")
    void plainJpegHasNoGps() throws Exception {
        byte[] jpeg = ExifJpegBuilder.plainJpeg(200, 150);

        Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg));
        var gpsDirs = meta.getDirectoriesOfType(GpsDirectory.class);
        boolean hasGps = gpsDirs.stream().anyMatch(d -> !d.isEmpty());
        assertFalse(hasGps, "普通 JPEG 不应含 GPS —— 它用作对照组");

        System.out.println("[exifBuilder] ✅ 对照组：普通 JPEG 无 GPS 目录（"
                + jpeg.length + " 字节）");
    }

    @Test
    @DisplayName("构造器产出的图能被 ImageIO 正常解码（是合法 JPEG，不是畸形文件）")
    void builderProducesDecodableJpeg() throws Exception {
        byte[] jpeg = ExifJpegBuilder.withGps(200, 150);
        var img = javax.imageio.ImageIO.read(new ByteArrayInputStream(jpeg));
        assertNotNull(img, "构造的图应能被 ImageIO 解码");
        assertEquals(200, img.getWidth());
        assertEquals(150, img.getHeight());

        System.out.println("[exifBuilder] ✅ 构造的图可被 ImageIO 解码：200x150");
    }
}
