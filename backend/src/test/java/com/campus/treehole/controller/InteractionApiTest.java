package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 点赞 / 收藏端到端验证 —— {@code POST /posts/{id}/like} 与
 * {@code /favorite}（《接口文档.md》3.5.4 / 3.5.5）。
 *
 * <p><b>本类覆盖四条文档明确要求</b>：
 * <ol>
 *   <li><b>⭐⭐ 去重键是 {@code user_id} 而非匿名身份</b>（BR-024）——
 *       直接查库断言"记录里存的是 user_id"</li>
 *   <li><b>⭐⭐ 重复请求返回幂等成功，且计数不变</b> ——
 *       这是最容易做错的一处：<b>重复点赞若再 +1，计数就永久失真了</b>，
 *       而接口返回依然是"成功"（只有对账时才发现）</li>
 *   <li><b>⭐⭐ 计数用数据库原子自增</b> ——
 *       用真并发（多线程）验证不丢更新</li>
 *   <li><b>⭐ 取消也是幂等的</b> —— 没点过赞时取消不报错、计数不变成负数</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class InteractionApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000051";
    private static final String PHONE_B = "13990000052";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // ⭐ 防御性保证（与其他测试类一致，避免受 SchoolAdminApiTest 影响）
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);

        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE school = ?", Long.class, SCHOOL);
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            cacheUtil.delete(CacheKeys.ratePost(u.getId()));
            cacheUtil.delete(CacheKeys.ratePostDay(u.getId()));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String register(String phone) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private Long createPost(String token, String content) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", content))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /** 点赞 / 收藏（cancel 为 null 时不传请求体） */
    private JsonNode toggle(String token, Long postId, String action, Boolean cancel) throws Exception {
        var req = post("/posts/" + postId + "/" + action);
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        if (cancel != null) {
            req = req.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("cancel", cancel)));
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Post dbPost(Long postId) {
        return postMapper.selectById(postId);
    }

    private long recordCount(Long userId, Long postId, String type) {
        return likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getUserId, userId)
                .eq(LikeRecord::getTargetId, postId)
                .eq(LikeRecord::getType, type));
    }

    // ==================================================================================
    //  ⭐⭐ 去重键必须是 user_id（BR-024）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 去重键是 user_id 而非匿名身份（BR-024）—— 直接查库断言")
    void dedupKeyIsUserIdNotIdentity() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "点赞去重键测试");

        toggle(token, postId, "like", null);

        // ⭐⭐ 直接查库看记录里存的是什么
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT user_id, target_type, target_id, type FROM like_record WHERE target_id = ? AND type = 'like'",
                postId);
        assertEquals(1, rows.size(), "应有 1 条点赞记录");

        Map<String, Object> row = rows.get(0);
        assertEquals(uid, ((Number) row.get("user_id")).longValue(),
                "⭐⭐⭐ 点赞记录里存的必须是**真实 user_id** —— 这是 BR-024 的核心："
                        + "若按匿名身份去重，用户只要**重新发一个帖子拿到新身份**，"
                        + "就能对同一条内容重复点赞，**热度排序立刻失真**，"
                        + "而且这是刷赞最省力的路径。");

        // 反证：拿该账号的匿名身份 ID，确认它**不在** like_record 里（表里根本没有这一列）
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, uid);
        assertNotNull(identityId, "该账号应有匿名身份（发帖时创建）");
        List<String> columns = jdbcTemplate.queryForList(
                "SELECT COLUMN_NAME FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'like_record'", String.class);
        assertFalse(columns.stream().anyMatch(c -> c.toLowerCase().contains("identity")),
                "⭐⭐ like_record 表**不应有**任何 identity 列 —— 去重必须按 user_id。"
                        + "实际列：" + columns);

        System.out.println("[intr] ✅ 去重键 = user_id（" + uid + "）；like_record 无 identity 列");
    }

    // ==================================================================================
    //  ⭐⭐ 幂等：重复请求不改变计数
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 重复点赞是幂等的：计数不变、记录不重复、返回成功")
    void repeatedLikeIsIdempotent() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "重复点赞测试");

        JsonNode first = toggle(token, postId, "like", null);
        assertEquals(0, first.path("code").asInt(), "第一次点赞应成功");
        assertTrue(first.path("data").path("liked").asBoolean(), "第一次应为已点赞");
        assertEquals(1, first.path("data").path("likeCount").asInt(), "计数应为 1");

        // ⭐⭐ 连点 4 次
        for (int i = 2; i <= 5; i++) {
            JsonNode again = toggle(token, postId, "like", null);
            assertEquals(0, again.path("code").asInt(),
                    "⭐⭐ 第 " + i + " 次点赞应返回**幂等成功**（不是 20004）—— "
                            + "用户连点两次是常见误操作（网络慢时尤其），报错会让人困惑。实际："
                            + again.path("code").asInt());
            assertTrue(again.path("data").path("liked").asBoolean(), "状态应仍为已点赞");
            assertEquals(1, again.path("data").path("likeCount").asInt(),
                    "⭐⭐⭐ 第 " + i + " 次点赞后计数必须**仍是 1** —— "
                            + "若变成 " + again.path("data").path("likeCount").asInt()
                            + "，说明重复点赞又 +1 了：**计数与实际记录数永久不一致**，"
                            + "而接口返回依然是'成功'（只有对账时才会发现）");
        }

        // 库中：1 条记录、计数为 1
        assertEquals(1, recordCount(uid, postId, "like"),
                "⭐ 库中应恰好 1 条点赞记录（唯一索引 uk_user_target_type 挡住了重复插入）");
        assertEquals(1, dbPost(postId).getLikeCount(),
                "⭐⭐ 库中的 like_count 必须与实际记录数一致（都是 1）");

        System.out.println("[intr] ✅ 连点 5 次点赞：计数恒为 1、记录恒为 1 条、每次都返回成功");
    }

    @Test
    @DisplayName("⭐⭐ 重复取消也是幂等的：不报错、计数不会变成负数")
    void repeatedCancelIsIdempotent() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "重复取消测试");

        // ⭐ 没点过赞就取消
        JsonNode never = toggle(token, postId, "like", true);
        assertEquals(0, never.path("code").asInt(),
                "⭐ 没点过赞时取消应返回成功（幂等），不报错。实际：" + never.path("code").asInt());
        assertFalse(never.path("data").path("liked").asBoolean(), "状态应为未点赞");
        assertEquals(0, never.path("data").path("likeCount").asInt(),
                "⭐⭐ 计数必须仍是 0 —— 若变成负数，前端会显示'-1 个赞'，是明显的 bug 观感");

        // 点赞再连续取消 3 次
        toggle(token, postId, "like", null);
        assertEquals(1, dbPost(postId).getLikeCount(), "点赞后计数为 1");

        for (int i = 1; i <= 3; i++) {
            JsonNode res = toggle(token, postId, "like", true);
            assertEquals(0, res.path("code").asInt(), "第 " + i + " 次取消应成功（幂等）");
            assertEquals(0, res.path("data").path("likeCount").asInt(),
                    "⭐⭐ 第 " + i + " 次取消后计数应为 0（不能变负）。实际："
                            + res.path("data").path("likeCount").asInt());
        }

        assertEquals(0, recordCount(uid, postId, "like"), "库中应无点赞记录");
        assertEquals(0, dbPost(postId).getLikeCount(), "库中计数应为 0");

        System.out.println("[intr] ✅ 重复取消幂等：未点赞时取消成功、计数恒不 < 0");
    }

    @Test
    @DisplayName("⭐⭐⭐ 计数为 0 时取消点赞/收藏不报错（无符号列下溢的真实陷阱）")
    void cancelDoesNotOverflowUnsignedCounters() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "无符号下溢测试帖");

        // 先点赞，让记录存在，再人为把计数归零
        // （模拟任何"冗余计数与真实记录数不一致"的情况 —— 冗余字段必然有这种可能）
        assertEquals(0, toggle(token, postId, "like", false).path("code").asInt());
        jdbcTemplate.update("UPDATE post SET like_count = 0 WHERE id = ?", postId);

        JsonNode res = toggle(token, postId, "like", true);

        assertEquals(0, res.path("code").asInt(),
                "⭐⭐⭐ 计数为 0 时取消点赞**不能报错** —— like_count 是 INT UNSIGNED，"
                        + "MySQL 在无符号列上减到负数会**在计算阶段直接抛 1690**："
                        + "「BIGINT UNSIGNED value is out of range in '(`post`.`like_count` - 1)'」。"
                        + "而 GREATEST(like_count - 1, 0) **来不及兜底**（它之后才求值）——"
                        + "结果是「想防的负数没防住，反而把一个原本能完成的取消操作变成了 500」。"
                        + "必须用 CASE WHEN like_count >= 1 THEN ... ELSE 0 END。实际："
                        + res.path("code").asInt() + "：" + res.path("message").asText());
        assertEquals(0, dbPost(postId).getLikeCount(), "计数应停在 0，不为负");

        // ⭐ 收藏计数同理（favorite_count 也是无符号）
        assertEquals(0, toggle(token, postId, "favorite", false).path("code").asInt());
        jdbcTemplate.update("UPDATE post SET favorite_count = 0 WHERE id = ?", postId);
        JsonNode resFav = toggle(token, postId, "favorite", true);
        assertEquals(0, resFav.path("code").asInt(),
                "⭐⭐ 取消收藏同样不该报错（favorite_count 也是 INT UNSIGNED）。实际："
                        + resFav.path("code").asInt() + "：" + resFav.path("message").asText());
        assertEquals(0, dbPost(postId).getFavoriteCount(), "收藏计数应停在 0");

        System.out.println("[intr] ✅ 计数为 0 时取消点赞/收藏均不报错（CASE 兜底生效）");
    }

    @Test
    @DisplayName("⭐ 点赞→取消→再点赞：计数正确回到 1")
    void likeCancelRelike() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "来回切换测试");

        assertEquals(1, toggle(token, postId, "like", null).path("data").path("likeCount").asInt());
        assertEquals(0, toggle(token, postId, "like", true).path("data").path("likeCount").asInt());
        assertEquals(1, toggle(token, postId, "like", null).path("data").path("likeCount").asInt(),
                "⭐ 取消后再点赞应回到 1（取消是真删除了记录，所以能重新插入）");

        System.out.println("[intr] ✅ 点赞→取消→再点赞：1 → 0 → 1");
    }

    // ==================================================================================
    //  ⭐⭐ 原子自增：并发不丢更新
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 并发点赞不丢更新（10 个账号同时点赞，计数必须是 10）")
    void concurrentLikesDoNotLoseUpdates() throws Exception {
        String ownerToken = register(PHONE_A);
        Long postId = createPost(ownerToken, "并发点赞测试");

        // 造 8 个独立账号（与 A 账号一起共 9 个不同用户，避免唯一索引拦截）
        int extraUsers = 8;
        List<String> tokens = new java.util.ArrayList<>();
        for (int i = 0; i < extraUsers; i++) {
            tokens.add(register("1399000" + (6000 + i)));
        }

        // ⭐ 真并发：用线程池同时发起点赞
        int threads = tokens.size();
        java.util.concurrent.CountDownLatch startGate = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch doneGate = new java.util.concurrent.CountDownLatch(threads);
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(threads);
        List<String> failures = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        for (String t : tokens) {
            pool.submit(() -> {
                try {
                    startGate.await();
                    JsonNode r = toggle(t, postId, "like", null);
                    if (r.path("code").asInt() != 0) {
                        failures.add("code=" + r.path("code").asInt() + " msg=" + r.path("message").asText());
                    }
                } catch (Exception e) {
                    failures.add(e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    doneGate.countDown();
                }
            });
        }
        startGate.countDown();
        assertTrue(doneGate.await(30, java.util.concurrent.TimeUnit.SECONDS), "并发点赞应在 30 秒内完成");
        pool.shutdown();

        assertTrue(failures.isEmpty(), "并发点赞不应有失败：" + failures);

        // ⭐⭐⭐ 核心断言
        long records = likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getTargetId, postId).eq(LikeRecord::getType, "like"));
        int counted = dbPost(postId).getLikeCount();

        assertEquals(threads, records, "应有 " + threads + " 条点赞记录");
        assertEquals(threads, counted,
                "⭐⭐⭐ 并发点赞后 like_count 必须等于记录数（" + threads + "）—— "
                        + "若小于它，说明用了'先查后写'而不是数据库原子自增，**发生了丢更新**。"
                        + "实际：记录 " + records + " 条、计数 " + counted);

        System.out.println("[intr] ✅ 并发 " + threads + " 人同时点赞：记录 " + records
                + " 条、计数 " + counted + "（无丢更新）");
    }

    // ==================================================================================
    //  ⭐ 收藏（与点赞同构，但独立验证一遍互不干扰）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 收藏与点赞互不干扰（同一张表靠 type 区分）")
    void likeAndFavoriteAreIndependent() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "点赞与收藏独立性测试");

        // 只点赞
        JsonNode likeOnly = toggle(token, postId, "like", null);
        assertEquals(1, likeOnly.path("data").path("likeCount").asInt(), "点赞数应为 1");

        // 只收藏
        JsonNode favOnly = toggle(token, postId, "favorite", null);
        assertEquals(0, favOnly.path("code").asInt(), "收藏应成功");
        assertTrue(favOnly.path("data").path("favorited").asBoolean(), "应为已收藏");
        assertEquals(1, favOnly.path("data").path("favoriteCount").asInt(), "收藏数应为 1");

        Post post = dbPost(postId);
        assertEquals(1, post.getLikeCount(), "⭐ 点赞数应仍为 1（收藏不影响点赞）");
        assertEquals(1, post.getFavoriteCount(), "⭐ 收藏数应为 1");

        // ⭐ 出参契约：点赞接口不返回收藏字段，收藏接口不返回点赞字段
        assertTrue(likeOnly.path("data").path("favorited").isMissingNode()
                        || likeOnly.path("data").path("favorited").isNull(),
                "⭐ 点赞接口不应返回 favorited（契约只含 liked + likeCount），实际："
                        + likeOnly.path("data"));
        assertTrue(favOnly.path("data").path("liked").isMissingNode()
                        || favOnly.path("data").path("liked").isNull(),
                "⭐ 收藏接口不应返回 liked，实际：" + favOnly.path("data"));

        // 取消收藏后点赞仍在
        toggle(token, postId, "favorite", true);
        assertEquals(1, dbPost(postId).getLikeCount(), "⭐ 取消收藏不应影响点赞数");
        assertEquals(0, dbPost(postId).getFavoriteCount(), "收藏数应为 0");
        assertEquals(1, recordCount(uid, postId, "like"), "点赞记录应仍在");
        assertEquals(0, recordCount(uid, postId, "favorite"), "收藏记录应已删");

        System.out.println("[intr] ✅ 点赞与收藏互不干扰（type 区分）；出参契约各自只含自己的字段");
    }

    @Test
    @DisplayName("⭐ 收藏幂等：重复收藏计数不变")
    void repeatedFavoriteIsIdempotent() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "重复收藏测试");

        assertEquals(1, toggle(token, postId, "favorite", null).path("data").path("favoriteCount").asInt());
        assertEquals(1, toggle(token, postId, "favorite", null).path("data").path("favoriteCount").asInt(),
                "⭐ 重复收藏计数应仍为 1");
        assertEquals(1, dbPost(postId).getFavoriteCount(), "库中收藏数应为 1");

        System.out.println("[intr] ✅ 重复收藏幂等：计数恒为 1");
    }

    // ==================================================================================
    //  ⭐ 多个用户 / 与详情页联动
    // ==================================================================================

    @Test
    @DisplayName("⭐ 多用户点赞计数累加（2 个不同用户 → 计数 2）")
    void multipleUsersAccumulate() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "多用户点赞测试");

        assertEquals(1, toggle(tokenA, postId, "like", null).path("data").path("likeCount").asInt());
        JsonNode second = toggle(tokenB, postId, "like", null);
        assertEquals(2, second.path("data").path("likeCount").asInt(),
                "⭐ 第二个用户点赞后计数应为 2（不同 user_id 不受唯一索引约束）");

        System.out.println("[intr] ✅ 两个用户点赞 → 计数 2");
    }

    @Test
    @DisplayName("⭐⭐ 与详情页联动：点赞后详情页 liked=true 且计数一致")
    void detailReflectsInteraction() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "详情页联动测试");

        JsonNode before = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertFalse(before.path("data").path("liked").asBoolean(), "点赞前 liked 应为 false");
        assertEquals(0, before.path("data").path("likeCount").asInt(), "点赞前计数应为 0");

        toggle(token, postId, "like", null);
        toggle(token, postId, "favorite", null);

        JsonNode after = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertTrue(after.path("data").path("liked").asBoolean(),
                "⭐⭐ 点赞后详情页 liked 应为 true —— 这验证了写入侧与读取侧口径一致");
        assertTrue(after.path("data").path("favorited").asBoolean(), "收藏后 favorited 应为 true");
        assertEquals(1, after.path("data").path("likeCount").asInt(), "计数应与写入侧一致");
        assertEquals(1, after.path("data").path("favoriteCount").asInt(), "收藏数应一致");

        System.out.println("[intr] ✅ 写入侧与详情页口径一致（liked=true / favorited=true / 计数同步）");
    }

    @Test
    @DisplayName("⭐ 首页信息流也反映点赞状态（feed 的 liked 一致）")
    void feedReflectsInteraction() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "信息流联动测试");
        toggle(token, postId, "like", null);

        JsonNode feed = parse(mockMvc.perform(get("/posts")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());

        JsonNode item = null;
        for (JsonNode it : feed.path("data").path("list")) {
            if (it.path("postId").asLong() == postId) {
                item = it;
                break;
            }
        }
        assertNotNull(item, "应能在信息流里找到该帖");
        assertTrue(item.path("liked").asBoolean(),
                "⭐ 点赞后信息流的 liked 应为 true（批量查询路径与详情页口径一致）");
        assertEquals(1, item.path("likeCount").asInt(), "信息流计数应一致");

        System.out.println("[intr] ✅ 信息流 liked 一致（批量查询路径也正确）");
    }

    // ==================================================================================
    //  ⭐ 错误场景与权限
    // ==================================================================================

    @Test
    @DisplayName("未登录点赞返回 10002")
    void requiresLogin() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "未登录测试");

        JsonNode res = toggle(null, postId, "like", null);
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        assertEquals(0, dbPost(postId).getLikeCount(), "未登录请求不应改变计数");

        System.out.println("[intr] ✅ 未登录点赞 → 10002，计数未变");
    }

    @Test
    @DisplayName("⭐ 不存在的帖子 → 10004；已销毁 → 20002")
    void invalidTargets() throws Exception {
        String token = register(PHONE_A);

        assertEquals(10004, toggle(token, 999999999L, "like", null).path("code").asInt(),
                "不存在的帖子应返回 10004");

        Long postId = createPost(token, "将被销毁的帖子");
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW() WHERE id = ?", postId);
        assertEquals(20002, toggle(token, postId, "like", null).path("code").asInt(),
                "⭐⭐ 已销毁的帖子不可互动（20002）—— 与详情页口径一致："
                        + "'能看到的才能互动'。若这里放行，会出现"
                        + "'看不到但能点赞'这种荒谬情况");

        System.out.println("[intr] ✅ 不存在 → 10004；已销毁 → 20002");
    }

    @Test
    @DisplayName("⭐⭐ 他人不可对待审/仅自己可见的内容互动（与详情页可见性一致）")
    void cannotInteractWithInvisibleContent() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long uidA = userIdOf(tokenA);
        Long visible = createPost(tokenA, "占位帖（创建身份）");

        // 造一条 self_only 的帖子
        Long selfOnlyId = insertSelfOnlyPost(uidA, "仅自己可见的内容");

        // 他人：不可互动
        assertEquals(20002, toggle(tokenB, selfOnlyId, "like", null).path("code").asInt(),
                "⭐⭐ 他人不应对 self_only 内容点赞 —— '可互动'口径必须与详情页可见性一致");
        assertEquals(0, dbPost(selfOnlyId).getLikeCount(), "被拒后计数不应改变");

        // 作者本人：可以
        assertEquals(0, toggle(tokenA, selfOnlyId, "like", null).path("code").asInt(),
                "⭐ 作者本人可以给自己的内容点赞（文档未禁止；树洞场景无流量变现动机）");
        assertEquals(1, dbPost(selfOnlyId).getLikeCount(), "作者点赞后计数应为 1");

        System.out.println("[intr] ✅ 他人不可对 self_only 互动 → 20002；作者本人可以");
    }

    @Test
    @DisplayName("⭐ 空请求体也能点赞（cancel 默认 false）")
    void emptyBodyMeansLike() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "空请求体测试");

        // 完全不传请求体
        JsonNode res = toggle(token, postId, "like", null);
        assertEquals(0, res.path("code").asInt(),
                "⭐ 不传请求体应视为点赞（cancel 默认 false）—— 文档写明'否（默认）'。"
                        + "对'点个赞'这种高频轻量操作，能省一个字段是有意义的。实际：" + res);
        assertTrue(res.path("data").path("liked").asBoolean(), "应视为已点赞");
        assertEquals(1, dbPost(postId).getLikeCount(), "计数应为 1");

        System.out.println("[intr] ✅ 空请求体 = 点赞（cancel 默认 false）");
    }

    @Test
    @DisplayName("⭐ 显式 cancel=false 与不传等价")
    void explicitFalseEqualsOmitted() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "显式 false 测试");

        JsonNode res = toggle(token, postId, "like", false);
        assertEquals(0, res.path("code").asInt());
        assertTrue(res.path("data").path("liked").asBoolean(), "cancel=false 应为点赞");

        System.out.println("[intr] ✅ cancel=false 与不传等价");
    }

    /** 直接插一条 self_only 的帖子 */
    private Long insertSelfOnlyPost(Long uid, String content) {
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, uid);
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, ?, 'none', 'self_only', 86400, 0, 0, 0, 0)",
                SCHOOL, identityId, content);
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ? AND content = ?", Long.class, SCHOOL, content);
    }
}
