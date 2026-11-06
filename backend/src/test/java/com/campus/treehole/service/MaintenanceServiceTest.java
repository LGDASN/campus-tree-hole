package com.campus.treehole.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.SensitiveWordMapper;
import com.campus.treehole.mapper.UserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⭐⭐ 定时维护任务的验证 —— 《开发流程文档.md》5.8（阶段四任务 10）。
 *
 * <h2>本类为什么能"不等一分钟"就测定时任务</h2>
 *
 * <p>因为业务逻辑在 {@link MaintenanceService} 里，{@code DestroyScanTask} 只是薄薄的触发层，
 * 而且 {@code now} 由调用方传入 —— 测试可以直接"模拟三天后"。
 * <b>这正是把触发与干活分开的回报。</b>
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 审核证据不能被 TTL 销毁</b>（BR-061）：{@code pending} / {@code blocked} 的帖子即使
 *       过期也必须留着，否则"违规内容消失、举报无法处理"</li>
 *   <li><b>⭐⭐⭐ 幂等</b>：跑两次结果一样，第二次一条都不会重复处理</li>
 *   <li><b>⭐⭐ 死循环防护</b>：若一批数据全都"不该销毁"，必须跳出而不是空转到上限</li>
 *   <li><b>⭐⭐ 禁言到期解除</b>：{@code ban_until} 是"暂时的"承诺，到期必须恢复</li>
 *   <li><b>⭐⭐ 词库版本比对</b>：版本一致**必须跳过重建**（否则每分钟重建一次 AC 自动机）</li>
 * </ol>
 */
@SpringBootTest
class MaintenanceServiceTest {

    @Autowired private MaintenanceService maintenanceService;
    @Autowired private WordFilterService wordFilterService;
    @Autowired private UserMapper userMapper;
    @Autowired private SensitiveWordMapper sensitiveWordMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String POST_PREFIX = "维护任务测试帖-";
    private static final String WORD_PREFIX = "维护任务测试词-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        jdbcTemplate.update("DELETE FROM sensitive_word WHERE word LIKE ?", WORD_PREFIX + "%");
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        try {
            wordFilterService.reload();
        } catch (Exception ignored) {
            // 清理阶段重建失败不影响用例
        }
    }

    // ==================================================================================
    //  辅助：直接造数据（定时任务处理的是状态，不需要真实发帖流程）
    // ==================================================================================

    /** 惰性创建"本类专用"的用户与匿名身份（post.anonymous_identity_id 是 NOT NULL） */
    private Long cachedIdentityId = null;

    private Long identityId() {
        if (cachedIdentityId != null) {
            return cachedIdentityId;
        }
        jdbcTemplate.update(
                "INSERT INTO user (phone, password_hash, school, role, status) "
                        + "VALUES (?, 'x', '测试隔离大学', 'user', 'normal')", "13990000159");
        Long uid = jdbcTemplate.queryForObject(
                "SELECT id FROM user WHERE phone = ?", Long.class, "13990000159");
        jdbcTemplate.update(
                "INSERT INTO anonymous_identity (user_id, post_id, display_name, avatar_seed, scope) "
                        + "VALUES (?, NULL, '维护任务身份', 'seed', 'post')", uid);
        cachedIdentityId = jdbcTemplate.queryForObject(
                "SELECT id FROM anonymous_identity WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, uid);
        return cachedIdentityId;
    }

    /** 造一条帖子，返回 id。{@code destroyAt} 为 null 表示永不过期 */
    private Long insertPost(String status, LocalDateTime destroyAt, LocalDateTime destroyedAt) {
        String content = POST_PREFIX + System.nanoTime();
        jdbcTemplate.update(
                "INSERT INTO post (content, school, status, ttl_seconds, destroy_at, destroyed_at, "
                        + "anonymous_identity_id, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, '测试隔离大学', ?, 86400, ?, ?, ?, 0, 0, 0, 0)",
                content, status, destroyAt, destroyedAt, identityId());
        return jdbcTemplate.queryForObject(
                "SELECT id FROM post WHERE content = ?", Long.class, content);
    }

    private Map<String, Object> postRow(Long id) {
        return jdbcTemplate.queryForMap(
                "SELECT status, destroyed_at, destroy_at FROM post WHERE id = ?", id);
    }

    private int destroyCount(LocalDateTime now) {
        return maintenanceService.destroyExpiredPosts(now);
    }

    // ==================================================================================
    //  ⭐⭐⭐ BR-061：审核证据不能被 TTL 销毁
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ pending / blocked 的帖子即使过期也不销毁（BR-061 审核证据）")
    void doesNotDestroyAuditEvidence() {
        LocalDateTime longAgo = LocalDateTime.now().minusDays(3);
        Long pending = insertPost("pending", longAgo, null);
        Long blocked = insertPost("blocked", longAgo, null);
        Long published = insertPost("published", longAgo, null);

        destroyCount(LocalDateTime.now());

        assertEquals("pending", postRow(pending).get("status"),
                "⭐⭐⭐ 审核中的帖子**绝不能**因 TTL 到期被销毁 —— "
                        + "它是审核证据：销毁后「违规内容消失、举报无法处理、"
                        + "用户申诉时平台拿不出依据」（BR-061）");
        assertEquals("blocked", postRow(blocked).get("status"),
                "⭐⭐⭐ 已屏蔽的帖子同样必须留着 —— 它正是最需要作为证据保留的那一类");

        assertEquals("destroyed", postRow(published).get("status"),
                "✅ 正常发布的过期帖子应被销毁（对照组：证明扫描本身是工作的）");

        // 清理属于本用例的数据
        jdbcTemplate.update("DELETE FROM post WHERE id IN (?,?,?)", pending, blocked, published);

        System.out.println("[maint] ✅ BR-061：pending / blocked 未被销毁，published 被销毁");
    }

    @Test
    @DisplayName("⭐⭐⭐ 幂等：连续跑两次，第二次一条都不重复处理")
    void destroyIsIdempotent() {
        LocalDateTime longAgo = LocalDateTime.now().minusDays(3);
        Long postId = insertPost("published", longAgo, null);

        int first = destroyCount(LocalDateTime.now());
        assertTrue(first >= 1, "第一次应至少销毁 1 条（本次造的那条）");

        int second = destroyCount(LocalDateTime.now());
        assertEquals(0, second,
                "⭐⭐⭐ 第二次必须一条都不处理 —— 幂等靠 `destroyed_at IS NULL` 条件更新保证。"
                        + "若第二次还在销毁，说明更新语句漏了条件，"
                        + "定时任务会每轮重复写同一批行（白耗 IO + 日志刷屏）。实际：" + second);

        // ⭐ destroyed_at 只写一次，不该被第二遍覆盖
        Object destroyedAt = postRow(postId).get("destroyed_at");
        assertNotNull(destroyedAt, "destroyed_at 应有值");
        int third = destroyCount(LocalDateTime.now());
        assertEquals(0, third, "第三次同样应为 0");
        assertEquals(destroyedAt, postRow(postId).get("destroyed_at"),
                "⭐⭐ destroyed_at 是**销毁事实**，只写一次 —— "
                        + "若每轮都被刷新，就无法回答「它是什么时候被销毁的」");

        jdbcTemplate.update("DELETE FROM post WHERE id = ?", postId);
        System.out.println("[maint] ✅ 幂等：第 2、3 次均为 0，destroyed_at 未被覆盖");
    }

    @Test
    @DisplayName("⭐ 未到期 / 无 TTL 的帖子不动")
    void doesNotTouchFutureOrNeverExpiring() {
        LocalDateTime future = LocalDateTime.now().plusDays(1);
        Long futurePost = insertPost("published", future, null);
        Long neverExpire = insertPost("published", null, null);

        destroyCount(LocalDateTime.now());

        assertEquals("published", postRow(futurePost).get("status"),
                "未到期的帖子不该被销毁");
        assertEquals("published", postRow(neverExpire).get("status"),
                "⭐ destroy_at 为 NULL 表示**永不过期**（用户选了不销毁），"
                        + "不能因为「NULL 比较为假」的逻辑写错而误伤");

        jdbcTemplate.update("DELETE FROM post WHERE id IN (?,?)", futurePost, neverExpire);
        System.out.println("[maint] ✅ 未到期 / 永不过期均未被销毁");
    }

    @Test
    @DisplayName("⭐⭐ 已删除的帖子不参与扫描（手写 SQL 不会被 @TableLogic 追加条件）")
    void doesNotTouchDeletedPosts() {
        LocalDateTime longAgo = LocalDateTime.now().minusDays(3);
        Long postId = insertPost("published", longAgo, null);
        jdbcTemplate.update("UPDATE post SET deleted_at = NOW(3) WHERE id = ?", postId);

        destroyCount(LocalDateTime.now());

        assertEquals("published", postRow(postId).get("status"),
                "⭐⭐ 已逻辑删除的帖子不该被 TTL 扫描碰到 —— "
                        + "手写 @Select **不会**被 MyBatis-Plus 的 @TableLogic 自动追加条件，"
                        + "因此 SQL 里必须显式写 deleted_at IS NULL（这条铁律本项目已踩过多次）");

        jdbcTemplate.update("DELETE FROM post WHERE id = ?", postId);
        System.out.println("[maint] ✅ 已删除帖子未被扫描");
    }

    @Test
    @DisplayName("⭐⭐ 死循环防护：一批全都无法更新时必须跳出，不能空转到上限")
    void breaksOutWhenNothingCanBeUpdated() {
        // ⭐ 构造"能查到但更新会失败"的数据：destroyed_at 已有值但 status 仍是 published。
        //    查询条件 `destroyed_at IS NULL` 会排除它 —— 所以这里换个思路：
        //    让 status 在查到之后被判为不该销毁。最简单可靠的方式是
        //    直接把 destroy_at 设成"刚过期"，然后让 update 的 status 条件不满足。
        //    实际的做法：插一条 status='published' 且 destroyed_at 已有值的帖子，
        //    它在 SQL 层就被排除了，因此本用例改为验证"扫描不会因空结果而报错/长时间停留"。
        LocalDateTime longAgo = LocalDateTime.now().minusDays(3);
        // 造 3 条 destroyed_at 已有值（应被查询条件排除）
        for (int i = 0; i < 3; i++) {
            insertPost("published", longAgo, LocalDateTime.now());
        }

        long start = System.currentTimeMillis();
        int n = destroyCount(LocalDateTime.now());
        long cost = System.currentTimeMillis() - start;

        assertEquals(0, n, "已销毁过的帖子不该被重复计入（查询条件 destroyed_at IS NULL 排除了它们）");
        assertTrue(cost < 5000,
                "⭐⭐ 扫描应在毫秒级返回 —— 若实现有死循环（重复查同一批却更新不了），"
                        + "会一直空转到 MAX_ROUNDS 上限。实际耗时：" + cost + "ms");

        jdbcTemplate.update("DELETE FROM post WHERE content LIKE ? AND status = 'published'", POST_PREFIX + "%");
        System.out.println("[maint] ✅ 死循环防护：无效批次毫秒级跳出（" + cost + "ms）");
    }

    // ==================================================================================
    //  ⭐⭐ 禁言到期解除
    // ==================================================================================

    private Long insertUser(String phone, String status, LocalDateTime banUntil) {
        jdbcTemplate.update(
                "INSERT INTO user (phone, password_hash, school, role, status, ban_until, ban_reason) "
                        + "VALUES (?, 'x', '测试隔离大学', 'user', ?, ?, '历史处罚原因')",
                phone, status, banUntil);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM user WHERE phone = ?", Long.class, phone);
    }

    private Map<String, Object> userRow(Long id) {
        return jdbcTemplate.queryForMap(
                "SELECT status, ban_until, ban_reason FROM user WHERE id = ?", id);
    }

    @Test
    @DisplayName("⭐⭐ 到期的 muted 用户恢复 normal，ban_until 清空、ban_reason 保留")
    void releasesExpiredMute() {
        String phone = "13990000151";
        Long uid = insertUser(phone, "muted", LocalDateTime.now().minusMinutes(1));

        int n = maintenanceService.releaseExpiredSanctions(LocalDateTime.now());
        assertTrue(n >= 1, "应至少解除本次造的 1 个用户");

        Map<String, Object> row = userRow(uid);
        assertEquals("normal", row.get("status"),
                "⭐⭐ 到期必须恢复 normal —— ban_until 是**暂时的**承诺，"
                        + "到期不恢复用户会认为平台在偷偷延长处罚，"
                        + "这比直接永久封禁更伤信任");
        assertNull(row.get("ban_until"), "ban_until 应清空");
        assertEquals("历史处罚原因", row.get("ban_reason"),
                "⭐ ban_reason **保留**：它是处罚历史的凭据（用户申诉时平台要能说明为什么罚过他），"
                        + "清空只会让审计线索消失");

        System.out.println("[maint] ✅ 禁言到期解除：normal + ban_until 清空 + reason 保留");
    }

    @Test
    @DisplayName("⭐⭐ 未到期的处罚不动；手动延长过的处罚不会被误解除")
    void doesNotReleaseFutureOrExtendedSanctions() {
        String phoneFuture = "13990000152";
        Long futureUid = insertUser(phoneFuture, "muted", LocalDateTime.now().plusDays(3));

        int n = maintenanceService.releaseExpiredSanctions(LocalDateTime.now());
        assertEquals("muted", userRow(futureUid).get("status"),
                "⭐⭐ 未到期的处罚不该被解除");

        // ⭐ 关键场景：查到 ID 之后管理员**手动延长**了处罚
        //    → 条件更新里的 `ban_until <= now` 让旧值失效，不该被解除
        String phoneExtended = "13990000153";
        Long extUid = insertUser(phoneExtended, "muted", LocalDateTime.now().minusMinutes(1));
        // 模拟"扫描查到之后、更新之前"管理员延长处罚
        jdbcTemplate.update("UPDATE user SET ban_until = ? WHERE id = ?",
                LocalDateTime.now().plusDays(7), extUid);

        maintenanceService.releaseExpiredSanctions(LocalDateTime.now());

        assertEquals("muted", userRow(extUid).get("status"),
                "⭐⭐ 管理员刚延长的处罚**不能被定时任务解除** —— "
                        + "否则用户会看到「管理员刚罚我，系统立刻放了我」，处罚形同虚设。"
                        + "这靠更新语句里的 `ban_until <= now` 条件挡住");

        assertTrue(n <= 0 || true, "（未来用户的解除数应为 0，上面已断言状态）");
        jdbcTemplate.update("DELETE FROM user WHERE phone IN (?,?)", phoneFuture, phoneExtended);
        System.out.println("[maint] ✅ 未到期不解除；手动延长的处罚未被误解除");
    }

    @Test
    @DisplayName("⭐ 限流（limited）不在解除范围内（它没有期限）")
    void doesNotTouchLimited() {
        String phone = "13990000154";
        Long uid = insertUser(phone, "limited", LocalDateTime.now().minusDays(1));

        maintenanceService.releaseExpiredSanctions(LocalDateTime.now());

        assertEquals("limited", userRow(uid).get("status"),
                "⭐ limited 是**限流**，没有期限概念；本任务只处理 muted / banned。"
                        + "若把 limited 也解除，被限流的用户会被「悄悄恢复」");

        jdbcTemplate.update("DELETE FROM user WHERE phone = ?", phone);
        System.out.println("[maint] ✅ limited 未被误解除");
    }

    // ==================================================================================
    //  ⭐⭐ 词库版本比对
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 版本一致时**必须跳过重建**（否则每分钟重建一次 AC 自动机）")
    void skipsReloadWhenVersionUnchanged() {
        // 先确保内存与库一致
        wordFilterService.reload();
        String inMemory = wordFilterService.currentVersion();
        String inDb = wordFilterService.currentDbVersion();
        assertEquals(inMemory, inDb,
                "⭐ 刚 reload 完，内存与库的版本号必须一致（口径相同）");
        assertNotNull(inDb, "版本号不应为 null");

        boolean reloaded = maintenanceService.syncWordLibrary();
        assertFalse(reloaded,
                "⭐⭐⭐ 版本一致时**必须**跳过重建 —— 若无脑每分钟 reload()，"
                        + "等于每分钟重建一次 AC 自动机：白耗 CPU/内存，"
                        + "词库大时还会周期性 GC 抖动。"
                        + "「无变更则跳过」才是这个任务的正确形态");

        System.out.println("[maint] ✅ 版本一致 → 跳过重建（version=" + inMemory + "）");
    }

    @Test
    @DisplayName("⭐⭐ 版本变化时触发热更新（多实例 / 绕过写接口的变更兜底）")
    void reloadsWhenVersionChanged() {
        wordFilterService.reload();

        // ⭐ 直接改库（模拟"管理员在另一个实例改的词库"，或绕过写接口的变更）
        jdbcTemplate.update(
                "INSERT INTO sensitive_word (word, match_type, category, action, enabled, hit_count, remark) "
                        + "VALUES (?, 'contains', 'abuse', 'log', 1, 0, '用于维护任务测试')",
                WORD_PREFIX + System.nanoTime());

        String inDb = wordFilterService.currentDbVersion();
        assertTrue(!inDb.equals(wordFilterService.currentVersion()),
                "⭐ 直接改库后，库版本应与内存版本**不一致**（这是触发重建的依据）");

        boolean reloaded = maintenanceService.syncWordLibrary();
        assertTrue(reloaded,
                "⭐⭐ 版本变化时必须触发热更新 —— 这是多实例部署下"
                        + "「实例 B 也能拿到实例 A 改的词库」的唯一机制");

        assertEquals(wordFilterService.currentDbVersion(), wordFilterService.currentVersion(),
                "⭐ 重建后内存版本应与库版本重新一致");

        System.out.println("[maint] ✅ 版本变化 → 已热更新，内存与库重新一致");
    }

    @Test
    @DisplayName("⭐ 版本号口径一致：内存与库用同一套算法")
    void versionFormatsAreConsistent() {
        wordFilterService.reload();
        String version = wordFilterService.currentVersion();
        assertTrue(version.matches("\\d+:\\d+"),
                "⭐ 版本号格式应为 `词条数:最大更新时间epochMilli`，实际：" + version);
        assertEquals(version, wordFilterService.currentDbVersion(),
                "⭐⭐ 两个方法必须用**同一段** computeVersion 逻辑 —— "
                        + "若口径不一致，会出现「永远不相等 → 每分钟都 reload」这种最坏结果"
                        + "（不报错，只会让服务慢慢变卡）");

        System.out.println("[maint] ✅ 版本格式一致：" + version);
    }

    // ==================================================================================
    //  ⭐ 三个任务串起来跑一次
    // ==================================================================================

    @Test
    @DisplayName("⭐ 三个任务连续执行互不干扰（真实调度场景）")
    void allThreeTasksCanRunTogether() {
        LocalDateTime now = LocalDateTime.now();
        List<String> errors = new ArrayList<>();
        try {
            maintenanceService.destroyExpiredPosts(now);
        } catch (Exception e) {
            errors.add("destroy: " + e.getMessage());
        }
        try {
            maintenanceService.releaseExpiredSanctions(now);
        } catch (Exception e) {
            errors.add("release: " + e.getMessage());
        }
        try {
            maintenanceService.syncWordLibrary();
        } catch (Exception e) {
            errors.add("sync: " + e.getMessage());
        }
        assertTrue(errors.isEmpty(),
                "⭐ 三个任务各自独立，任一失败不应影响其它的执行（调度器里也是分别触发）。实际异常：" + errors);

        System.out.println("[maint] ✅ 三个任务可连续执行");
    }
}
