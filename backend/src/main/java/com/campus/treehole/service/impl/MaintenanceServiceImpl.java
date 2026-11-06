package com.campus.treehole.service.impl;

import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.MaintenanceService;
import com.campus.treehole.service.WordFilterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 维护任务实现（《开发流程文档.md》5.8）。
 *
 * <p><b>⭐⭐ 三个方法的共同设计</b>：
 * <ol>
 *   <li><b>分批</b>：每批 {@value #BATCH_SIZE} 条，避免一条大 SQL 锁住大量行</li>
 *   <li><b>条件更新</b>：每条都带完整筛选条件的 {@code WHERE}，
 *       受影响行数为 0 就跳过 —— 这样<b>重复执行安全</b>，
 *       也挡住了"查到之后状态被改"的时间窗口</li>
 *   <li><b>逐条记日志</b>：定时任务无人监管，日志是唯一的追溯依据</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MaintenanceServiceImpl implements MaintenanceService {

    private final PostMapper postMapper;
    private final UserMapper userMapper;
    private final WordFilterService wordFilterService;

    // ==================================================================================
    //  ① TTL 到期销毁
    // ==================================================================================

    @Override
    public int destroyExpiredPosts(LocalDateTime now) {
        LocalDateTime effectiveNow = now == null ? LocalDateTime.now() : now;
        int destroyed = 0;

        for (int round = 0; round < MAX_ROUNDS; round++) {
            List<Long> ids = postMapper.selectExpiredDestroyIds(effectiveNow, BATCH_SIZE);
            if (ids.isEmpty()) {
                break;
            }

            int changedInRound = 0;
            for (Long id : ids) {
                // ⭐ 条件更新：受影响行数 0 说明"已被销毁/状态已变（如刚被审核屏蔽）/未到期"
                //    三种情况跳过都是对的，因此**不需要区分**，也不需要报错。
                int rows = postMapper.destroyIfExpired(id, effectiveNow);
                if (rows > 0) {
                    destroyed++;
                    changedInRound++;
                    log.info("TTL 销毁：postId={}（到 {} 为止已过销毁时间，destroy_at 已到）",
                            id, effectiveNow);
                } else {
                    // ⭐ 不打断循环：同批里其它帖子仍然该销毁
                    log.debug("TTL 跳过：postId={}（已被销毁 / 状态已变 / 未到期）", id);
                }
            }

            // ⭐⭐ 防御死循环：若这一批**一条都没更新成功**，说明它们都是"不该销毁但仍在结果集里"的
            //    异常数据（例如 destroy_at 为 NULL 却被查到 —— 理论上不会发生）。
            //    此时必须跳出，否则下一轮会再次查到同样的 ID，**CPU 空转到 MAX_ROUNDS**。
            if (changedInRound == 0) {
                log.warn("TTL 扫描：一批 {} 条均无法更新（状态与查询条件不一致），跳过本轮以避免死循环",
                        ids.size());
                break;
            }

            if (ids.size() < BATCH_SIZE) {
                break;
            }
        }

        if (destroyed > 0) {
            log.info("TTL 销毁扫描完成：本次销毁 {} 条", destroyed);
        }
        return destroyed;
    }

    // ==================================================================================
    //  ② 禁言 / 封禁到期解除
    // ==================================================================================

    @Override
    public int releaseExpiredSanctions(LocalDateTime now) {
        LocalDateTime effectiveNow = now == null ? LocalDateTime.now() : now;
        int released = 0;

        for (int round = 0; round < MAX_ROUNDS; round++) {
            List<Long> ids = userMapper.selectExpiredSanctionIds(effectiveNow, BATCH_SIZE);
            if (ids.isEmpty()) {
                break;
            }

            int changedInRound = 0;
            for (Long id : ids) {
                // ⭐ 条件更新（含 ban_until <= now）：
                //    若管理员在扫描的这几毫秒里**手动延长了处罚**，
                //    这条更新会失效（受影响行数 0）—— 这正是我们要的。
                //    否则用户会看到"管理员刚罚我，系统立刻放了我"，处罚形同虚设。
                int rows = userMapper.releaseSanctionIfExpired(id, effectiveNow);
                if (rows > 0) {
                    released++;
                    changedInRound++;
                    log.info("处罚到期解除：userId={}（已恢复 normal，ban_until 清空，"
                            + "ban_reason 保留作为处罚历史）", id);
                }
            }

            if (changedInRound == 0) {
                log.warn("处罚解除扫描：一批 {} 条均无法更新，跳过本轮以避免死循环", ids.size());
                break;
            }
            if (ids.size() < BATCH_SIZE) {
                break;
            }
        }

        if (released > 0) {
            log.info("处罚到期解除扫描完成：本次解除 {} 人", released);
        }
        return released;
    }

    // ==================================================================================
    //  ③ 敏感词版本比对
    // ==================================================================================

    @Override
    public boolean syncWordLibrary() {
        String inMemory = wordFilterService.currentVersion();
        String inDb = wordFilterService.currentDbVersion();

        // ⭐⭐ 版本一致就跳过 —— 这是本任务存在的**前提**，不是优化。
        //    若无脑每分钟 reload()，等于每分钟重建一次 AC 自动机：
        //    白耗 CPU/内存，词库大时还会周期性 GC 抖动。
        if (Objects.equals(inMemory, inDb)) {
            return false;
        }

        log.info("检测到词库版本变化（内存 {} → 库 {}），触发热更新", inMemory, inDb);
        try {
            wordFilterService.reload();
            return true;
        } catch (Exception e) {
            // ⭐ 重建失败不能让定时任务把异常抛出去（会污染下一次调度），
            //    旧快照仍在服务，检测能力不受影响；下一轮会再试。
            log.error("词库热更新失败（旧词库继续生效，下一轮重试）：内存={}, 库={}",
                    inMemory, inDb, e);
            return false;
        }
    }
}
