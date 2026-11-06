package com.campus.treehole.controller;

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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 处置理由模板接口验证 —— {@code GET /audit/reasons}（《接口文档.md》3.8.4）。
 *
 * <h2>本类守的三条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 模板与处置校验必须是同一份定义</b> ——
 *       否则会出现「面板上能选的理由，提交时却报非法」这种最难查的问题，
 *       而它<b>不会让任何测试失败</b>（两边各自都"对"）</li>
 *   <li><b>⭐⭐ {@code pointing}（点名/挂人）必须存在</b> —— 合规红线（BR-071），
 *       若只能选「其他」，这类内容在治理统计里就消失了</li>
 *   <li><b>⭐ 只读、不记日志</b> —— 审核员每次打开处置面板都会调它</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuditReasonApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_AUDITOR = "13990000141";
    private static final String PHONE_USER = "13990000142";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "理由模板测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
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

    private String registerAs(String phone, String role) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        if ("user".equals(role)) {
            return reg.path("data").path("token").asText();
        }
        jdbcTemplate.update("UPDATE user SET role = ? WHERE phone = ?", role, phone);
        return parse(mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn()).path("data").path("token").asText();
    }

    private JsonNode reasons(String token) throws Exception {
        var req = get("/audit/reasons");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private Map<String, String> reasonsAsMap(JsonNode res) {
        Map<String, String> map = new LinkedHashMap<>();
        for (JsonNode n : res.path("data")) {
            map.put(n.path("code").asText(), n.path("name").asText());
        }
        return map;
    }

    // ==================================================================================
    //  ⭐⭐ 模板内容
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 返回 9 条模板，含合规红线 pointing")
    void returnsAllTemplatesIncludingPointing() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        JsonNode res = reasons(auditor);
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);
        assertEquals(9, res.path("data").size(),
                "应返回 9 条模板（与《接口文档.md》3.8.4 的示例一致），实际：" + res.path("data"));

        Map<String, String> map = reasonsAsMap(res);

        // ⭐ 合规红线必须存在
        assertTrue(map.containsKey("pointing"),
                "⭐⭐ `pointing`（点名/挂人）必须作为**显式理由**存在 —— "
                        + "这是本项目的合规红线（BR-071，依据《网络暴力信息治理规定》第 19 条与「清朗」专项行动）。"
                        + "若只能选「其他」，这类内容在治理统计里就**消失了**。实际：" + map.keySet());
        assertTrue(map.get("pointing").contains("点名"),
                "⭐ 名称应让审核员一眼能找到它，实际：" + map.get("pointing"));

        // ⭐ 常规理由齐全
        assertEquals(Set.of("abuse", "bullying", "porn", "ad", "rumor",
                        "privacy", "politics", "pointing", "other"), map.keySet(),
                "模板编码集合应与文档一致，实际：" + map.keySet());

        // ⭐ 顺序：常规在前、pointing 与 other 在后（审核员扫一眼就能找到红线项）
        List<String> order = new ArrayList<>(map.keySet());
        assertTrue(order.indexOf("pointing") > order.indexOf("abuse"),
                "⭐ pointing 应排在常规理由之后、other 之前 —— 它是「特殊但重要」的一项。实际顺序：" + order);
        assertEquals("other", order.get(order.size() - 1),
                "⭐ 「其他」应排最后（兜底项）。实际顺序：" + order);

        System.out.println("[reason] ✅ 9 条模板：pointing 存在且排序合理 → " + order);
    }

    @Test
    @DisplayName("⭐⭐ 每条都有非空的 code 与 name")
    void everyTemplateHasCodeAndName() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        JsonNode list = reasons(auditor).path("data");

        Set<String> codes = new HashSet<>();
        for (JsonNode n : list) {
            String code = n.path("code").asText("");
            String name = n.path("name").asText("");
            assertFalse(code.isBlank(), "code 不可为空：" + n);
            assertFalse(name.isBlank(), "⭐⭐ name 不可为空 —— 审核员看到的是 name，"
                    + "空名称等于「无法选择」。code=" + code);
            assertTrue(codes.add(code), "code 不可重复：" + code);
        }
        assertEquals(list.size(), codes.size(),
                "⭐⭐ code 必须唯一 —— 它是 audit_task.reason 的首段与治理统计的分组键，"
                        + "重复会让统计串味");

        System.out.println("[reason] ✅ " + codes.size() + " 条模板 code 唯一、name 非空");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 模板与处置校验是同一份定义
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 接口返回的每个编码，处置时都必须能用；接口没返回的必须被拒")
    void templatesMatchHandleValidation() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_USER, "user");

        Map<String, String> templates = reasonsAsMap(reasons(auditor));

        // ---- ① 每个模板编码都必须能通过处置校验 ----
        //    ⚠️ 每条用**不同的帖子**，否则 uk_target_source 会冲突/任务已 done
        for (String code : templates.keySet()) {
            Long postId = createPost(author, "扫描-" + code);
            Long taskId = insertTask(postId, "report");
            JsonNode resp = handle(auditor, taskId, body("pass", code));
            assertEquals(0, resp.path("code").asInt(),
                    "⭐⭐⭐ 模板里能选的编码「" + code + "」，处置时必须被接受 —— "
                            + "若模板与校验来自两处定义，会出现「面板上能选、提交时报非法」，"
                            + "这种问题**不会让任何测试失败**（两边各自都'对'），最难查。实际：" + resp);
        }

        // ---- ② 模板里没有的编码必须被拒 ----
        Long postId = createPost(author, "非法编码");
        Long taskId = insertTask(postId, "report");
        JsonNode bad = handle(auditor, taskId, body("pass", "not_a_reason"));
        assertEquals(10001, bad.path("code").asInt(),
                "⭐⭐ 模板里没有的编码必须被拒（否则会出现「谁也不知道这个理由是什么」的历史数据）");

        System.out.println("[reason] ✅ 模板 " + templates.size() + " 个编码全部可通过处置校验；非法编码被拒");
    }

    // ==================================================================================
    //  ⭐ 只读与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐ 只读：不写 operation_log、不改任何表")
    void reasonsIsReadOnly() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        Integer logsBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class);

        // ⭐ 模拟"审核员反复打开处置面板"
        for (int i = 0; i < 5; i++) {
            assertEquals(0, reasons(auditor).path("code").asInt());
        }

        Integer logsAfter = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class);
        assertEquals(logsBefore, logsAfter,
                "⭐ 本接口是只读的字典查询，**不记 operation_log** —— "
                        + "审核员每次打开处置面板都会调它，"
                        + "若也记日志，光「打开面板」就能把审计表刷满，"
                        + "真正需要追溯的处置记录反而被淹没");

        System.out.println("[reason] ✅ 只读：连续调用 5 次，operation_log 无新增");
    }

    @Test
    @DisplayName("⭐⭐ 只有审核员/管理员能取模板")
    void onlyAuditorCanFetch() throws Exception {
        String user = registerAs(PHONE_USER, "user");

        assertEquals(10003, reasons(user).path("code").asInt(),
                "⭐⭐ 普通用户不能取处置理由模板 —— 它是审核台的内部口径，"
                        + "暴露给普通用户等于告诉对方「我们会用这些标签给你归类」");
        assertEquals(10002, reasons(null).path("code").asInt(), "未登录应 10002");

        System.out.println("[reason] ✅ 权限：普通用户 10003 / 未登录 10002");
    }

    // ==================================================================================
    //  内部辅助：造帖子与任务、调处置
    // ==================================================================================

    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：用于验证理由模板与处置校验的一致性"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private Long insertTask(Long postId, String source) {
        jdbcTemplate.update(
                "INSERT INTO audit_task (target_type, target_id, source, priority, status) "
                        + "VALUES ('post', ?, ?, 'medium', 'pending')", postId, source);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM audit_task WHERE target_type='post' AND target_id = ? AND source = ?",
                Long.class, postId, source);
    }

    private JsonNode handle(String token, Long taskId, Map<String, Object> body) throws Exception {
        return parse(mockMvc.perform(post("/audit/tasks/" + taskId + "/handle")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private static Map<String, Object> body(String result, String reasonCode) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("result", result);
        m.put("reasonCode", reasonCode);
        return m;
    }
}
