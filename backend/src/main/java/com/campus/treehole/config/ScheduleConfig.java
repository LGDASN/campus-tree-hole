package com.campus.treehole.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 定时任务调度器配置（《开发流程文档.md》5.8、阶段四任务 10）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么要显式配置 {@code TaskScheduler}</h2>
 *
 * <p>Spring Boot 默认的调度器<b>只有一个线程</b>。本项目 5.8 里有三个每分钟的任务：
 * <ol>
 *   <li>TTL 到期销毁</li>
 *   <li>禁言到期解除</li>
 *   <li>敏感词版本比对（每 60 秒）</li>
 * </ol>
 *
 * <p>单线程下它们是<b>串行</b>的：若 TTL 扫描因为库存积压跑了 40 秒，
 * 词库版本比对就得排队等 —— 而它的意义恰恰是"尽快发现词库变化"。
 * <b>治理动作的时效性依赖调度器不排队。</b>
 *
 * <h2>⭐ 为什么只给 2 个线程</h2>
 *
 * <p>定时任务是<b>后台配角</b>，不能和用户请求抢数据库连接。
 * 池子开大只会让"某一刻三个任务同时打数据库"，
 * 而它们本来就错开了触发时间（见 {@code DestroyScanTask} 的 initialDelay）。
 * <b>够用就好，多开的线程只是在浪费内存。</b>
 *
 * <h2>⚠️ {@code @EnableScheduling} 不在这里</h2>
 *
 * <p>它在 {@code TreeHoleApplication} 上（阶段一任务 6 已加）。
 * 这里只配置<b>调度器的形态</b>；任务本身是否执行由
 * {@code treehole.schedule.enabled} 控制（默认关闭，见 dev 配置）。
 */
@Slf4j
@Configuration
public class ScheduleConfig {

    /** 调度线程池大小（见类注释：只给 2，定时任务是后台配角） */
    private static final int POOL_SIZE = 2;

    /**
     * 定时任务调度器。
     *
     * <p><b>⚠️ 线程名带前缀 {@code treehole-sched-}</b>：
     * 出问题时能一眼从线程栈里认出"这是定时任务"，而不是混在一堆
     * {@code http-nio-*} 里靠猜 —— 排查后台任务时这个细节很省时间。
     */
    @Bean
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(POOL_SIZE);
        scheduler.setThreadNamePrefix("treehole-sched-");
        // ⭐ 优雅停机：等正在跑的任务结束再关（避免"销毁到一半被 kill"）
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(20);
        // ⭐ 任务异常不中断后续调度：即使某个任务抛了未捕获异常，
        //    也不能让整个调度器停下来（业务代码里已 try-catch，这里是兜底）
        scheduler.setErrorHandler(t -> log.error("定时任务执行异常（不影响后续调度）", t));
        scheduler.initialize();
        log.info("定时任务调度器已就绪：poolSize={}, 前缀=treehole-sched-", POOL_SIZE);
        return scheduler;
    }
}
