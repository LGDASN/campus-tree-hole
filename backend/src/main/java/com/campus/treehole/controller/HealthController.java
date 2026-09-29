package com.campus.treehole.controller;

import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查接口 —— 用于验证「服务 + MySQL + Redis + 统一响应 + 接口文档」整条链路是否打通。
 *
 * <p>这是本项目写的第一个接口。等 3.1 认证模块开工后本接口可保留（便于后续排查部署问题）。
 *
 * <p><b>设计要点：健康检查不应该因为某个依赖挂了就整体报错</b> ——
 * 它是用来"告诉你能用哪些功能"的，所以每个依赖单独探活、单独报告状态，
 * 而不是抛异常。这正好呼应本项目的核心设计思想：依赖可降级。
 */
@Slf4j
@Tag(name = "00. 健康检查", description = "验证服务、数据库、Redis 与统一响应结构是否正常")
@RestController
@RequestMapping("/health")
@RequiredArgsConstructor
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final CacheUtil cacheUtil;

    @Operation(summary = "健康检查",
            description = "无需登录。分别探测 MySQL 与 Redis，返回各项状态与当前时间。任一依赖异常不影响本接口返回。")
    @GetMapping
    public Result<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "UP");
        data.put("service", "campus-tree-hole");
        data.put("time", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        // ---- MySQL 探活：顺便查一下表数量，能直接看出 schema.sql 是否执行成功 ----
        Map<String, Object> mysql = new LinkedHashMap<>();
        try {
            Integer tableCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()",
                    Integer.class);
            String version = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
            mysql.put("status", "UP");
            mysql.put("version", version);
            mysql.put("tableCount", tableCount);
            mysql.put("expectTables", 13);
            mysql.put("schemaReady", tableCount != null && tableCount >= 13);
        } catch (Exception e) {
            mysql.put("status", "DOWN");
            mysql.put("error", e.getClass().getSimpleName());
            log.warn("健康检查：MySQL 不可用，原因={}", e.getMessage());
        }
        data.put("mysql", mysql);

        // ---- Redis 探活：写一个探针 key 再读回来 ----
        Map<String, Object> redis = new LinkedHashMap<>();
        try {
            String probeKey = "treehole:health:probe";
            cacheUtil.set(probeKey, System.currentTimeMillis(), Duration.ofSeconds(30));
            Object echo = cacheUtil.get(probeKey, Long.class);
            if (echo != null) {
                redis.put("status", "UP");
                cacheUtil.delete(probeKey);
            } else {
                // CacheUtil 内部已降级并 log.warn，这里如实报告不可用
                redis.put("status", "DOWN");
                redis.put("note", "读写失败，CacheUtil 已降级；核心功能仍可用");
            }
        } catch (Exception e) {
            redis.put("status", "DOWN");
            redis.put("error", e.getClass().getSimpleName());
        }
        redis.put("usage", "限流计数 / 敏感词版本号 / token 黑名单（三项均可降级）");
        data.put("redis", redis);

        log.debug("健康检查被调用");
        return Result.success(data);
    }
}
