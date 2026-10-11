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

    /**
     * 发帖限流（按天）：treehole:rate:post:day:{userId}，TTL 1 天。
     *
     * <p><b>⭐ 为什么需要"小时 + 天"两个窗口</b>：
     * 只有小时限制时，用户可以"每小时发 10 帖"持续刷屏；
     * 只有天限制时，用户能在一分钟内把 30 帖全发完。
     * <b>两个窗口分别覆盖"长期刷屏"与"短时爆发"两种滥用模式。</b>
     */
    public static String ratePostDay(Long userId) {
        return "treehole:rate:post:day:" + userId;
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

    /**
     * 图片上传限流：treehole:rate:upload:{userId}。
     *
     * <p><b>⭐ 按 userId 而不是 IP</b>：校园网出口 IP 是共享的，
     * 按 IP 限流会让"同一栋宿舍楼的同学互相影响"—— 一个人刷图，全楼都传不了。
     * 上传是**人的行为**，不是**网络位置的行为**。
     */
    public static String rateUpload(Long userId) {
        return "treehole:rate:upload:" + userId;
    }

    // ==================== 登录失败锁定（FR-ACC-008） ====================

    /**
     * 登录失败次数：treehole:login:fail:{phoneDigest}，值为累计次数，TTL 10 分钟。
     *
     * <p><b>⭐ 为什么不直接用手机号做 key</b>：Redis 的 key 会被运维、调试工具、
     * 监控系统看到（`KEYS treehole:login:*` 一行就能列出所有正在被爆破的手机号）。
     * 存摘要后，即使 Redis 被读取也拿不到"谁在被爆破"这一信息。
     *
     * <p>TTL 设为 10 分钟，与锁定窗口一致 —— 只要用户 10 分钟内不再失败，
     * 计数自动清零（实现"滑动窗口"式的宽容度，不需要额外清零逻辑）。
     */
    public static String loginFail(String phoneDigest) {
        return "treehole:login:fail:" + phoneDigest;
    }

    /**
     * 账号锁定标记：treehole:login:lock:{phoneDigest}，值为 "1"，TTL 10 分钟。
     *
     * <p>达到失败阈值后写入，登录时先查它。**到期自动解除**（Redis TTL），
     * 不需要定时任务或人工解禁 —— 这是选 Redis 而不是数据库存锁定状态的原因。
     */
    public static String loginLock(String phoneDigest) {
        return "treehole:login:lock:" + phoneDigest;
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
