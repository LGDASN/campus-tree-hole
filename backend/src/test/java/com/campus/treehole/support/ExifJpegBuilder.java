package com.campus.treehole.support;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * 测试用：构造**带 EXIF（含 GPS）的 JPEG**。
 *
 * <p><b>⭐ 为什么需要手工构造，而不是"随便生成一张图"</b>：
 * {@code T-ANON-030} 的验收标准是"上传含 GPS 的图片，下载后 EXIF 全部为空"。
 * 若测试图本身就不带 GPS，这个测试<b>无论实现对不对都会通过</b> ——
 * 那是典型的"假测试"，比没有测试更危险（它让人以为验证过了）。
 *
 * <p>{@code metadata-extractor} 只能读不能写，{@code ImageIO} 也没有 EXIF 写入 API，
 * 因此这里手工组装 JPEG 的 APP1(EXIF) 段。这也是"证明我们真的理解 EXIF 结构"的方式。
 *
 * <p><b>JPEG 段结构</b>：
 * <pre>
 *   FF D8                     SOI（图像开始）
 *   FF E1 &lt;len&gt; "Exif\0\0"     APP1 段（EXIF 数据）
 *     &lt;TIFF 头 + IFD 结构&gt;
 *   FF DB ...                 DQT
 *   ...                       其余 JPEG 段
 *   FF D9                     EOI（图像结束）
 * </pre>
 *
 * <p><b>TIFF/IFD 结构</b>（EXIF 的内核，字节序由 TIFF 头前两字节决定）：
 * <pre>
 *   "II" 2A 00 &lt;IFD0 偏移=8&gt;   TIFF 头（小端）
 *   IFD0: &lt;条目数&gt; &lt;条目…&gt; &lt;下一个 IFD 偏移&gt;
 *   ExifIFD / GPS IFD 通过 Tag 指针引用
 * </pre>
 *
 * <p><b>⚠️ 本类只用于测试</b>，不要放进 {@code src/main}。
 */
public final class ExifJpegBuilder {

    private ExifJpegBuilder() {
    }

    /** JPEG SOI */
    private static final byte[] SOI = {(byte) 0xFF, (byte) 0xD8};
    /** JPEG APP1 标记 */
    private static final byte[] APP1 = {(byte) 0xFF, (byte) 0xE1};
    /** EXIF 标识串（含结尾的两个 0 字节） */
    private static final byte[] EXIF_HEADER = {'E', 'x', 'i', 'f', 0, 0};

    // --- TIFF 数据类型 ---
    private static final int TYPE_ASCII = 2;
    private static final int TYPE_SHORT = 3;
    private static final int TYPE_RATIONAL = 5;

    // --- IFD0 标签 ---
    private static final int TAG_MAKE = 0x010F;
    private static final int TAG_MODEL = 0x0110;
    private static final int TAG_EXIF_IFD_POINTER = 0x8769;
    private static final int TAG_GPS_IFD_POINTER = 0x8825;

    // --- Exif SubIFD 标签 ---
    private static final int TAG_DATETIME_ORIGINAL = 0x9003;

    // --- GPS IFD 标签 ---
    private static final int TAG_GPS_LAT_REF = 0x0001;
    private static final int TAG_GPS_LAT = 0x0002;
    private static final int TAG_GPS_LON_REF = 0x0003;
    private static final int TAG_GPS_LON = 0x0004;

    /**
     * 构造一张带完整 EXIF（设备信息 + GPS 坐标 + 拍摄时间）的 JPEG。
     *
     * @param width  图像宽度
     * @param height 图像高度
     * @return JPEG 字节（含 APP1/EXIF 段）
     */
    public static byte[] withGps(int width, int height) throws Exception {
        byte[] jpeg = plainJpeg(width, height);
        byte[] exifSegment = buildExifApp1Segment();
        return insertApp1(jpeg, exifSegment);
    }

    /** 构造一张**不带任何元数据**的普通 JPEG（用于对照组） */
    public static byte[] plainJpeg(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        // 画点内容，避免全黑图被某些解码器特殊处理
        g.setColor(new Color(120, 160, 200));
        g.fillRect(0, 0, width, height);
        g.setColor(new Color(230, 90, 60));
        g.fillOval(width / 4, height / 4, width / 2, height / 2);
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    /** 把 APP1 段插到 SOI 之后（这是 EXIF 在 JPEG 中的标准位置） */
    private static byte[] insertApp1(byte[] jpeg, byte[] app1Segment) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + app1Segment.length);
        out.write(SOI, 0, SOI.length);
        out.write(app1Segment, 0, app1Segment.length);
        out.write(jpeg, SOI.length, jpeg.length - SOI.length);
        return out.toByteArray();
    }

    /**
     * 组装完整的 APP1 段：{@code FF E1 <长度> "Exif\0\0" <TIFF 数据>}。
     */
    private static byte[] buildExifApp1Segment() {
        byte[] tiff = buildTiff();
        int segmentLength = 2 + EXIF_HEADER.length + tiff.length;   // 长度字段自身算 2 字节

        ByteBuffer buf = ByteBuffer.allocate(2 + segmentLength).order(ByteOrder.BIG_ENDIAN);
        buf.put(APP1);
        // APP1 的长度字段是**大端**（JPEG 段长度与 TIFF 字节序无关）
        buf.putShort((short) segmentLength);
        buf.put(EXIF_HEADER);
        buf.put(tiff);
        return buf.array();
    }

    /**
     * 组装 TIFF 数据块（IFD0 + Exif SubIFD + GPS IFD）。
     *
     * <p><b>偏移计算规则</b>：IFD 中的值偏移量一律**相对于 TIFF 头起点**（即 "II" 的位置），
     * 这是 EXIF 规范中最容易算错的地方。本方法用"先排布局、再回填偏移"的方式规避。
     */
    private static byte[] buildTiff() {
        // ---- 各处 ASCII 值 ----
        byte[] make = asciiZ("TestPhone");           // 设备厂商
        byte[] model = asciiZ("X100-GPS");           // 设备型号
        byte[] dateTime = asciiZ("2026:11:20 10:30:00");

        // ---- 布局（全部 4 字节对齐，便于偏移计算）----
        final int TIFF_HEADER = 8;

        final int IFD0_OFFSET = TIFF_HEADER;
        final int IFD0_ENTRIES = 4;
        final int IFD0_SIZE = 2 + IFD0_ENTRIES * 12 + 4;

        final int EXIF_IFD_OFFSET = IFD0_OFFSET + IFD0_SIZE;
        final int EXIF_ENTRIES = 1;
        final int EXIF_IFD_SIZE = 2 + EXIF_ENTRIES * 12 + 4;

        final int GPS_IFD_OFFSET = EXIF_IFD_OFFSET + EXIF_IFD_SIZE;
        final int GPS_ENTRIES = 4;
        final int GPS_IFD_SIZE = 2 + GPS_ENTRIES * 12 + 4;

        // 值区（IFD 之后紧跟所有超长值）
        int cursor = GPS_IFD_OFFSET + GPS_IFD_SIZE;
        cursor = align4(cursor);
        final int MAKE_OFFSET = cursor;   cursor += align4(make.length);
        final int MODEL_OFFSET = cursor;  cursor += align4(model.length);
        final int DATE_OFFSET = cursor;   cursor += align4(dateTime.length);
        final int GPS_LAT_OFFSET = cursor; cursor += 24;   // 3 个 RATIONAL
        final int GPS_LON_OFFSET = cursor; cursor += 24;

        ByteBuffer buf = ByteBuffer.allocate(cursor).order(ByteOrder.LITTLE_ENDIAN);

        // ---- TIFF 头（小端 "II"，42，IFD0 偏移）----
        buf.put((byte) 'I').put((byte) 'I');
        buf.putShort((short) 42);
        buf.putInt(IFD0_OFFSET);

        // ---- IFD0 ----
        buf.putShort((short) IFD0_ENTRIES);
        putEntry(buf, TAG_MAKE, TYPE_ASCII, make.length, MAKE_OFFSET);
        putEntry(buf, TAG_MODEL, TYPE_ASCII, model.length, MODEL_OFFSET);
        putEntry(buf, TAG_EXIF_IFD_POINTER, TYPE_SHORT == 0 ? 4 : 4, 1, EXIF_IFD_OFFSET);  // LONG 指针
        putEntry(buf, TAG_GPS_IFD_POINTER, 4, 1, GPS_IFD_OFFSET);
        buf.putInt(0);   // 无下一个 IFD

        // ---- Exif SubIFD（拍摄时间）----
        buf.putShort((short) EXIF_ENTRIES);
        putEntry(buf, TAG_DATETIME_ORIGINAL, TYPE_ASCII, dateTime.length, DATE_OFFSET);
        buf.putInt(0);

        // ---- GPS IFD ----
        buf.putShort((short) GPS_ENTRIES);
        // 纬度：北纬 32°3'30"（南京附近，示意）
        putEntryAsciiInline(buf, TAG_GPS_LAT_REF, "N");
        putEntry(buf, TAG_GPS_LAT, TYPE_RATIONAL, 3, GPS_LAT_OFFSET);
        putEntryAsciiInline(buf, TAG_GPS_LON_REF, "E");
        putEntry(buf, TAG_GPS_LON, TYPE_RATIONAL, 3, GPS_LON_OFFSET);
        buf.putInt(0);

        // ---- 值区 ----
        padTo(buf, MAKE_OFFSET);  buf.put(make);
        padTo(buf, MODEL_OFFSET); buf.put(model);
        padTo(buf, DATE_OFFSET);  buf.put(dateTime);

        padTo(buf, GPS_LAT_OFFSET);
        putRational(buf, 32, 1);    // 度
        putRational(buf, 3, 1);     // 分
        putRational(buf, 30, 1);    // 秒

        padTo(buf, GPS_LON_OFFSET);
        putRational(buf, 118, 1);
        putRational(buf, 47, 1);
        putRational(buf, 15, 1);

        return buf.array();
    }

    /**
     * 写入一个 IFD 条目（12 字节）。
     *
     * <p><b>⚠️ EXIF 的关键细节</b>：值长度 ≤4 字节时**直接内联在条目里**，
     * &gt;4 字节才用偏移量指向值区。写错这一点会导致解析器读到位偏移，元数据全乱。
     */
    private static void putEntry(ByteBuffer buf, int tag, int type, int count, int valueOrOffset) {
        buf.putShort((short) tag);
        buf.putShort((short) type);
        buf.putInt(count);
        // 本构造器里所有条目要么是 4 字节以内的内联值，要么是偏移量（也是 4 字节）
        buf.putInt(valueOrOffset);
    }

    /** ASCII 且长度 ≤4 的条目（如 "N"），内联存放 */
    private static void putEntryAsciiInline(ByteBuffer buf, int tag, String value) {
        buf.putShort((short) tag);
        buf.putShort((short) TYPE_ASCII);
        buf.putInt(value.length() + 1);              // 含结尾 \0
        byte[] bytes = asciiZ(value);
        buf.put(bytes);
        for (int i = bytes.length; i < 4; i++) {
            buf.put((byte) 0);                        // 补齐到 4 字节
        }
    }

    /** RATIONAL = 两个 LONG（分子、分母），每个 4 字节 */
    private static void putRational(ByteBuffer buf, int numerator, int denominator) {
        buf.putInt(numerator);
        buf.putInt(denominator);
    }

    /** 写入 ASCII 字符串并补 1 个 \0（EXIF 的 ASCII 类型要求以 NUL 结尾） */
    private static byte[] asciiZ(String s) {
        byte[] raw = s.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[raw.length + 1];
        System.arraycopy(raw, 0, out, 0, raw.length);
        out[raw.length] = 0;
        return out;
    }

    private static int align4(int v) {
        return (v + 3) & ~3;
    }

    /** 用 0 填充到指定偏移 */
    private static void padTo(ByteBuffer buf, int offset) {
        while (buf.position() < offset) {
            buf.put((byte) 0);
        }
    }
}
