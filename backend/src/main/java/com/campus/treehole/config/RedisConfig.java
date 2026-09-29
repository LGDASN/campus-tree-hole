package com.campus.treehole.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * Redis 配置 —— 统一使用 JSON 序列化。
 *
 * <p><b>为什么必须换掉默认序列化器：</b>Spring Boot 自动配置的 {@code RedisTemplate}
 * 默认用 JDK 序列化，写进 Redis 的是二进制，用 Redis 客户端（或 Redis for VS Code 扩展）
 * 看是一串乱码，完全没法调试。换成 String（key）+ JSON（value）后可以直接肉眼查看。
 *
 * <p>本类的实例会被 {@code CacheUtil} 注入使用，所有调用都做了降级处理。
 */
@Configuration
public class RedisConfig {

    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);

        StringRedisSerializer keySerializer = new StringRedisSerializer();
        GenericJackson2JsonRedisSerializer valueSerializer = new GenericJackson2JsonRedisSerializer();

        // key 与 hashKey 用 String，便于在 Redis 客户端里阅读
        template.setKeySerializer(keySerializer);
        template.setHashKeySerializer(keySerializer);
        // value 与 hashValue 用 JSON
        template.setValueSerializer(valueSerializer);
        template.setHashValueSerializer(valueSerializer);

        template.afterPropertiesSet();
        return template;
    }
}
