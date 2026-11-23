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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 话题运营验证 —— 用户端榜（3.4.8）+ 管理端 CRUD（3.11.x）。
 *
 * <h2>守的线</h2>
 * <ol>
 *   <li><b>⭐⭐ 删除前必须检测"话题下是否还有帖子"</b>：有 → 拒绝并提示改为隐藏</li>
 *   <li><b>⭐ 隐藏（enabled=false）后用户端不再展示</b>，但数据与关联保留</li>
 *   <li><b>⭐ 用户端榜按排序权重倒序，且计数限定本校</b></li>
 *   <li><b>⭐ 权限</b>：非管理员调管理端接口 → {@code 10003}</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class TopicAdminApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String AUTHOR = "13990000901";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String PREFIX = "话题测试帖-";
    private static final String ADMIN_PHONE = "13800000001";
    private static final String ADMIN_PASSWORD = "admin123";
    private static final String USER_PHONE = "13800000003";
    private static final String USER_PASSWORD = "test1234";

    private final List<String> createdCodes = new ArrayList<>();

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
        // 清理本测试建的话题（含上次异常退出的残留）
        jdbcTemplate.update("DELETE FROM topic WHERE code LIKE 't-%'");
        jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone = ?)", AUTHOR);
        jdbcTemplate.update("DELETE FROM `user` WHERE phone = ?", AUTHOR);
    }

    @Test
    @DisplayName("⭐⭐ 话题下仍有帖子时禁止删除，提示改为隐藏")
    void deleteIsRejectedWhenTopicHasPosts() throws Exception {
        String admin = login(ADMIN_PHONE, ADMIN_PASSWORD);
        String author = register(AUTHOR);
        // 话题绑定 help，并有 1 条 help 帖子 → 不允许删除
        Long topicId = createTopic(admin, "t-help-" + System.nanoTime(), "求助话题", "help");
        createPost(author, "求助：这是话题删除校验用的帖子", "help");

        JsonNode res = parse(mockMvc.perform(delete("/admin/topics/" + topicId)
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk()).andReturn());
        assertEquals(10001, res.path("code").asInt(), "有帖子时应拒绝删除：" + res);
        assertTrue(res.path("message").asText().contains("仍有"), "提示应说明还有帖子：" + res);

        // 话题仍在（未被删）
        Integer alive = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM topic WHERE id = ? AND deleted_at IS NULL", Integer.class, topicId);
        assertEquals(1, alive, "被拒绝的删除不能真的删掉话题");
    }

    @Test
    @DisplayName("⭐ 无帖子的话题可删除；隐藏后用户端不再展示")
    void deleteWorksWhenEmptyAndHideRemovesFromPublic() throws Exception {
        String admin = login(ADMIN_PHONE, ADMIN_PASSWORD);
        String code = "t-empty-" + System.nanoTime();
        // 纯展示话题（不绑定标签）→ 没有帖子 → 可删
        Long topicId = createTopic(admin, code, "纯展示话题", null);

        // 用户端应能看到（enabled=true）
        assertTrue(publicCodes(admin).contains(code), "新建且启用的话题应出现在用户端榜");

        // 隐藏 → 用户端消失，但管理端仍在
        JsonNode hide = parse(mockMvc.perform(put("/admin/topics/" + topicId)
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, hide.path("code").asInt(), "隐藏应成功：" + hide);
        assertFalse(publicCodes(admin).contains(code), "隐藏后用户端不应展示");
        assertTrue(adminCodes(admin).contains(code), "管理端仍应看到（数据保留）");

        // 删除（无帖子，允许）
        JsonNode del = parse(mockMvc.perform(delete("/admin/topics/" + topicId)
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk()).andReturn());
        assertEquals(0, del.path("code").asInt(), "空话题应可删除：" + del);
        assertFalse(adminCodes(admin).contains(code), "删除后管理端也不应再出现");
    }

    @Test
    @DisplayName("⭐ 用户端榜按排序权重倒序，且计数只算本校")
    void publicListIsOrderedAndSchoolScoped() throws Exception {
        String admin = login(ADMIN_PHONE, ADMIN_PASSWORD);
        String author = register(AUTHOR);
        String codeA = "t-hi-" + System.nanoTime();
        String codeB = "t-lo-" + System.nanoTime();
        createTopicWithSort(admin, codeA, "高权重话题", "help", 999);
        createTopicWithSort(admin, codeB, "低权重话题", "sad", 1);

        // 本校 1 条 help 帖子
        createPost(author, "求助：本校一条 help 帖子", "help");

        JsonNode list = parse(mockMvc.perform(get("/posts/topics")
                        .header("Authorization", "Bearer " + author)
                        .param("school", SCHOOL)
                        .param("size", "20")).andExpect(status().isOk()).andReturn())
                .path("data");
        List<String> codes = new ArrayList<>();
        list.forEach(n -> codes.add(n.path("tag").asText()));
        assertTrue(codes.indexOf(codeA) < codes.indexOf(codeB), "权重大的应排前面：" + codes);

        Long count = null;
        for (JsonNode n : list) {
            if (codeA.equals(n.path("tag").asText())) {
                count = n.path("count").asLong();
            }
        }
        assertEquals(1L, count, "计数应是本校该标签的帖子数：" + list);
    }

    @Test
    @DisplayName("⭐ 非管理员调管理端话题接口 → 10003")
    void normalUserCannotManageTopics() throws Exception {
        String user = login(USER_PHONE, USER_PASSWORD);
        JsonNode res = parse(mockMvc.perform(get("/admin/topics")
                .header("Authorization", "Bearer " + user)).andExpect(status().isOk()).andReturn());
        assertEquals(10003, res.path("code").asInt(), "普通用户应被拒：" + res);
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String login(String phone, String password) throws Exception {
        String body = "{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}";
        JsonNode res = parse(mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "登录应成功：" + res);
        return res.path("data").path("token").asText();
    }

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

    private Long createTopic(String admin, String code, String name, String emotionTag) throws Exception {
        return createTopicWithSort(admin, code, name, emotionTag, 0);
    }

    private Long createTopicWithSort(String admin, String code, String name,
                                     String emotionTag, int sortOrder) throws Exception {
        StringBuilder sb = new StringBuilder("{\"code\":\"").append(code)
                .append("\",\"name\":\"").append(name).append("\",\"sortOrder\":").append(sortOrder)
                .append(",\"enabled\":true");
        if (emotionTag != null) {
            sb.append(",\"emotionTag\":\"").append(emotionTag).append("\"");
        }
        sb.append("}");
        JsonNode res = parse(mockMvc.perform(post("/admin/topics")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sb.toString().getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "建话题应成功：" + res);
        return res.path("data").path("id").asLong();
    }

    private Long createPost(String token, String content, String emotionTag) throws Exception {
        String body = "{\"title\":\"" + content + "\",\"content\":\"" + PREFIX + content
                + "\",\"ttl\":86400,\"emotionTag\":\"" + emotionTag + "\"}";
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "发帖应成功：" + res);
        return res.path("data").path("postId").asLong();
    }

    private List<String> publicCodes(String token) throws Exception {
        JsonNode data = parse(mockMvc.perform(get("/posts/topics")
                        .header("Authorization", "Bearer " + token)
                        .param("school", SCHOOL)
                        .param("size", "20")).andExpect(status().isOk()).andReturn())
                .path("data");
        List<String> codes = new ArrayList<>();
        data.forEach(n -> codes.add(n.path("tag").asText()));
        return codes;
    }

    private List<String> adminCodes(String token) throws Exception {
        JsonNode data = parse(mockMvc.perform(get("/admin/topics")
                        .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn())
                .path("data");
        List<String> codes = new ArrayList<>();
        data.forEach(n -> codes.add(n.path("code").asText()));
        return codes;
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
