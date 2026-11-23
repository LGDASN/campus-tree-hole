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
 * 个人主页数据验证 —— 统计字段（3.1.4）+「我点赞的帖子」（3.1.11）。
 *
 * <h2>守的线</h2>
 * <ol>
 *   <li><b>⭐ 获赞 = 自己所有帖子 like_count 之和</b>（不是 like_record 的行数）</li>
 *   <li><b>⭐ 点赞数 = 我点出去的赞</b>，且 `/user/liked` 能列出来（带标题）</li>
 *   <li><b>⭐⭐ 点赞列表同样过滤不可见内容</b>（帖子被屏蔽后必须消失）</li>
 *   <li><b>⭐ 只有本人能看</b>：未登录 10002</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserProfileStatsApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String AUTHOR = "13990000801";
    private static final String LIKER = "13990000802";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String PREFIX = "主页统计测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("INSERT INTO school (name, enabled) VALUES (?, 1) "
                + "ON DUPLICATE KEY UPDATE enabled = 1", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ? OR title LIKE ?",
                Long.class, PREFIX + "%", PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM like_record WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_view WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        for (String phone : List.of(AUTHOR, LIKER)) {
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id IN "
                    + "(SELECT id FROM `user` WHERE phone = ?)", phone);
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                    + "(SELECT id FROM `user` WHERE phone = ?)", phone);
            jdbcTemplate.update("DELETE FROM `user` WHERE phone = ?", phone);
        }
    }

    @Test
    @DisplayName("⭐ 获赞 = 自己帖子 like_count 之和；点赞数 = 我点出去的赞")
    void statsCountReceivedAndGivenLikes() throws Exception {
        String author = register(AUTHOR);
        String liker = register(LIKER);
        Long p1 = createPost(author, PREFIX + "第一篇");
        Long p2 = createPost(author, PREFIX + "第二篇");

        like(liker, p1);
        like(liker, p2);

        JsonNode authorMe = me(author);
        assertEquals(2, authorMe.path("data").path("postCount").asLong(), "作者发帖数：" + authorMe);
        assertEquals(2, authorMe.path("data").path("likeReceived").asLong(),
                "⭐ 获赞应是别人给他帖子的 2 个赞：" + authorMe);

        JsonNode likerMe = me(liker);
        assertEquals(2, likerMe.path("data").path("likedCount").asLong(),
                "⭐ 点赞数应是我点出去的赞：" + likerMe);
        assertEquals(0, likerMe.path("data").path("likeReceived").asLong(),
                "我没发帖，获赞应为 0：" + likerMe);

        // 我点赞的帖子列表：应含两条，且带标题
        JsonNode liked = parse(mockMvc.perform(get("/user/liked")
                .header("Authorization", "Bearer " + liker)).andExpect(status().isOk()).andReturn());
        assertEquals(0, liked.path("code").asInt(), "点赞列表应成功：" + liked);
        List<Long> ids = ids(liked.path("data").path("list"));
        assertTrue(ids.contains(p1) && ids.contains(p2), "两条都应出现：" + ids);
        // ⭐ 顺序是"点赞时间倒序"：最后点赞的排第一（游标用 like_record.id，见 3.1.11 说明）
        assertEquals(PREFIX + "第二篇", liked.path("data").path("list").get(0).path("title").asText(),
                "列表项要带标题（卡片展示用），且按点赞时间倒序");
    }

    @Test
    @DisplayName("⭐⭐ 点赞列表过滤不可见内容（帖子被屏蔽后消失）")
    void likedListHidesBlockedPosts() throws Exception {
        String author = register(AUTHOR);
        String liker = register(LIKER);
        Long postId = createPost(author, PREFIX + "会被屏蔽");
        like(liker, postId);

        assertTrue(ids(likedList(liker)).contains(postId), "先应出现在点赞列表");

        jdbcTemplate.update("UPDATE post SET status='blocked', destroy_at=NULL WHERE id = ?", postId);
        assertFalse(ids(likedList(liker)).contains(postId),
                "屏蔽后必须从点赞列表消失（否则点进去是 20002）");
    }

    @Test
    @DisplayName("⭐ 未登录访问点赞列表 → 10002；joinedAt 有值")
    void requiresLoginAndExposesJoinedAt() throws Exception {
        JsonNode anon = parse(mockMvc.perform(get("/user/liked"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, anon.path("code").asInt(), "未登录应 10002：" + anon);

        String token = register(AUTHOR);
        JsonNode me = me(token);
        assertTrue(me.path("data").has("joinedAt"), "应返回加入时间：" + me);
        assertEquals(SCHOOL, me.path("data").path("school").asText());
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

    private Long createPost(String token, String content) throws Exception {
        String body = "{\"title\":\"" + content + "\",\"content\":\"" + content + "\",\"ttl\":86400}";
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

    private JsonNode me(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me")
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
    }

    private JsonNode likedList(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/liked")
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn())
                .path("data").path("list");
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
