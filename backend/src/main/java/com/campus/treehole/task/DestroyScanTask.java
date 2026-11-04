package com.campus.treehole.task;

import com.campus.treehole.service.MaintenanceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 定时维护任务（《开发流程文档.md》5.8）—— <b>本类只负责触发，不写业务逻辑</b>。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么"触发"与"干活"分开（见 {@code MaintenanceService}）</h2>
 *
 * <ol>
 *   <li><b>可测</b>：测试直接调 Service，不必等一分钟、也不必打开定时开关</li>
 *   <li><b>可手动触发</b>：运维脚本/管理端接口能跑一次，不必重启服务等触发</li>
 *   <li><b>可注入时间</b>：{@code now} 由调用方传入，测试能模拟"三天后"</li>
 * </ol>
 * 把这三件事混在 {@code @Scheduled} 方法里，是定时任务"测不了、只能靠盯日志"的根源。
 *
 * <hr>
 *
 * <h2>⭐⭐ 开关：{@code treehole.schedule.enabled}</h2>
 *
 * <p><b>默认关闭</b>（{@code application-dev.yml} 里为 {@code false}）：
 * 开发/联调期间后台任务会<b>悄悄改数据</b> —— 例如测试刚发的帖子被 TTL 扫走、
 * 刚封的用户被解除，排查起来极难联想到"是定时任务干的"。
 *
 * <p>演示/生产环境把 {@code treehole.schedule.enabled} 改为 {@code true}。
 *
 * <p><b>⚠️ 为什么用方法内判断而不是 {@code @ConditionalOnProperty}</b>：
 * 后者会让整个 Bean 不注册，<b>测试就连方法都调不到了</b>，
 * 而手动触发（运维脚本）也需要这个 Bean 存在。
 * <b>开关只控制"自动触发"，不控制"能力是否存在"。</b>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DestroyScanTask {

    private final MaintenanceService maintenanceService;

    /** 定时任务总开关（默认关闭；演示/生产置 true） */
    @Value("${treehole.schedule.enabled:false}")
    private boolean enabled;

    // ==================================================================================
    //  ① TTL 到期销毁 —— 每分钟
    // ==================================================================================

    /**
     * TTL 到期销毁扫描。
     *
     * <p><b>⚠️ {@code initialDelay} 不是可有可无的</b>：若不设置，
     * 应用启动完成时立即执行 —— 此刻数据源连接池、词库、缓存都刚初始化，
     * 与启动阶段的任务抢资源，起步会明显变慢。
     */
    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void destroyExpiredPosts() {
        if (!enabled) {
            return;
        }
        try {
            int destroyed = maintenanceService.destroyExpiredPosts(LocalDateTime.now());
            if (destroyed == 0) {
                log.debug("TTL 扫描：无到期内容");
            }
        } catch (Exception e) {
            // ⭐ 定时任务必须吞掉异常：抛出去会让调度器把本次执行记为失败，
            //    下一轮仍会照常触发（fixedDelay 不受影响），
            //    但异常堆栈会淹没日志、让人误以为服务挂了。
            log.error("TTL 销毁扫描失败（下一轮重试）", e);
        }
    }

    // ==================================================================================
    //  ② 禁言 / 封禁到期解除 —— 每分钟
    // ==================================================================================

    /**
     * 禁言 / 封禁到期解除。
     *
     * <p><b>⭐ 错开 15 秒</b>：与 TTL 扫描同为每分钟，若同时触发，
     * 两个任务会抢数据库连接与 CPU。<b>错开是零成本的优化</b>，
     * 也让日志更容易读（不会两行时间戳完全相同）。
     */
    @Scheduled(initialDelay = 45_000, fixedDelay = 60_000)
    public void releaseExpiredSanctions() {
        if (!enabled) {
            return;
        }
        try {
            int released = maintenanceService.releaseExpiredSanctions(LocalDateTime.now());
            if (released == 0) {
                log.debug("处罚解除扫描：无到期用户");
            }
        } catch (Exception e) {
            log.error("处罚到期解除失败（下一轮重试）", e);
        }
    }

    // ==================================================================================
    //  ③ 敏感词版本比对 —— 每 60 秒
    // ==================================================================================

    /**
     * 敏感词库版本比对（多实例 / 绕过写接口的变更兜底）。
     *
     * <p><b>⭐⭐ 版本一致时必须跳过重建</b>（由 Service 保证）。
     * 若无脑每分钟 {@code reload()}，等于每分钟重建一次 AC 自动机 ——
     * 白耗 CPU/内存，词库大时还会周期性 GC 抖动。
     * <b>这个任务的正确形态是"发现变化才重建"，不是"每分钟重建"。</b>
     */
    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void syncWordLibrary() {
        if (!enabled) {
            return;
        }
        try {
            maintenanceService.syncWordLibrary();
        } catch (Exception e) {
            log.error("词库版本比对失败（下一轮重试）", e);
        }
    }
}
