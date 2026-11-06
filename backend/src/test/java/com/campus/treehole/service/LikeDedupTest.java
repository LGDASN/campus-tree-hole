package com.campus.treehole.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 点赞 / 收藏的<b>幂等去重</b>—— 《开发流程文档.md》阶段三任务 11。
 *
 * <h2>为什么这个测试必须存在</h2>
 *
 * <p>点赞是<b>用户最容易连点</b>的操作（网络慢时尤其），而计数字段一旦被重复 +1，
 * <b>就永久失真</b>：接口始终返回"成功"，页面上的数字却和事实对不上，
 * <b>只有对账时才会发现</b>。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐ 重复点赞只算一次</b>（记录唯一 + 计数只 +1）</li>
 *   <li><b>⭐⭐ 并发点赞不丢更新</b>（10 线程同时点 → 恰好 1 条记录）</li>
 *   <li><b>⭐ 取消点赞计数正确回退</b>（且不会变负数）</li>
 *   <li><b>⭐ 点赞与收藏互不干扰</b>（同一张表靠 type 区分）</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class LikeDedupTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_AUTHOR = "13990000321";
    private static final String PHONE_LIKER = "13990000322";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "点赞去重测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM like_record WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String register(String phone) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
    }

    private Long createPost(String token) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + "用于验证重复点赞不会让计数失真"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /** 点赞（cancel=false）或取消（cancel=true） */
    private JsonNode like(String token, Long postId, boolean cancel) throws Exception {
        var req = post("/posts/" + postId + "/like")
                .header("Authorization", "Bearer " + token);
        if (cancel) {
            req = req.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("cancel", true)));
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode favorite(String token, Long postId, boolean cancel) throws Exception {
        var req = post("/posts/" + postId + "/favorite")
                .header("Authorization", "Bearer " + token);
        if (cancel) {
            req = req.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("cancel", true)));
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private long recordCount(Long postId, String type) {
        Long c = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM like_record WHERE target_type='post' AND target_id = ? "
                        + "AND type = ?", Long.class, postId, type);
        return c == null ? 0 : c;
    }

    private int countColumn(Long postId, String column) {
        Integer v = jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM post WHERE id = ?", Integer.class, postId);
        return v == null ? -1 : v;
    }

    // ==================================================================================
    //  ⭐⭐ 重复点赞只算一次
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 同一个人连点 5 次：只有 1 条记录，like_count 只 +1")
    void repeatedLikeCountsOnce() throws Exception {
        String author = register(PHONE_AUTHOR);
        Long postId = createPost(author);
        String liker = register(PHONE_LIKER);

        for (int i = 1; i <= 5; i++) {
            JsonNode res = like(liker, postId, false);
            assertEquals(0, res.path("code").asInt(),
                    "第 " + i + " 次点赞应**成功**（幂等）——用户连点是常见误操作，"
                            + "报错只会让人困惑");
            assertEquals(1, res.path("data").path("likeCount").asInt(),
                    "第 " + i + " 次点赞后计数应恒为 1，实际："
                            + res.path("data").path("likeCount").asInt());
        }

        assertEquals(1, recordCount(postId, "like"),
                "⭐⭐ 5 次点赞只应有 **1 条** like_record（唯一索引 uk_user_target_type 兜底）");
        assertEquals(1, countColumn(postId, "like_count"),
                "⭐⭐ 计数只 +1 —— 若不做幂等判断，重复点赞会再次 +1，"
                        + "**计数与实际记录数永久不一致**，而接口依然返回成功");

        System.out.println("[like] ✅ 连点 5 次：记录 1 条，like_count=1");
    }

    @Test
    @DisplayName("⭐ 取消点赞后计数回退，再点赞重新生效")
    void likeCancelAndRedo() throws Exception {
        String author = register(PHONE_AUTHOR);
        Long postId = createPost(author);
        String liker = register(PHONE_LIKER);

        assertEquals(1, like(liker, postId, false).path("data").path("likeCount").asInt(), "点赞 → 1");
        assertEquals(1, recordCount(postId, "like"), "记录应为 1 条");

        assertEquals(0, like(liker, postId, true).path("data").path("likeCount").asInt(), "取消 → 0");
        assertEquals(0, recordCount(postId, "like"), "记录应被删除");

        // ⭐ 重复取消：幂等，不报错、计数不变（且不会变负数）
        assertEquals(0, like(liker, postId, true).path("data").path("likeCount").asInt(),
                "⭐ 重复取消应幂等（计数保持 0，**不会变成 -1** —— "
                        + "前端展示「-1 个赞」是明显的 bug 观感）");

        // ⭐ 再次点赞仍然生效
        assertEquals(1, like(liker, postId, false).path("data").path("likeCount").asInt(),
                "⭐ 取消后再点赞应重新 +1（不是「点过就不算了」）");
        assertEquals(1, countColumn(postId, "like_count"));

        System.out.println("[like] ✅ 取消回退：1 → 0 → 0 → 1（重复取消不会变负数）");
    }

    // ==================================================================================
    //  ⭐⭐ 并发点赞不丢更新
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 同一个人 10 线程并发点赞：只有 1 条记录")
    void concurrentLikeFromSameUser() throws Exception {
        String author = register(PHONE_AUTHOR);
        Long postId = createPost(author);
        String liker = register(PHONE_LIKER);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger ok = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    JsonNode r = like(liker, postId, false);
                    if (r.path("code").asInt() == 0) {
                        ok.incrementAndGet();
                    }
                } catch (Exception ignored) {
                    // 计入失败，由最终断言体现
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "并发请求应在 60 秒内完成");
        pool.shutdown();

        assertEquals(threads, ok.get(),
                "⭐⭐ 并发下每一次点赞都应返回成功（命中唯一索引属于**幂等成功**，不是错误）");
        assertEquals(1, recordCount(postId, "like"),
                "⭐⭐ 10 个并发请求只能产生 **1 条**记录 —— 唯一索引是最后的防线，"
                        + "应用层的「先查后插」在并发下必然漏");

        int likeCount = countColumn(postId, "like_count");
        assertEquals(1, likeCount,
                "⭐⭐ 计数必须恰好为 1 —— 用「查出旧值 + 1 写回」在并发下会**丢更新**，"
                        + "这里必须靠**数据库原子自增**。实际：" + likeCount);

        System.out.println("[like] ✅ 并发 10 线程：记录 1 条，like_count=" + likeCount);
    }

    @Test
    @DisplayName("⭐ 多个用户各点一次：计数 = 用户数")
    void differentUsersCountSeparately() throws Exception {
        String author = register(PHONE_AUTHOR);
        Long postId = createPost(author);

        String[] phones = {"13990000323", "13990000324", "13990000325"};
        int expected = 0;
        for (String phone : phones) {
            String token = register(phone);
            expected++;
            JsonNode res = like(token, postId, false);
            assertEquals(expected, res.path("data").path("likeCount").asInt(),
                    "第 " + expected + " 个用户点赞后计数应为 " + expected);
        }
        assertEquals(3, recordCount(postId, "like"), "3 个不同用户 → 3 条记录");
        assertEquals(3, countColumn(postId, "like_count"), "计数 = 3");

        System.out.println("[like] ✅ 多用户：3 人点赞 → 记录 3 条、计数 3");
    }

    // ==================================================================================
    //  ⭐ 点赞与收藏互不干扰
    // ==================================================================================

    @Test
    @DisplayName("⭐ 点赞与收藏共用 like_record，靠 type 区分且互不干扰")
    void likeAndFavoriteAreIndependent() throws Exception {
        String author = register(PHONE_AUTHOR);
        Long postId = createPost(author);
        String liker = register(PHONE_LIKER);

        like(liker, postId, false);
        favorite(liker, postId, false);

        assertEquals(1, recordCount(postId, "like"), "应有 1 条 like 记录");
        assertEquals(1, recordCount(postId, "favorite"), "应有 1 条 favorite 记录");
        assertEquals(1, countColumn(postId, "like_count"), "like_count=1");
        assertEquals(1, countColumn(postId, "favorite_count"), "favorite_count=1");

        // ⭐ 取消收藏不影响点赞
        favorite(liker, postId, true);
        assertEquals(0, recordCount(postId, "favorite"), "收藏记录已删");
        assertEquals(1, recordCount(postId, "like"),
                "⭐⭐ 取消收藏**不该**影响点赞 —— 两者同表不同 type，"
                        + "若 SQL 漏了 type 条件，会把点赞记录一起删掉（**且不报错**）");
        assertEquals(1, countColumn(postId, "like_count"), "like_count 仍为 1");
        assertEquals(0, countColumn(postId, "favorite_count"), "favorite_count 回退为 0");

        System.out.println("[like] ✅ 互不干扰：取消收藏后 like 记录与计数均保留");
    }
}
