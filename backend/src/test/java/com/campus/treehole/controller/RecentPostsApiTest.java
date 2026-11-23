package com.campus.treehole.controller;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "常逛的帖子"验证 —— {@code GET /user/recent-posts}（3.1.10）。
 *
 * <h2>守的五条线</h2>
 * <ol>
 *   <li><b>⭐ 浏览详情的副作用</b>：打开一次详情 → 记一次；<b>同一条刷新两次 → 计数 2、仍只有一行</b>
 *       （幂等靠 {@code uk_user_post} + {@code ON DUPLICATE KEY UPDATE}）</li>
 *   <li><b>⭐ 排序</b>：按浏览次数倒序（不是"最近浏览"），次数相同才看最近时间</li>
 *   <li><b>⭐⭐ 不可见内容必须过滤</b>：帖子被屏蔽后不能留在"常逛"里（点进去只会 20002）</li>
 *   <li><b>⭐ 作者自己浏览不计</b>（否则自己的帖子永远占满侧栏）</li>
 *   <li><b>⭐ 只有本人能看</b>：未登录 10002；响应里不含 {@code userId}</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class RecentPostsApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String PHONE = "13990000501";
    /** 第二个用户：真正"浏览"的人（作者本人的浏览不计入常逛） */
    private static final String PHONE_B = "13990000502";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String PREFIX = "常逛测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // 学校白名单：测试库可能没有这行，先确保存在（否则注册会因"学校不在白名单"被拒）
        jdbcTemplate.update(
                "INSERT INTO school (name, enabled) VALUES (?, 1) ON DUPLICATE KEY UPDATE enabled = 1",
                SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM post_view WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM like_record WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        jdbcTemplate.update("DELETE FROM post_view WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone IN (?,?))", PHONE, PHONE_B);
        jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone IN (?,?))", PHONE, PHONE_B);
        jdbcTemplate.update("DELETE FROM `user` WHERE phone IN (?,?)", PHONE, PHONE_B);
    }

    @Test
    @DisplayName("⭐ 打开详情会记一次浏览；重复打开只累加计数，不产生新行")
    void viewDetailRecordsOnceAndIsIdempotent() throws Exception {
        String author = register(PHONE);
        String viewer = register(PHONE_B);
        Long postId = createPost(author, PREFIX + "计次", 86400);

        // 连开两次详情（⭐ 必须是"别人"打开：作者本人的浏览按设计不记入常逛）
        openDetail(viewer, postId);
        openDetail(viewer, postId);

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM post_view WHERE post_id = ?", Integer.class, postId);
        assertEquals(1, rows, "同人同帖只应有一行（upsert）");
        Integer count = jdbcTemplate.queryForObject(
                "SELECT view_count FROM post_view WHERE post_id = ?", Integer.class, postId);
        assertEquals(2, count, "开了两次就应该记 2 次");
    }

    @Test
    @DisplayName("⭐⭐ 常逛列表按浏览次数倒序（次数相同才按最近时间）")
    void listOrdersByViewCountDesc() throws Exception {
        String author = register(PHONE);
        String viewer = register(PHONE_B);
        Long once = createPost(author, PREFIX + "一次", 86400);
        Long thrice = createPost(author, PREFIX + "三次", 86400);
        openDetail(viewer, once);
        for (int i = 0; i < 3; i++) {
            openDetail(viewer, thrice);
        }

        JsonNode res = recent(viewer);
        assertEquals(0, res.path("code").asInt(), "接口应成功：" + res);
        JsonNode list = res.path("data");
        assertTrue(list.size() >= 2, "至少两条：" + list);
        assertEquals(thrice, list.get(0).path("postId").asLong(), "去过 3 次的应排第一：" + list);
        assertEquals(3, list.get(0).path("viewCount").asInt());
        assertEquals(once, list.get(1).path("postId").asLong());
    }

    @Test
    @DisplayName("⭐⭐ 帖子被屏蔽后不再出现在常逛里（避免点进去 20002）")
    void blockedPostDisappearsFromList() throws Exception {
        String author = register(PHONE);
        String viewer = register(PHONE_B);
        Long postId = createPost(author, PREFIX + "会被屏蔽", 86400);
        openDetail(viewer, postId);
        assertTrue(titles(viewer).contains(postId), "先在列表里");

        // 模拟审核员屏蔽（真实处置在 AuditDirectDispositionApiTest 里已覆盖）
        jdbcTemplate.update("UPDATE post SET status='blocked', destroy_at=NULL WHERE id = ?", postId);

        assertFalse(titles(viewer).contains(postId), "屏蔽后必须从常逛里消失：" + titles(viewer));
    }

    @Test
    @DisplayName("⭐ 作者浏览自己的帖子不计入常逛")
    void authorViewIsNotRecorded() throws Exception {
        String token = register(PHONE);
        Long postId = createPost(token, PREFIX + "自己的帖子", 86400);
        openDetail(token, postId);

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM post_view WHERE post_id = ?", Integer.class, postId);
        assertEquals(0, rows, "作者自己的浏览不该记入常逛");
        assertFalse(titles(token).contains(postId));
    }

    @Test
    @DisplayName("⭐ 未登录 → 10002；响应不含 userId")
    void requiresLoginAndLeaksNoUserId() throws Exception {
        JsonNode anon = parse(mockMvc.perform(get("/user/recent-posts"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, anon.path("code").asInt(), "未登录应 10002：" + anon);

        String author = register(PHONE);
        String viewer = register(PHONE_B);
        Long postId = createPost(author, PREFIX + "字段检查", 86400);
        openDetail(viewer, postId);
        JsonNode res = recent(viewer);
        assertFalse(res.path("data").get(0).has("userId"), "常逛列表不得出现 userId");
        assertEquals(PREFIX + "字段检查", res.path("data").get(0).path("contentSnippet").asText());
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String register(String phone) throws Exception {
        String body = "{\"phone\":\"" + phone + "\",\"password\":\"" + PASSWORD + "\","
                + "\"school\":\"" + SCHOOL + "\",\"agreed\":true}";
        JsonNode res = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "注册应成功：" + res);
        return res.path("data").path("token").asText();
    }

    private Long createPost(String token, String content, int ttl) throws Exception {
        String body = "{\"content\":\"" + content + "\",\"ttl\":" + ttl + "}";
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "发帖应成功：" + res);
        return res.path("data").path("postId").asLong();
    }

    private void openDetail(String token, Long postId) throws Exception {
        parse(mockMvc.perform(get("/posts/" + postId)
                .header("Authorization", "Bearer " + token)).andReturn());
    }

    private JsonNode recent(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/recent-posts?size=10")
                .header("Authorization", "Bearer " + token)).andReturn());
    }

    private List<Long> titles(String token) throws Exception {
        JsonNode list = recent(token).path("data");
        List<Long> ids = new java.util.ArrayList<>();
        list.forEach(n -> ids.add(n.path("postId").asLong()));
        return ids;
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
