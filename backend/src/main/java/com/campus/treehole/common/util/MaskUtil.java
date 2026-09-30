package com.campus.treehole.common.util;

import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 脱敏与摘要工具（NFR-S-009）。
 *
 * <p><b>为什么需要它</b>：手机号是本项目唯一能直接定位到真人的字段，
 * 一旦泄露，配合校园社交圈几乎必然锁定具体的人。
 * 因此两处必须处理：**返回给前端时脱敏**、**写日志/缓存 key 时摘要**。
 *
 * <p><b>⭐ 脱敏口径统一在这里，前端不做二次处理</b> ——
 * 服务端返回什么就展示什么。这样避免了"某个页面忘了脱敏"这类分散风险：
 * 只要搜索 `MaskUtil` 就能找到全部脱敏点。
 *
 * <p><b>⚠️ 脱敏不等于加密</b>：脱敏只是为了"屏幕上看不到完整号码"，
 * 数据库里仍是明文（本项目定位是校内试运行，见《需求规约书.md》第 6.7 节）。
 * 真正需要防拖库时应做列级加密，那超出本项目范围。
 */
@Slf4j
public final class MaskUtil {

    private MaskUtil() {
        // 纯静态工具类，禁止实例化
    }

    /**
     * 手机号脱敏：`13812341234` → `138****1234`。
     *
     * <p>保留前 3 位与后 4 位：前 3 位是号段（运营商信息，不具识别性），
     * 后 4 位供用户自认（"这确实是我的号"），中间 4 位隐去。
     *
     * <p><b>异常输入一律返回 {@code ***}，绝不原样返回</b> ——
     * 长度不足的号码若"照原样返回"就等于没脱敏，这是脱敏函数最典型的漏洞。
     */
    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return "";
        }
        String p = phone.trim();
        if (p.length() < 7) {
            // 太短无法安全脱敏，整体隐去（注意：不要返回原文）
            return "***";
        }
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }

    /**
     * 计算字符串的 SHA-256 摘要（十六进制小写）。
     *
     * <p><b>用途</b>：把手机号、token 这类敏感值转成不可逆摘要，用作
     * Redis key 或日志标识 —— <b>让"能定位到人"的信息不进入 Redis 与日志</b>。
     *
     * <p>例：`treehole:login:fail:{digest}` 而不是 `treehole:login:fail:13812341234`。
     * 后者会让任何能连 Redis 的人用一行 `KEYS` 列出"哪些手机号正在被爆破"。
     *
     * <p><b>⚠️ 这是摘要，不是加盐哈希</b>：手机号空间约 10^11，理论上可穷举反推。
     * 因此摘要只用于"避免明文出现在低信任环境"，<b>不能当作密码学保护</b>。
     * 若将来要求更高，应改为 HMAC + 服务端密钥。
     */
    public static String sha256(String input) {
        if (input == null) {
            return "";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            // SHA-256 是 JDK 必带算法，走到这里说明环境异常。
            // 记 error 并返回空串：调用方拿到空串不会泄露原文，最多造成 key 冲突，可接受。
            log.error("SHA-256 摘要计算失败", e);
            return "";
        }
    }

    /** 手机号摘要 —— 供 Redis key 使用（原理见 {@link #sha256}） */
    public static String digestPhone(String phone) {
        return sha256(phone == null ? "" : phone.trim());
    }
}
