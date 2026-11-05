package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.ReportReason;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 举报理由列表的验证 —— {@code GET /reports/reasons}（《接口文档.md》3.6.1）。
 *
 * <h2>本类守的三条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 前后端枚举一致性</b>：接口返回的 9 个编码必须与 {@code ReportReason} 枚举
 *       完全一致 —— 否则会出现"后端加了理由、前端不显示"，而那条理由可能是合规要求的</li>
 *   <li><b>⭐⭐ 优先级正确</b>：高危理由必须是 {@code urgent}，且排在最前面
 *       （用户打开弹窗第一眼就看到它们）</li>
 *   <li><b>⭐⭐ 危机干预标记</b>：只有 {@code self_harm} 为 {@code true}</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportReasonApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE = "13990000211";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String register() throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", PHONE, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
    }

    private JsonNode reasons(String token) throws Exception {
        var req = get("/reports/reasons");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private Map<String, JsonNode> byCode(JsonNode res) {
        Map<String, JsonNode> map = new java.util.LinkedHashMap<>();
        for (JsonNode n : res.path("data")) {
            map.put(n.path("code").asText(), n);
        }
        return map;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 枚举一致性
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 接口返回的编码集合与 ReportReason 枚举完全一致（不漏不多）")
    void codesMatchEnumExactly() throws Exception {
        String token = register();

        JsonNode res = reasons(token);
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        Set<String> fromApi = new HashSet<>();
        for (JsonNode n : res.path("data")) {
            fromApi.add(n.path("code").asText());
        }
        Set<String> fromEnum = new HashSet<>();
        for (ReportReason r : ReportReason.values()) {
            fromEnum.add(r.getCode());
        }

        assertEquals(fromEnum, fromApi,
                "⭐⭐⭐ 接口返回的理由编码必须与 ReportReason 枚举**完全一致** —— "
                        + "这是「理由列表从后端返回」的核心价值：不得出现"
                        + "「后端加了新理由、前端不显示」（那条理由可能是合规要求的），"
                        + "也不得出现「前端能选、后端不认」。实际：" + fromApi);

        assertEquals(9, fromApi.size(), "文档明确 9 类理由，实际：" + fromApi.size());

        System.out.println("[report] ✅ 枚举一致：9 个编码 = " + fromApi);
    }

    @Test
    @DisplayName("⭐⭐ 每个理由都有非空的 code 与 name")
    void everyReasonHasCodeAndName() throws Exception {
        String token = register();
        JsonNode data = reasons(token).path("data");

        for (JsonNode n : data) {
            assertFalse(n.path("code").asText("").isBlank(), "code 不可为空：" + n);
            String name = n.path("name").asText("");
            assertFalse(name.isBlank(), "⭐⭐ name 不可为空 —— 用户看到的就是它，"
                    + "空名称等于「无法选择」。code=" + n.path("code").asText());
            assertTrue(name.length() <= 20,
                    "⭐ 名称不宜过长（弹窗里显示不下）：" + name);
        }

        System.out.println("[report] ✅ " + data.size() + " 个理由的 code/name 均非空");
    }

    // ==================================================================================
    //  ⭐⭐ 优先级
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 高危理由为 urgent（霸凌/涉政/隐私/自伤）")
    void highRiskReasonsAreUrgent() throws Exception {
        String token = register();
        Map<String, JsonNode> map = byCode(reasons(token));

        for (String code : List.of("bullying", "politics", "privacy", "self_harm")) {
            assertEquals("urgent", map.get(code).path("priority").asText(),
                    "⭐⭐ `" + code + "` 必须是 urgent —— 它是高危理由，"
                            + "若被排成普通优先级，高危内容会等到很晚才被看到");
        }
        assertEquals("high", map.get("abuse").path("priority").asText());
        assertEquals("high", map.get("porn").path("priority").asText());
        assertEquals("high", map.get("rumor").path("priority").asText());
        assertEquals("medium", map.get("ad").path("priority").asText());
        assertEquals("medium", map.get("other").path("priority").asText());

        System.out.println("[report] ✅ 优先级：4 个 urgent / 3 个 high / 2 个 medium");
    }

    @Test
    @DisplayName("⭐⭐ 按优先级从高到低排序，urgent 在最前面")
    void reasonsAreOrderedByPriority() throws Exception {
        String token = register();
        JsonNode data = reasons(token).path("data");

        List<String> priorities = new ArrayList<>();
        for (JsonNode n : data) {
            priorities.add(n.path("priority").asText());
        }

        // ⭐ 权重单调不增：urgent(4) → high(3) → medium(2) → low(1)
        int prev = Integer.MAX_VALUE;
        for (int i = 0; i < priorities.size(); i++) {
            int w = weightOf(priorities.get(i));
            assertTrue(w <= prev,
                    "⭐⭐ 理由应按优先级**从高到低**排序，实际：" + priorities);
            prev = w;
        }
        assertTrue(priorities.get(0).equals("urgent"),
                "⭐⭐ 第一条必须是 urgent —— 用户打开举报弹窗第一眼就该看到"
                        + "「网络霸凌/骚扰」「自伤/自杀倾向」这类最高危选项。实际：" + priorities);

        System.out.println("[report] ✅ 排序：" + priorities);
    }

    private static int weightOf(String priority) {
        return switch (priority) {
            case "urgent" -> 4;
            case "high" -> 3;
            case "medium" -> 2;
            case "low" -> 1;
            default -> 0;
        };
    }

    // ==================================================================================
    //  ⭐⭐ 危机干预
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只有 self_harm 触发危机干预")
    void onlySelfHarmTriggersCrisisIntervention() throws Exception {
        String token = register();
        Map<String, JsonNode> map = byCode(reasons(token));

        assertTrue(map.get("self_harm").path("crisisIntervention").asBoolean(),
                "⭐⭐ `self_harm` 必须标记 crisisIntervention —— 命中它时"
                        + "**不对内容做任何限制**，而是展示心理援助资源（FR-COMP-008）："
                        + "限制内容会让真正需要帮助的人**失去求助渠道**");

        for (String code : List.of("bullying", "politics", "privacy", "abuse", "porn",
                "rumor", "ad", "other")) {
            assertFalse(map.get(code).path("crisisIntervention").asBoolean(),
                    "⭐ 只有 self_harm 触发危机干预，`" + code + "` 不该标为 true —— "
                            + "标记错了会让前端对普通举报也弹援助资源，反而分散注意力");
        }

        System.out.println("[report] ✅ 危机干预：仅 self_harm 为 true");
    }

    // ==================================================================================
    //  ⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 必须登录才能取理由列表")
    void requiresLogin() throws Exception {
        assertEquals(10002, reasons(null).path("code").asInt(),
                "⭐ 举报理由列表要求登录 —— 举报需要知道「谁举报的」"
                        + "（一人一内容只能举报一次），因此必须登录");

        String token = register();
        assertEquals(0, reasons(token).path("code").asInt(), "登录后应成功");

        System.out.println("[report] ✅ 权限：未登录 10002，登录后成功");
    }
}
