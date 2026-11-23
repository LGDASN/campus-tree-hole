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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TTL 到期内容的可见性 —— "到点即消失"，不依赖定时销毁任务。
 *
 * <h2>为什么要单独测这条</h2>
 * 只靠 {@code status='destroyed'} 判断可见性时，**销毁任务停摆/延迟**就会让过期内容继续露在列表里
 * （本机把定时任务关掉时就是这样：{@code destroy_at} 已过、状态还是 published）。
 * 因此可见性必须同时看"是否到点"。
 *
 * <h2>守的线</h2>
 * <ol>
 *   <li><b>⭐ 到期的帖子不出现在首页/搜索</b></li>
 *   <li><b>⭐ 到期的帖子详情返回 20002</b>（连作者也不该看到）</li>
 *   <li><b>⭐ 到期的帖子从"常逛"与"收藏"里消失</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class TtlVisibilityApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String PHONE = "13990001101";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String PREFIX = "到期可见性测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("INSERT INTO school (name, enabled) VALUES (?, 1) "
                + "ON DUPLICATE KEY UPDATE enabled = 1", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ? OR title LIKE ?",
                Long.class, PREFIX + "%", PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM like_record WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_view WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        jdbcTemplate.update("DELETE FROM post_view WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone = ?)", PHONE);
        jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone = ?)", PHONE);
        jdbcTemplate.update("DELETE FROM `user` WHERE phone = ?", PHONE);
    }

    @Test
    @DisplayName("⭐⭐ TTL 到点（但状态还没改成 destroyed）→ 首页/搜索不再出现，详情 20002")
    void expiredPostDisappearsFromListsAndDetail() throws Exception {
        String token = register();
        Long postId = createPost(token, PREFIX + "一小时后消失");

        // 造数：把到期时间调到"刚刚过去"，模拟定时任务还没跑到
        jdbcTemplate.update("UPDATE post SET destroy_at = DATE_SUB(NOW(3), INTERVAL 1 MINUTE) WHERE id = ?", postId);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM post WHERE id = ?", String.class, postId);
        assertEquals("published", status, "前提：状态仍是 published（任务没跑）");

        // 首页
        JsonNode feed = parse(mockMvc.perform(get("/posts")
                .header("Authorization", "Bearer " + token)
                .param("school", SCHOOL)).andExpect(status().isOk()).andReturn());
        assertFalse(ids(feed.path("data").path("list")).contains(postId),
                "到期的帖子不能出现在首页：" + feed);

        // 搜索
        JsonNode search = parse(mockMvc.perform(get("/posts/search")
                .header("Authorization", "Bearer " + token)
                .param("school", SCHOOL)
                .param("keyword", PREFIX)).andExpect(status().isOk()).andReturn());
        assertFalse(ids(search.path("data").path("list")).contains(postId),
                "到期的帖子不能出现在搜索结果：" + search);

        // 详情（作者自己也不该看到）
        JsonNode detail = parse(mockMvc.perform(get("/posts/" + postId)
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
        assertEquals(20002, detail.path("code").asInt(), "到期后详情应 20002（含作者）：" + detail);
    }

    @Test
    @DisplayName("⭐ 到期的帖子从「常逛」与「收藏」里消失")
    void expiredPostLeavesRecentAndFavorites() throws Exception {
        String token = register();
        Long postId = createPost(token, PREFIX + "收藏后再到期");

        // 先让它进"常逛"（需要一次他人视角的详情；这里用同一账号收藏+浏览）
        mockMvc.perform(get("/posts/" + postId)
                .header("Authorization", "Bearer " + token)).andReturn();
        mockMvc.perform(post("/posts/" + postId + "/favorite")
                .header("Authorization", "Bearer " + token)).andReturn();

        // 未到期时应能看到
        assertTrue(favIds(token).contains(postId), "未到期时应出现在收藏");

        jdbcTemplate.update("UPDATE post SET destroy_at = DATE_SUB(NOW(3), INTERVAL 1 MINUTE) WHERE id = ?", postId);

        assertFalse(favIds(token).contains(postId), "到期后应从收藏消失");
        JsonNode recent = parse(mockMvc.perform(get("/user/recent-posts?size=20")
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
        assertFalse(ids(recent.path("data")).contains(postId), "到期后应从常逛消失");
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String register() throws Exception {
        String body = "{\"phone\":\"" + PHONE + "\",\"password\":\"" + PASSWORD + "\","
                + "\"school\":\"" + SCHOOL + "\",\"agreed\":true}";
        JsonNode res = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "注册应成功：" + res);
        return res.path("data").path("token").asText();
    }

    private Long createPost(String token, String content) throws Exception {
        String body = "{\"title\":\"" + content + "\",\"content\":\"" + content + "\",\"ttl\":3600}";
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "发帖应成功：" + res);
        return res.path("data").path("postId").asLong();
    }

    private List<Long> favIds(String token) throws Exception {
        JsonNode data = parse(mockMvc.perform(get("/user/favorites?size=20")
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn())
                .path("data").path("list");
        return ids(data);
    }

    private List<Long> ids(JsonNode list) {
        List<Long> ids = new ArrayList<>();
        list.forEach(n -> ids.add(n.path("postId").asLong()));
        return ids;
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
