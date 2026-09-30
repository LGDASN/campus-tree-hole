package com.campus.treehole.security;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.util.MaskUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Date;

/**
 * JWT 工具 —— token 的签发、解析、校验，以及退出登录的黑名单。
 *
 * <p>约定（《接口文档.md》1.1、1.5 节）：
 * <ul>
 *   <li>请求头 {@code Authorization: Bearer <token>}</li>
 *   <li>有效期 <b>7 天</b></li>
 *   <li>载荷携带 userId / role / school（放进 school 是为了免去发帖时再查库取学校）</li>
 * </ul>
 *
 * <p><b>⚠️ jjwt 0.12.x 的 API 与网上大量 0.9.x 教程完全不同</b>，最容易踩的两个坑：
 * <table border="1">
 *   <caption>新旧 API 对照</caption>
 *   <tr><th>动作</th><th>0.9.x 老写法（已废弃）</th><th>0.12.6 新写法（本项目）</th></tr>
 *   <tr><td>构建密钥</td><td>{@code signWith(SignatureAlgorithm.HS256, secretString)}</td>
 *       <td>{@code signWith(secretKey)} —— 算法由密钥长度自动推断</td></tr>
 *   <tr><td>解析校验</td><td>{@code parser().setSigningKey(k).parseClaimsJws(t)}</td>
 *       <td>{@code parser().verifyWith(key).build().parseSignedClaims(t)}</td></tr>
 *   <tr><td>取载荷</td><td>{@code getBody()}</td><td>{@code getPayload()}</td></tr>
 * </table>
 *
 * <p><b>喂 AI 生成 JWT 代码时必须附上版本号 0.12.6</b>（《开发组件清单.md》2.1），
 * 否则它很可能按老 API 生成，编译不过。
 */
@Slf4j
@Component
public class JwtUtil {

    /** 载荷 key：用户 ID */
    private static final String CLAIM_USER_ID = "userId";
    /** 载荷 key：角色 */
    private static final String CLAIM_ROLE = "role";
    /** 载荷 key：学校 */
    private static final String CLAIM_SCHOOL = "school";

    /** token 前缀（《接口文档.md》1.5：Authorization: Bearer <token>） */
    public static final String TOKEN_PREFIX = "Bearer ";

    private final SecretKey secretKey;
    private final long expireMillis;
    private final CacheUtil cacheUtil;

    public JwtUtil(@Value("${treehole.jwt.secret:}") String secret,
                   @Value("${treehole.jwt.expire-days:7}") long expireDays,
                   CacheUtil cacheUtil) {
        if (secret == null || secret.isBlank()) {
            // 快速失败：宁可启动报错，也不要"能启动但签发的 token 谁都能伪造"
            throw new IllegalStateException(
                    "JWT 密钥未配置。请在 application-dev.yml 的 treehole.jwt.secret 填写，"
                            + "或用环境变量 TREEHOLE_JWT_SECRET 指定（正式环境必须用环境变量）。");
        }
        // HS256 要求密钥至少 256 bit（32 字节）。配置的字符串不足 32 字节时用 SHA-256 派生，
        // 保证任何长度的配置值都能安全使用，而不是直接抛 WeakKeyException。
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            keyBytes = sha256(keyBytes);
            log.info("JWT 密钥长度不足 32 字节，已用 SHA-256 派生出合规密钥");
        }
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expireMillis = Duration.ofDays(expireDays).toMillis();
        this.cacheUtil = cacheUtil;
    }

    // ==================================================================================
    //  签发
    // ==================================================================================

    /**
     * 签发 token。
     *
     * @param userId 用户 ID
     * @param role   角色（user / auditor / admin）
     * @param school 所属学校
     * @return token 字符串（不含 "Bearer " 前缀）
     */
    public String generate(Long userId, String role, String school) {
        Date now = new Date();
        Date expire = new Date(now.getTime() + expireMillis);
        return Jwts.builder()
                // ⭐ jti（JWT ID）：保证"每次登录签发的 token 都不同"。
                //
                // 为什么必须加：JWT 的 iat 只精确到**秒**，而本方法的其余声明
                //（userId/role/school）在同一秒内完全相同 —— 于是同一秒的两次登录
                // 会产生**逐字节相同**的 token（已实测确认）。
                // 后果：一个用户在两台设备上同一秒登录，拿到同一个 token；
                // 退出其中一台会把另一台也踢下线，与"退出只影响当前 token"的承诺矛盾。
                //
                // 用 UUID 而非序号：无需落库、无需协调、天然唯一。
                // 注意 jti 只是"标识"，黑名单仍是按整个 token 的摘要判定，两者不冲突。
                .id(java.util.UUID.randomUUID().toString())
                .subject(String.valueOf(userId))
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_ROLE, role)
                .claim(CLAIM_SCHOOL, school)
                .issuedAt(now)
                .expiration(expire)
                .signWith(secretKey)          // 0.12.x：算法由密钥自动推断，不传 SignatureAlgorithm
                .compact();
    }

    // ==================================================================================
    //  解析与校验
    // ==================================================================================

    /**
     * 解析 token 并返回登录用户上下文。
     *
     * <p>校验三件事：签名有效、未过期、未在退出登录的黑名单中。
     *
     * @return 解析成功返回 {@link CurrentUser}；任何原因失败返回 {@code null}
     *         （由调用方决定是否拦截，见 {@link JwtAuthFilter}）
     */
    public CurrentUser parse(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(secretKey)     // 0.12.x：verifyWith 取代老版 setSigningKey
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();             // 0.12.x：getPayload 取代老版 getBody

            // 退出登录后 token 进黑名单，未过期也不作数
            if (isBlacklisted(token)) {
                log.debug("token 已在黑名单中（已退出登录）");
                return null;
            }

            Long userId = claims.get(CLAIM_USER_ID, Number.class) == null
                    ? null : claims.get(CLAIM_USER_ID, Number.class).longValue();
            String role = claims.get(CLAIM_ROLE, String.class);
            String school = claims.get(CLAIM_SCHOOL, String.class);
            if (userId == null || role == null) {
                log.debug("token 载荷缺少 userId 或 role");
                return null;
            }
            return new CurrentUser(userId, role, school);
        } catch (JwtException | IllegalArgumentException e) {
            // 过期、签名不符、格式错误都走这里。只记 debug：这是正常业务情况（token 过期很常见），
            // 记 warn/error 会把日志刷满。
            log.debug("token 解析失败：{}", e.getMessage());
            return null;
        }
    }

    // ==================================================================================
    //  退出登录：黑名单
    // ==================================================================================

    /**
     * 将 token 加入黑名单（退出登录时调用）。
     *
     * <p><b>为什么 JWT 需要服务端黑名单</b>：JWT 是无状态的，签发后无法撤销。
     * 若退出登录只清前端 localStorage，被截获的 token 在 7 天内仍然可用。
     * 因此在 Redis 里存一份"已作废 token 摘要"，TTL 设为 token 的剩余有效期 ——
     * 过期后自动清理，不会无限增长。
     *
     * <p><b>Redis 不可用时降级</b>：{@link CacheUtil} 内部已 try-catch，
     * 此时退出登录只清前端，不报错（《开发流程文档.md》5.6 节：退出功能不可因缓存故障而失败）。
     */
    public void invalidate(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        long remainMillis = getRemainMillis(token);
        if (remainMillis <= 0) {
            return;                          // 已过期，无需拉黑
        }
        cacheUtil.set(CacheKeys.tokenBlacklist(digest(token)), "1", Duration.ofMillis(remainMillis));
    }

    /** token 是否已在黑名单中；Redis 不可用时返回 false（降级为"未拉黑"） */
    private boolean isBlacklisted(String token) {
        return cacheUtil.hasKey(CacheKeys.tokenBlacklist(digest(token)));
    }

    // ==================================================================================
    //  工具方法
    // ==================================================================================

    /** 从 {@code Authorization} 请求头中剥离 "Bearer " 前缀，得到裸 token */
    public static String stripPrefix(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return null;
        }
        if (authorizationHeader.startsWith(TOKEN_PREFIX)) {
            return authorizationHeader.substring(TOKEN_PREFIX.length()).trim();
        }
        // 宽容处理：有些客户端不带 Bearer 前缀，直接给裸 token
        return authorizationHeader.trim();
    }

    /** token 剩余有效毫秒数；解析失败返回 0 */
    private long getRemainMillis(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(secretKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Date expiration = claims.getExpiration();
            return expiration == null ? 0 : expiration.getTime() - System.currentTimeMillis();
        } catch (JwtException | IllegalArgumentException e) {
            return 0;
        }
    }

    /**
     * 计算 token 摘要，用作黑名单的 Redis key。
     *
     * <p><b>为什么存摘要而不是原文</b>：Redis 里的 key 可能被运维或调试工具看到，
     * 存原文等于把可用 token 放在数据库里。SHA-256 摘要不可逆，泄露也无法用于伪造。
     *
     * <p>实现复用 {@link MaskUtil#sha256}，与手机号摘要同一套做法
     * （"敏感值不进 Redis 明文"这条规则的统一落点）。
     */
    private static String digest(String token) {
        return MaskUtil.sha256(token);
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "密钥派生失败");
        }
    }
}
