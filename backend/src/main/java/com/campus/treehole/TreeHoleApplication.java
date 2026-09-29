package com.campus.treehole;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 匿名校园树洞系统 —— 后端启动类。
 *
 * <p>三个注解说明：
 * <ul>
 *   <li>{@code @EnableScheduling} —— 开启定时任务。用于 TTL 销毁扫描、禁言到期解除、
 *       敏感词版本比对（见《开发流程文档.md》5.8 节）</li>
 *   <li>{@code @EnableAsync} —— 开启异步任务。用于 AI 内容识别与暖心回复，
 *       避免阻塞发帖主链路（5.5 节）</li>
 *   <li>{@code @MapperScan} —— 扫描 Mapper 接口，省去在每个接口上写 {@code @Mapper}</li>
 * </ul>
 *
 * <p>启动后访问：
 * <ul>
 *   <li>健康检查：http://localhost:8080/api/v1/health</li>
 *   <li>接口文档：http://localhost:8080/api/v1/doc.html</li>
 * </ul>
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
@MapperScan("com.campus.treehole.mapper")
public class TreeHoleApplication {

    public static void main(String[] args) {
        SpringApplication.run(TreeHoleApplication.class, args);
    }
}
