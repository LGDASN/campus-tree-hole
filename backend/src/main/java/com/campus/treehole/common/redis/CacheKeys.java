package com.campus.treehole.common.redis;

/**
 * 缓存 key 常量 —— 统一命名，防散落各处。
 *
 * <p><b>本项目 Redis 只有三项用途</b>（《开发组件清单.md》1.1），全部都可降级：
 * <ol>
 *   <li>频率限制计数（发帖/评论/举报/搜索）</li>
 *   <li>敏感词库版本号（用于 60 秒热更新比对）</li>
 *   <li>token 黑名单（退出登录后作废未过期的 token）</li>
 * </ol>
 *
 * <p><b>⚠️ 禁止缓存 {@code anonymous_identity → user_id} 的映射</b>（E-05 隐私工程要求）：
 * 那会把匿名隔离的关键关联写进缓存，一旦缓存被读取或泄露，分层防护就失效了。
 * 只允许缓存 {@code post_id → display_name} 这类不涉及真实身份的数据。
 */
public final class CacheKeys {

    private CacheKeys() {
    }

    // ==================== 频率限制 ====================

    /** 发帖限流：treehole:rate:post:{userId}，值为次数，TTL 1 小时 */
    public static String ratePost(Long userId) {
        return "treehole:rate:post:" + userId;
    }

    /** 评论限流：treehole:rate:comment:{userId} */
    public static String rateComment(Long userId) {
        return "treehole:rate:comment:" + userId;
    }

    /** 举报限流：treehole:rate:report:{userId} */
    public static String rateReport(Long userId) {
        return "treehole:rate:report:" + userId;
    }

    /** 搜索限流：treehole:rate:search:{userId}，未登录用 IP 维度 */
    public static String rateSearch(String identity) {
        return "treehole:rate:search:" + identity;
    }

    /** 匿名昵称"换一个"限流：treehole:rate:regenerate:{userId}（防枚举昵称，20 次/分钟） */
    public static String rateRegenerate(Long userId) {
        return "treehole:rate:regenerate:" + userId;
    }

    // ==================== 敏感词热更新 ====================

    /** 敏感词库版本号：treehole:word:version，值为 MAX(updated_at)+COUNT(*) */
    public static final String WORD_VERSION = "treehole:word:version";

    // ==================== token 黑名单 ====================

    /** 已作废 token：treehole:token:blacklist:{tokenDigest}，TTL = token 剩余有效期 */
    public static String tokenBlacklist(String tokenDigest) {
        return "treehole:token:blacklist:" + tokenDigest;
    }

    // ==================== 可选缓存（用于列表加速） ====================

    /** 首页列表缓存：treehole:feed:{school}:{emotionTag}:{cursor} */
    public static String feed(String school, String emotionTag, Long cursor) {
        return "treehole:feed:" + school + ":" + emotionTag + ":" + cursor;
    }
}
