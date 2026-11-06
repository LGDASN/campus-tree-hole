package com.campus.treehole.service;

/**
 * 维护任务服务 —— 定时任务真正干的活（《开发流程文档.md》5.8）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么把"扫描逻辑"从 {@code @Scheduled} 里拆出来</h2>
 *
 * <p>{@code task/DestroyScanTask} 只做三件事：判断开关、调用这里的方法、打日志。
 * <b>所有业务逻辑都在本服务里</b>，好处是：
 * <ol>
 *   <li><b>可测</b>：测试直接调本服务，不必等一分钟、也不必打开定时开关</li>
 *   <li><b>可手动触发</b>：写个管理端接口或运维脚本就能跑一次，不必重启服务等触发</li>
 *   <li><b>可注入时间</b>：{@code now} 由调用方传入，测试能模拟"三天后"</li>
 * </ol>
 *
 * <p><b>⚠️ 定时任务没有 HTTP 调用方，因此不写 {@code operation_log}</b>
 * （那是"管理端写操作"的留痕要求）。它用 {@code log.info} 记录处理数量，
 * 并且<b>每条被销毁/解除的 ID 都会打出</b> —— 定时任务是"无人监管的操作"，
 * 日志是唯一的追溯依据。
 */
public interface MaintenanceService {

    /** 单批处理条数（避免一次锁太多行） */
    int BATCH_SIZE = 200;

    /** 单轮最多处理几批（防止积压时一次跑太久；剩余的下次继续） */
    int MAX_ROUNDS = 50;

    /**
     * TTL 到期销毁扫描。
     *
     * <p><b>⭐⭐ {@code status NOT IN ('pending','blocked')} 不能漏</b>（BR-061）：
     * 审核中与已屏蔽的帖子是<b>审核证据</b>，若因 TTL 到期被删掉，
     * 会导致「违规内容消失、举报无法处理、申诉时平台拿不出依据」。
     *
     * @param now 当前时间（测试可注入未来时间）
     * @return 本次实际销毁的帖子数
     */
    int destroyExpiredPosts(java.time.LocalDateTime now);

    /**
     * 禁言 / 封禁到期解除。
     *
     * <p><b>⭐ {@code ban_until} 是"暂时的"承诺</b>：到期不恢复，
     * 用户会认为平台在偷偷延长处罚 —— 这比直接永久封禁更伤信任。
     *
     * @param now 当前时间
     * @return 本次实际解除的人数
     */
    int releaseExpiredSanctions(java.time.LocalDateTime now);

    /**
     * 敏感词库版本比对（每 60 秒）。
     *
     * <p><b>⭐⭐ 为什么需要它</b>：词库变更时写接口会主动 {@code reload()}
     * （单实例够用）。但两种情况需要兜底：
     * <ol>
     *   <li><b>多实例部署</b>：管理员在实例 A 改的词库，实例 B 不会自动知道</li>
     *   <li><b>绕过写接口的变更</b>：直接改库、或 reload 时恰好抛异常</li>
     * </ol>
     *
     * <p><b>⚠️ 版本号相同则必须跳过重建</b>：否则每分钟重建一次 AC 自动机 ——
     * 白白消耗 CPU 与内存，而且在词库很大时会周期性出现 GC 抖动。
     * <b>"无变更则跳过"才是这个任务的正确形态</b>，而不是"每分钟重建一次"。
     *
     * @return {@code true} 表示本次发生了重建；{@code false} 表示版本一致、跳过
     */
    boolean syncWordLibrary();
}
