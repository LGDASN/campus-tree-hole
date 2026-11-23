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
 * 首页右栏验证 —— 热门帖子 {@code GET /posts/hot}（3.4.7）与热门话题 {@code GET /posts/topics}（3.4.8）。
 *
 * <h2>守的线</h2>
 * <ol>
 *   <li><b>⭐ 热门的排序口径</b>：点赞×3 + 评论×2 + 收藏×1（不是"最新"）</li>
 *   <li><b>⭐⭐ 可见性同列表</b>：被屏蔽的帖子必须从热门里消失</li>
 *   <li><b>⭐ 话题排除 {@code none}</b>："未标注"不是一个话题</li>
 *   <li><b>⭐ 游客必须传 school</b>（{@code 10001}），否则无法确定围墙</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class HomeRailApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String AUTHOR = "13990000601";
    private static final String READER = "13990000602";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String PREFIX = "右栏测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("INSERT INTO school (name, enabled) VALUES (?, 1) "
                + "ON DUPLICATE KEY UPDATE enabled = 1", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, PREFIX + "%");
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
        for (String phone : List.of(AUTHOR, READER)) {
            jdbcTemplate.update("DELETE FROM post_view WHERE user_id IN "
                    + "(SELECT id FROM `user` WHERE phone = ?)", phone);
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id IN "
                    + "(SELECT id FROM `user` WHERE phone = ?)", phone);
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                    + "(SELECT id FROM `user` WHERE phone = ?)", phone);
            jdbcTemplate.update("DELETE FROM `user` WHERE phone = ?", phone);
        }
    }

    @Test
    @DisplayName("⭐ 热门按互动量加权排序（点赞×3 + 评论×2），而不是按最新")
    void hotOrdersByEngagement() throws Exception {
        String author = register(AUTHOR);
        String reader = register(READER);
        Long quiet = createPost(author, PREFIX + "无人理", null);
        Long lively = createPost(author, PREFIX + "有互动", null);

        like(reader, lively);
        comment(reader, lively, "第一条评论");
        comment(reader, lively, "第二条评论");

        JsonNode res = hot(reader);
        assertEquals(0, res.path("code").asInt(), "热门接口应成功：" + res);
        List<Long> ids = ids(res);
        assertTrue(ids.contains(lively), "有互动的帖子应进热门：" + ids);
        assertTrue(ids.indexOf(lively) < (ids.contains(quiet) ? ids.indexOf(quiet) : Integer.MAX_VALUE),
                "互动多的必须排在前面：" + ids);
    }

    @Test
    @DisplayName("⭐⭐ 被屏蔽的帖子从热门中消失（与列表同一套可见性）")
    void blockedPostLeavesHot() throws Exception {
        String author = register(AUTHOR);
        String reader = register(READER);
        Long postId = createPost(author, PREFIX + "会被屏蔽", null);
        like(reader, postId);
        comment(reader, postId, "评论一下");
        assertTrue(ids(hot(reader)).contains(postId), "先应该在热门里");

        jdbcTemplate.update("UPDATE post SET status='blocked', destroy_at=NULL WHERE id = ?", postId);
        assertFalse(ids(hot(reader)).contains(postId), "屏蔽后必须从热门消失");
    }

    @Test
    @DisplayName("⭐ 热门话题按帖子数倒序，且排除 none（未标注不是话题）")
    void topicsExcludeNoneAndOrderByCount() throws Exception {
        String author = register(AUTHOR);
        createPost(author, PREFIX + "求助1", "help");
        createPost(author, PREFIX + "求助2", "help");
        createPost(author, PREFIX + "生气1", "angry");
        createPost(author, PREFIX + "没标签", null);

        JsonNode res = parse(mockMvc.perform(get("/posts/topics")
                .param("school", SCHOOL)).andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "话题接口应成功：" + res);

        List<String> tags = new ArrayList<>();
        res.path("data").forEach(n -> tags.add(n.path("tag").asText()));
        assertTrue(tags.contains("help"), "应包含 help：" + tags);
        assertTrue(tags.contains("angry"), "应包含 angry：" + tags);
        assertFalse(tags.contains("none"), "绝不能把未标注当成话题：" + tags);
        assertEquals("help", tags.get(0), "help 有 2 条，应排第一：" + tags);
        assertEquals("求助", res.path("data").get(0).path("label").asText(), "label 由后端给中文名");
    }

    @Test
    @DisplayName("⭐ 游客不传 school → 10001（两个接口一致）")
    void guestWithoutSchoolIsRejected() throws Exception {
        for (String path : List.of("/posts/hot", "/posts/topics")) {
            JsonNode res = parse(mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn());
            assertEquals(10001, res.path("code").asInt(), path + " 未登录且未传 school 应 10001：" + res);
        }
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

    private Long createPost(String token, String content, String emotionTag) throws Exception {
        String body = "{\"content\":\"" + content + "\",\"ttl\":86400"
                + (emotionTag == null ? "" : ",\"emotionTag\":\"" + emotionTag + "\"") + "}";
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "发帖应成功：" + res);
        return res.path("data").path("postId").asLong();
    }

    private void like(String token, Long postId) throws Exception {
        mockMvc.perform(post("/posts/" + postId + "/like")
                .header("Authorization", "Bearer " + token)).andReturn();
    }

    private void comment(String token, Long postId, String content) throws Exception {
        String body = "{\"content\":\"" + content + "\"}";
        mockMvc.perform(post("/posts/" + postId + "/comments")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes(StandardCharsets.UTF_8))).andReturn();
    }

    private JsonNode hot(String token) throws Exception {
        return parse(mockMvc.perform(get("/posts/hot")
                .header("Authorization", "Bearer " + token)
                .param("school", SCHOOL)).andExpect(status().isOk()).andReturn());
    }

    private List<Long> ids(JsonNode res) {
        List<Long> list = new ArrayList<>();
        res.path("data").forEach(n -> list.add(n.path("postId").asLong()));
        return list;
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
