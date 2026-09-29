package com.campus.treehole.common.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 缓存读写封装 —— <b>⭐ 铁律：Redis 故障必须降级</b>（《开发流程文档.md》5.6）。
 *
 * <p>所有方法都用 try-catch 包住 Redis 调用，异常时 {@code log.warn} 并返回降级值，
 * <b>绝不向上抛异常</b>。这样 Redis 宕机时核心接口（发帖、评论、举报）仍然可用。
 *
 * <p>返回 {@code null} 或 {@code false} 时调用方应理解为"缓存不可用"，走原始 DB 路径。
 *
 * <p><b>答辩可现场演示：停掉 Redis 服务，走一遍发帖 → 审核 → 举报全流程。</b>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CacheUtil {

    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 写入缓存。
     *
     * @param ttl 过期时间；为 null 表示不过期（谨慎使用）
     */
    public void set(String key, Object value, Duration ttl) {
        try {
            if (ttl == null) {
                redisTemplate.opsForValue().set(key, value);
            } else {
                redisTemplate.opsForValue().set(key, value, ttl);
            }
        } catch (Exception e) {
            // 降级：缓存写入失败不影响业务，调用方继续走 DB
            log.warn("[缓存降级] 写入失败 key={}, 原因={}", key, e.getMessage());
        }
    }

    /** 读取缓存；不存在或 Redis 不可用时返回 null */
    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> clazz) {
        try {
            Object v = redisTemplate.opsForValue().get(key);
            return v == null ? null : (T) v;
        } catch (Exception e) {
            log.warn("[缓存降级] 读取失败 key={}, 原因={}", key, e.getMessage());
            return null;
        }
    }

    /** 删除缓存 */
    public void delete(String key) {
        try {
            redisTemplate.delete(key);
        } catch (Exception e) {
            log.warn("[缓存降级] 删除失败 key={}, 原因={}", key, e.getMessage());
        }
    }

    /** 判断 key 是否存在；Redis 不可用时返回 false（视为"不存在"） */
    public boolean hasKey(String key) {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(key));
        } catch (Exception e) {
            log.warn("[缓存降级] 判断存在失败 key={}, 原因={}", key, e.getMessage());
            return false;
        }
    }

    /**
     * 原子自增（用于频率限制计数）。
     *
     * <p>返回自增后的值；Redis 不可用时返回 {@code -1}，
     * <b>调用方见到 -1 应视为"限流不可用"并放行</b>（宁可放过也不误拦，见 5.6 节决策）。
     *
     * @param ttl 首次创建 key 时设置的过期时间
     */
    public long increment(String key, Duration ttl) {
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L && ttl != null) {
                // 第一次创建时设置过期时间，避免 key 永久残留
                redisTemplate.expire(key, ttl);
            }
            return count == null ? -1L : count;
        } catch (Exception e) {
            log.warn("[缓存降级] 自增失败 key={}, 原因={}", key, e.getMessage());
            return -1L;
        }
    }

    /**
     * 设置过期时间（秒）。
     *
     * @return 是否设置成功
     */
    public boolean expire(String key, long timeout, TimeUnit unit) {
        try {
            return Boolean.TRUE.equals(redisTemplate.expire(key, timeout, unit));
        } catch (Exception e) {
            log.warn("[缓存降级] 设置过期失败 key={}, 原因={}", key, e.getMessage());
            return false;
        }
    }
}
