package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.AiReplyTemplates;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ AI 配置接口的验证 —— {@code GET /ai/config}（3.10.3）、{@code PUT /ai/config}（3.10.4）。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 绝不回显 API Key</b>（连脱敏都不给）</li>
 *   <li><b>⭐⭐ 部分更新</b>：未传的字段不能被重置</li>
 *   <li><b>⭐⭐ 改完立即生效</b>（下一次 AI 调用就读到新值）</li>
 *   <li><b>⭐⭐ 审计留痕含前后快照</b>（{@code EDIT_AI_CONFIG}）</li>
 *   <li><b>⭐⭐ 越界校验</b>：阈值/超时/模板条数与长度</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiConfigApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AiProperties aiProperties;
    @Autowired private AiReplyTemplates aiReplyTemplates;

    private static final String P = "139";
    private static final String PHONE_ADMIN = "13990000201";
    private static final String PHONE_AUDITOR = "13990000202";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    /** 记住原始配置，用例结束后还原（避免污染其它测试类） */
    private boolean origAudit;
    private boolean origReply;
    private double origThreshold;
    private int origAuditTimeout;
    private int origReplyTimeout;
    private int origDailyLimit;
    private List<String> origTemplates;

    @BeforeEach
    void remember() {
        origAudit = aiProperties.isAuditEnabled();
        origReply = aiProperties.isReplyEnabled();
        origThreshold = aiProperties.getAuditThreshold();
        origAuditTimeout = aiProperties.getAuditTimeoutMs();
        origReplyTimeout = aiProperties.getReplyTimeoutMs();
        origDailyLimit = aiProperties.getReplyDailyLimit();
        origTemplates = new ArrayList<>(aiProperties.getFallbackTemplates());
    }

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));

        aiProperties.setAuditEnabled(origAudit);
        aiProperties.setReplyEnabled(origReply);
        aiProperties.setAuditThreshold(origThreshold);
        aiProperties.setAuditTimeoutMs(origAuditTimeout);
        aiProperties.setReplyTimeoutMs(origReplyTimeout);
        aiProperties.setReplyDailyLimit(origDailyLimit);
        aiProperties.setFallbackTemplates(new ArrayList<>(origTemplates));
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
        jdbcTemplate.update("UPDATE user SET role = ? WHERE phone = ?", role, phone);
        return parse(mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn()).path("data").path("token").asText();
    }

    private JsonNode getConfig(String token) throws Exception {
        var req = get("/ai/config");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode updateConfig(String token, Map<String, Object> body) throws Exception {
        var req = put("/ai/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    // ==================================================================================
    //  ⭐⭐⭐ 绝不回显 API Key
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 响应体不含 apiKey（连脱敏形式都没有），只给 apiKeyConfigured")
    void apiKeyIsNeverReturned() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        aiProperties.setApiKey("sk-super-secret-real-key-value-123456");

        JsonNode data = getConfig(admin).path("data");

        List<String> names = new ArrayList<>();
        data.fieldNames().forEachRemaining(names::add);
        for (String f : names) {
            // ⚠️ apiKeyConfigured 是**允许的**（它只是布尔值）；除此之外任何 apikey 形态都不允许
            if ("apiKeyConfigured".equals(f)) {
                continue;
            }
            assertFalse(f.toLowerCase().contains("apikey"),
                    "⭐⭐⭐ 响应体绝不能含 apiKey 字段（哪怕是脱敏形式）—— "
                            + "只要回显一次，它就可能出现在网络面板、代理日志、截图里。"
                            + "实际字段：" + names);
        }
        assertEquals(1, names.stream().filter(x -> x.toLowerCase().contains("apikey")).count(),
                "⭐ 只允许 apiKeyConfigured 这一个 apikey 相关字段，实际：" + names);
        assertTrue(data.has("apiKeyConfigured"),
                "⭐ 应返回 apiKeyConfigured 布尔值 —— 前端只需要知道「配没配」");

        String raw = data.toString();
        assertFalse(raw.contains("sk-super-secret"),
                "⭐⭐⭐ 原始 JSON 里也绝不能出现 key 内容（序列化时可能被其它字段带出）");

        assertEquals(true, data.path("apiKeyConfigured").asBoolean(),
                "⭐ 已配 key 时应为 true");

        aiProperties.setApiKey("");
        assertEquals(false, getConfig(admin).path("data").path("apiKeyConfigured").asBoolean(),
                "⭐ 未配 key 时应为 false（前端据此提示「请设置环境变量」）");

        System.out.println("[ai-config] ✅ 密钥不回显：字段=" + names + "，key 内容未出现在 JSON 中");
    }

    // ==================================================================================
    //  ⭐⭐ 部分更新
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 部分更新：只改开关，阈值/超时/限额都不被重置")
    void partialUpdateKeepsOtherFields() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        aiProperties.setAuditThreshold(0.55);
        aiProperties.setAuditTimeoutMs(6000);
        aiProperties.setReplyDailyLimit(123);

        // ⭐ 只传一个字段
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("auditEnabled", true);

        JsonNode res = updateConfig(admin, body);
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        assertEquals(0.55, aiProperties.getAuditThreshold(), 1e-9,
                "⭐⭐ 未传的 auditThreshold **不能被重置** —— 若做成全量覆盖，"
                        + "前端只想关开关却漏传阈值时，阈值会被改回默认值，"
                        + "而那直接决定「多少内容转人工」——审核队列可能瞬间被灌满");
        assertEquals(6000, aiProperties.getAuditTimeoutMs(), "⭐ 未传的超时不该被改");
        assertEquals(123, aiProperties.getReplyDailyLimit(), "⭐ 未传的限额不该被改");
        assertEquals(true, aiProperties.isAuditEnabled(), "传了的字段应生效");

        System.out.println("[ai-config] ✅ 部分更新：只改开关，其余字段保持不变");
    }

    @Test
    @DisplayName("⭐⭐ 改完立即生效（下一次 AI 调用就读到新值）")
    void changeTakesEffectImmediately() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("auditThreshold", 0.95);
        body.put("replyDailyLimit", 7);
        assertEquals(0, updateConfig(admin, body).path("code").asInt());

        // ⭐ 直接从 Bean 读（AI 调用时读的就是它），不经过接口
        assertEquals(0.95, aiProperties.getAuditThreshold(), 1e-9,
                "⭐⭐ 配置是内存单例，改完**下一次 AI 调用就读到新值** —— "
                        + "不需要「热更新」机制：这个读取频率低、代价可忽略");
        assertEquals(7, aiProperties.getReplyDailyLimit());

        System.out.println("[ai-config] ✅ 立即生效：Bean 值已同步为 0.95 / 7");
    }

    // ==================================================================================
    //  ⭐⭐ 兜底模板
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 配置兜底模板后，AI 失败时立刻用它（不再是内置文案）")
    void fallbackTemplatesTakeEffect() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fallbackTemplates", List.of("本条来自后台配置的模板A", "本条来自后台配置的模板B"));
        assertEquals(0, updateConfig(admin, body).path("code").asInt(), "应成功");

        assertEquals(2, aiProperties.getFallbackTemplates().size(), "配置应生效");
        String text = aiReplyTemplates.fallback("sad");
        assertTrue(text.contains("后台配置的模板"),
                "⭐⭐ 配置了模板后，兜底必须用它 —— 否则「模板可运营调整」就是空话。实际：" + text);

        // ⭐ 清空配置 → 回退内置模板
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("fallbackTemplates", List.of());
        assertEquals(0, updateConfig(admin, clear).path("code").asInt());
        assertEquals(0, aiProperties.getFallbackTemplates().size(),
                "⭐ 传空数组应清空自定义模板（这是有意义的操作，不是「未传」）");
        String builtin = aiReplyTemplates.fallback("sad");
        assertNotNull(builtin);
        assertFalse(builtin.contains("后台配置的模板"), "清空后应回退内置模板，实际：" + builtin);
        assertTrue(builtin.length() > 5, "内置模板也应有内容（页面不能空白）");

        System.out.println("[ai-config] ✅ 兜底模板可配置、可清空回退");
    }

    // ==================================================================================
    //  ⭐⭐ 审计留痕（含前后快照）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ EDIT_AI_CONFIG 日志含前后快照，且快照里没有密钥")
    void updateIsAuditedWithBeforeAfter() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = parse(mockMvc.perform(get("/user/me")
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk()).andReturn())
                .path("data").path("userId").asLong();
        aiProperties.setApiKey("sk-should-never-appear-in-log");
        aiProperties.setAuditThreshold(0.7);

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", adminId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("auditThreshold", 0.85);
        assertEquals(0, updateConfig(admin, body).path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, target_type, target_id, reason, after_snapshot "
                        + "FROM operation_log WHERE operator_id = ? AND action = 'EDIT_AI_CONFIG'", adminId);
        assertEquals(1, logs.size(), "⭐ 修改必须留痕，实际：" + logs.size() + " 条");

        Map<String, Object> log = logs.get(0);
        assertEquals("ai_config", log.get("target_type"));
        assertEquals("0", String.valueOf(log.get("target_id")),
                "⭐ 全局配置用 0 作为 target_id 哨兵（ai_config 全局唯一）");
        assertNotNull(log.get("reason"), "reason 不可为空（NOT NULL）");

        String snapshot = String.valueOf(log.get("after_snapshot"));
        assertTrue(snapshot.contains("before"),
                "⭐⭐ 必须含**前快照** —— 阈值直接决定「多少内容被转人工」，"
                        + "改错了会导致审核量爆炸或违规内容漏放，"
                        + "必须能回答「改之前是多少」。实际：" + snapshot);
        assertTrue(snapshot.contains("after"), "⭐ 也应含后快照");
        assertTrue(snapshot.contains("0.85"), "⭐ 后快照应记录新阈值");
        assertFalse(snapshot.contains("sk-should-never-appear"),
                "⭐⭐⭐ 快照里**绝不能出现密钥** —— operation_log 是长期留存表");

        System.out.println("[ai-config] ✅ 审计：EDIT_AI_CONFIG 含 before/after，且无密钥");
    }

    // ==================================================================================
    //  ⭐⭐ 校验
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 越界校验：阈值/超时/模板条数与长度")
    void validationRejectsOutOfRange() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        assertEquals(10001, updateConfig(admin, Map.of("auditThreshold", 0.05)).path("code").asInt(),
                "⭐⭐ 阈值 < 0.1 必须被拒 —— 传 0 会让**所有内容都转人工**，审核队列瞬间爆炸");
        assertEquals(10001, updateConfig(admin, Map.of("auditThreshold", 1.01)).path("code").asInt(),
                "⭐⭐ 阈值 > 1.0 必须被拒 —— 传 1 会让**违规内容全部漏放**");
        assertEquals(10001, updateConfig(admin, Map.of("auditTimeoutMs", 500)).path("code").asInt(),
                "超时 < 1000ms 应被拒");
        assertEquals(10001, updateConfig(admin, Map.of("auditTimeoutMs", 20000)).path("code").asInt(),
                "超时 > 10000ms 应被拒（再长会把异步线程池占满）");
        assertEquals(10001, updateConfig(admin, Map.of("replyDailyLimit", -1)).path("code").asInt(),
                "日限额不能为负");
        assertEquals(10001, updateConfig(admin, Map.of("fallbackTemplates",
                List.of("a", "b", "c", "d", "e", "f"))).path("code").asInt(),
                "⭐ 模板超过 5 条应被拒");
        assertEquals(10001, updateConfig(admin, Map.of("fallbackTemplates",
                List.of("长".repeat(101)))).path("code").asInt(),
                "⭐⭐ 单条模板超 100 字应被拒 —— 与 ai_reply 的气泡展示约束一致，"
                        + "太长会显示不下，反而更难看");

        // ⭐ 边界值应通过
        assertEquals(0, updateConfig(admin, Map.of("auditThreshold", 0.1)).path("code").asInt(),
                "⭐ 0.1 是合法下界（边界）");
        assertEquals(0, updateConfig(admin, Map.of("replyDailyLimit", 0)).path("code").asInt(),
                "⭐ 0 表示不限，是合法值");

        System.out.println("[ai-config] ✅ 校验：越界全拒，边界值通过");
    }

    // ==================================================================================
    //  ⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只有管理员能读写 AI 配置（审核员不行）")
    void onlyAdminCanManageConfig() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        assertEquals(10003, getConfig(auditor).path("code").asInt(),
                "⭐⭐ 审核员不能看 AI 配置 —— 阈值/限额属于**规则制定权**，"
                        + "与词库管理同级，只对管理员开放（审核员只处置具体内容，不制定规则）");
        assertEquals(10003, updateConfig(auditor, Map.of("auditEnabled", true)).path("code").asInt(),
                "⭐⭐ 审核员不能改 AI 配置");
        assertEquals(10002, getConfig(null).path("code").asInt(), "未登录应 10002");

        System.out.println("[ai-config] ✅ 权限：审核员 10003 / 未登录 10002");
    }
}
