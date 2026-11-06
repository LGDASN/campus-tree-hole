package com.campus.treehole.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步任务配置 —— AI 识别 / 暖心回复专用线程池（《开发流程文档.md》阶段五任务 2）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 为什么这个线程池的拒绝策略必须是"丢弃"，绝不能用 CallerRunsPolicy</h2>
 *
 * <p>Spring 的 {@code CallerRunsPolicy} 是很多教程的默认推荐 ——
 * 队列满时由<b>调用方线程</b>自己执行任务。对普通后台任务这是"优雅地降速"，
 * 但对本项目<b>是灾难</b>：
 *
 * <p>AI 识别的调用方是<b>发帖请求线程</b>。若队列满触发 CallerRuns，
 * 发帖接口就会<b>同步去调一次 AI（最长 5 秒）</b> ——
 * 而这恰恰是本项目铁律「AI 挂掉不阻断发帖」要避免的事。
 * <b>更糟的是：队列满的时候通常正是 AI 服务变慢的时候</b>，
 * 于是"AI 变慢"会立刻传导成"发帖变慢"，雪崩。
 *
 * <p>因此这里用 {@link ThreadPoolExecutor.DiscardPolicy}：
 * <b>队列满就丢掉这次识别</b>。丢掉的代价是"这条内容没做 AI 识别"，
 * 而它本来就是<b>增强</b>能力（敏感词引擎才是主防线）——
 * 换来的是发帖永远不受 AI 影响。
 *
 * <h2>⭐ 为什么池子这么小（core 1 / max 2）</h2>
 *
 * <p>AI 是外部调用，受<b>对方限流与额度</b>约束，开大池子只会更快地把额度打光，
 * 并让"AI 变慢"更快地把队列撑满。1~2 个线程足够消化校园论坛的量级。
 *
 * <h2>⭐⭐ 为什么必须配 {@link AsyncUncaughtExceptionHandler}</h2>
 *
 * <p>{@code @Async} 方法若返回 {@code void}，<b>抛出的异常会被完全吞掉</b> ——
 * 没有日志、没有栈、什么都没有。这是"异步代码出问题却查不到原因"的经典陷阱。
 * 配一个处理器把异常打出来，是这段配置存在的另一半理由。
 */
@Slf4j
@Configuration
public class AsyncConfig implements AsyncConfigurer {

    /** AI 任务线程池 Bean 名（{@code @Async("aiExecutor")} 用它） */
    public static final String AI_EXECUTOR = "aiExecutor";

    /** 队列容量：够吸收一次批量发帖的尖峰；再大也只是延迟暴露问题 */
    private static final int QUEUE_CAPACITY = 200;

    /**
     * AI 专用线程池。
     *
     * <p>⚠️ 线程名带 {@code treehole-ai-} 前缀：排查时能一眼认出
     * "这是 AI 异步线程"，而不是混在 {@code http-nio-*} 里靠猜。
     */
    @Bean(name = AI_EXECUTOR)
    public Executor aiExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix("treehole-ai-");
        // ⭐⭐⭐ 见类注释：绝不能用 CallerRunsPolicy —— 那会让发帖线程同步去调 AI
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        // ⭐ 停机时等正在跑的 AI 调用结束（最多 5s，与读超时一致），避免半截写入
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        log.info("AI 异步线程池已就绪：core=1, max=2, queue={}, 拒绝策略=丢弃（绝不阻塞发帖）",
                QUEUE_CAPACITY);
        return executor;
    }

    /**
     * {@code void} 异步方法的兜底异常处理 —— <b>不配它异常会彻底消失</b>。
     *
     * <p><b>⚠️ 这里只打日志、不做任何补救</b>：AI 是增强能力，
     * 一次识别失败不需要补偿或重试 —— 重试反而可能放大故障（AI 服务抖动时疯狂重试）。
     */
    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (throwable, method, params) ->
                log.error("[AI异步] 未捕获异常：method={}, 参数个数={}",
                        method.getName(), params == null ? 0 : params.length, throwable);
    }
}
