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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 帖子「标题 + 正文」拆分验证（3.4.1 / 3.4.2 / 3.4.4 / 3.4.5 / 3.4.7）。
 *
 * <h2>守的线</h2>
 * <ol>
 *   <li><b>⭐ 标题在列表、详情、热门区都返回</b>（否则前端只能截正文当标题）</li>
 *   <li><b>⭐ 不传标题时由正文派生</b>（老客户端/第三方调用不炸，且列表永远有标题）</li>
 *   <li><b>⭐ 标题超 60 字被拒</b>（与 {@code post.title VARCHAR(60)} 一致）</li>
 *   <li><b>⭐ 标题可编辑</b>，且编辑后详情立刻反映</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostTitleApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String PHONE = "13990000701";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String PREFIX = "标题测试帖-";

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
        jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone = ?)", PHONE);
        jdbcTemplate.update("DELETE FROM `user` WHERE phone = ?", PHONE);
    }

    @Test
    @DisplayName("⭐ 标题在首页、详情、热门区都返回")
    void titleIsReturnedEverywhere() throws Exception {
        String token = register();
        String title = PREFIX + "这是标题";
        Long postId = createPost(token, title, PREFIX + "这是正文内容", null);

        // 详情
        JsonNode detail = parse(mockMvc.perform(get("/posts/" + postId)
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
        assertEquals(title, detail.path("data").path("title").asText(), "详情应返回标题：" + detail);

        // 首页列表
        JsonNode feed = parse(mockMvc.perform(get("/posts")
                .header("Authorization", "Bearer " + token)
                .param("school", SCHOOL)).andExpect(status().isOk()).andReturn());
        JsonNode item = findById(feed.path("data").path("list"), postId);
        assertTrue(item != null, "首页应包含该帖：" + feed);
        assertEquals(title, item.path("title").asText(), "列表应返回标题：" + item);

        // 热门区（右栏展示标题）
        JsonNode hot = parse(mockMvc.perform(get("/posts/hot")
                .header("Authorization", "Bearer " + token)
                .param("school", SCHOOL)).andExpect(status().isOk()).andReturn());
        JsonNode hotItem = findById(hot.path("data"), postId);
        assertTrue(hotItem != null, "热门区应包含该帖：" + hot);
        assertEquals(title, hotItem.path("title").asText(), "热门区应返回标题：" + hotItem);
    }

    @Test
    @DisplayName("⭐ 不传标题时由正文前 24 字派生（老客户端不致失败）")
    void titleIsDerivedFromContentWhenMissing() throws Exception {
        String token = register();
        String body = PREFIX + "正文里包含足够多的文字用来验证标题派生逻辑是否生效";
        Long postId = createPost(token, null, body, null);

        String dbTitle = jdbcTemplate.queryForObject(
                "SELECT title FROM post WHERE id = ?", String.class, postId);
        assertFalse(dbTitle == null || dbTitle.isBlank(), "标题不能为空");
        assertTrue(body.startsWith(dbTitle.replace("…", "")), "派生标题应是正文前缀：" + dbTitle);
        assertTrue(dbTitle.endsWith("…"), "截断的派生标题应带省略号：" + dbTitle);
    }

    @Test
    @DisplayName("⭐ 标题超过 60 字 → 10001")
    void tooLongTitleIsRejected() throws Exception {
        String token = register();
        String longTitle = "标".repeat(61);
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildCreateBody(longTitle, PREFIX + "正文", null)
                                .getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10001, res.path("code").asInt(), "超长标题应被拒：" + res);
    }

    @Test
    @DisplayName("⭐ 标题可编辑，且编辑后详情立即反映")
    void titleCanBeUpdated() throws Exception {
        String token = register();
        Long postId = createPost(token, PREFIX + "旧标题", PREFIX + "正文", null);

        String body = "{\"title\":\"" + PREFIX + "新标题\"}";
        JsonNode res = parse(mockMvc.perform(put("/posts/" + postId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "改标题应成功：" + res);

        JsonNode detail = parse(mockMvc.perform(get("/posts/" + postId)
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
        assertEquals(PREFIX + "新标题", detail.path("data").path("title").asText());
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

    private Long createPost(String token, String title, String content, String emotionTag) throws Exception {
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildCreateBody(title, content, emotionTag)
                                .getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "发帖应成功：" + res);
        return res.path("data").path("postId").asLong();
    }

    private String buildCreateBody(String title, String content, String emotionTag) {
        StringBuilder sb = new StringBuilder("{");
        if (title != null) {
            sb.append("\"title\":\"").append(title).append("\",");
        }
        sb.append("\"content\":\"").append(content).append("\",\"ttl\":86400");
        if (emotionTag != null) {
            sb.append(",\"emotionTag\":\"").append(emotionTag).append("\"");
        }
        return sb.append("}").toString();
    }

    private JsonNode findById(JsonNode array, Long id) {
        for (JsonNode n : array) {
            if (n.path("postId").asLong() == id) {
                return n;
            }
        }
        return null;
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
