package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.config.SystemParams;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 系统参数的验证 —— {@code GET /admin/params}（3.11.4）、
 * {@code PUT /admin/params}（3.11.5）。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 参数必须真的生效</b>（不是摆设）</li>
 *   <li><b>⭐⭐⭐ defaultTtl 必须在 ttlOptions 里</b>（配置间引用一致性）</li>
 *   <li><b>⭐⭐ 限流上下界</b>（误填 0 = 禁言全站）</li>
 *   <li><b>⭐⭐ aiAuditThreshold 与 AI 配置同源</b></li>
 *   <li><b>⭐ 审计留痕 + 权限</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminParamConfigApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private SystemParams params;
    @Autowired private AiProperties aiProperties;

    private static final String P = "139";
    private static final String PHONE_ADMIN = "13990000301";
    private static final String PHONE_USER = "13990000302";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    // 记住原始值，用例结束后还原（避免污染其它测试）
    private List<Integer> origTtlOptions;
    private int origDefaultTtl;
    private int origPostPerHour;
    private int origPostPerDay;
    private double origThreshold;
    // ⚠️ 必须把**每一项**限流都记下来：本类会改 comment/search/upload/regenerate，
    //    若不还原，其它测试类（如 CommentApiTest 的限流用例）会因为
    //    「限流被本类改成 1000」而失效 —— 本类第一版就漏了 commentRateLimit
    private final Map<String, Integer> origLimits = new LinkedHashMap<>();

    @BeforeEach
    void remember() {
        origTtlOptions = new ArrayList<>(params.getTtlOptions());
        origDefaultTtl = params.getDefaultTtl();
        origPostPerHour = params.getPostRateLimit().getPerHour();
        origPostPerDay = params.getPostRateLimit().getPerDay() == null ? 0 : params.getPostRateLimit().getPerDay();
        origThreshold = aiProperties.getAuditThreshold();
        origLimits.clear();
        origLimits.put("comment", params.getCommentRateLimit().getPerHour());
        origLimits.put("report", params.getReportRateLimit().getPerHour());
        origLimits.put("search", params.getSearchRateLimit().getPerHour());
        origLimits.put("upload", params.getUploadRateLimit().getPerHour());
        origLimits.put("regenerate", params.getRegenerateLimit().getPerHour());
    }

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, "参数配置测试帖-%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));

        // 还原参数
        if (origTtlOptions != null) {
            params.setTtlOptions(new ArrayList<>(origTtlOptions));
            params.setDefaultTtl(origDefaultTtl);
            params.getPostRateLimit().setPerHour(origPostPerHour);
            params.getPostRateLimit().setPerDay(origPostPerDay);
            // ⭐ 全量还原：漏一项就会污染其它测试类
            params.getCommentRateLimit().setPerHour(origLimits.getOrDefault("comment", 30));
            params.getReportRateLimit().setPerHour(origLimits.getOrDefault("report", 30));
            params.getSearchRateLimit().setPerHour(origLimits.getOrDefault("search", 30));
            params.getUploadRateLimit().setPerHour(origLimits.getOrDefault("upload", 20));
            params.getRegenerateLimit().setPerHour(origLimits.getOrDefault("regenerate", 20));
            aiProperties.setAuditThreshold(origThreshold);
        }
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

    private JsonNode getParams(String token) throws Exception {
        var req = get("/admin/params");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode updateParams(String token, Map<String, Object> body) throws Exception {
        var req = put("/admin/params")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode createPost(String token, String suffix) throws Exception {
        return parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "参数配置测试帖-" + suffix))))
                .andExpect(status().isOk()).andReturn());
    }

    // ==================================================================================
    //  ⭐⭐⭐ 参数必须真的生效
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 把发帖限流改成 1/小时 → 第二条帖立刻被拒（参数不是摆设）")
    void rateLimitChangeTakesEffect() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String user = registerAs(PHONE_USER, "user");

        // ⭐ 先正常发一条（默认 10/小时，不会触发）
        assertEquals(0, createPost(user, "第一条").path("code").asInt(), "第一条应成功");

        // ⭐ 把上限改成 1
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("postRateLimit", Map.of("perHour", 1, "perDay", 30));
        JsonNode res = updateParams(admin, body);
        assertEquals(0, res.path("code").asInt(), "改参数应成功：" + res);
        assertEquals(1, params.getPostRateLimit().getPerHour(), "⭐ 内存值应立即更新");

        // ⭐ 第二条应被限流拒绝
        JsonNode second = createPost(user, "第二条");
        assertEquals(20001, second.path("code").asInt(),
                "⭐⭐⭐ 改完限流后**下一条请求立刻受影响** —— "
                        + "若业务代码还读硬编码常量，这里的第二条会成功，"
                        + "**那配置页就是个危险的摆设**（管理员以为调整了，实际没变）。实际："
                        + second.path("code").asInt() + "：" + second.path("message").asText());

        System.out.println("[param] ✅ 限流生效：改 1/小时后第二条被拒（20001）");
    }

    @Test
    @DisplayName("⭐⭐ 改默认 TTL → 新帖的销毁时间按新值计算")
    void defaultTtlTakesEffect() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String user = registerAs(PHONE_USER, "user");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("defaultTtl", 3600);   // 1 小时
        assertEquals(0, updateParams(admin, body).path("code").asInt(), "改默认 TTL 应成功");

        JsonNode created = createPost(user, "TTL");
        assertEquals(0, created.path("code").asInt(), "发帖应成功：" + created);
        String destroyAt = created.path("data").path("destroyAt").asText();
        assertNotNull(destroyAt);

        // ⭐ 1 小时 vs 默认 24 小时：解析后比较，允许几分钟误差
        java.time.LocalDateTime dt = java.time.LocalDateTime.parse(destroyAt);
        long hours = java.time.Duration.between(java.time.LocalDateTime.now(), dt).toHours();
        assertTrue(hours >= 0 && hours <= 1,
                "⭐⭐ 新帖的销毁时间应按**新的默认 TTL（1 小时）**计算，实际还剩 "
                        + hours + " 小时");

        System.out.println("[param] ✅ 默认 TTL 生效：新帖还剩约 " + hours + " 小时");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 配置之间的引用一致性
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ defaultTtl 不在 ttlOptions 里 → 10001")
    void defaultTtlMustBeInOptions() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        // ⭐ 档位里没有 12345，却把它设为默认值
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("defaultTtl", 12345);
        JsonNode res = updateParams(admin, body);
        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐⭐ defaultTtl 必须是 ttlOptions 之一 —— 否则前端下拉框**选不中默认值**，"
                        + "用户会看到一个「没有选中项」的 TTL 选择器。"
                        + "**这类配置之间的引用一致性是最容易漏的校验**。实际："
                        + res.path("message").asText());

        // ⭐ 一起改也要求一致
        Map<String, Object> both = new LinkedHashMap<>();
        both.put("ttlOptions", List.of(3600, 7200));
        both.put("defaultTtl", 86400);   // 86400 不在新档位里
        assertEquals(10001, updateParams(admin, both).path("code").asInt(),
                "⭐ 同时改档位与默认值时，也要校验一致性");

        // ⭐ 一致时通过
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("ttlOptions", List.of(3600, 7200, 0));
        ok.put("defaultTtl", 7200);
        assertEquals(0, updateParams(admin, ok).path("code").asInt(), "一致时应通过");

        System.out.println("[param] ✅ 引用一致性：defaultTtl 不在档位 → 10001");
    }

    @Test
    @DisplayName("⭐⭐ ttlOptions 必须含 0（永久）")
    void ttlOptionsMustContainZero() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        Map<String, Object> noZero = new LinkedHashMap<>();
        noZero.put("ttlOptions", List.of(3600, 86400));
        JsonNode res = updateParams(admin, noZero);
        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐ TTL 档位必须含 0（永久）—— 否则用户**无法选择永久保留**，"
                        + "而那是一个明确的隐私承诺（「我选永久就不会被删」）。实际："
                        + res.path("message").asText());

        assertEquals(10001, updateParams(admin, Map.of("ttlOptions", List.of())).path("code").asInt(),
                "空档位应被拒");

        System.out.println("[param] ✅ 档位校验：不含 0 或为空 → 10001");
    }

    // ==================================================================================
    //  ⭐⭐ 限流上下界
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 限流值越界 → 10001（0 等于禁言全站）")
    void rateLimitsHaveBounds() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode zero = updateParams(admin, Map.of("postRateLimit", Map.of("perHour", 0)));
        assertEquals(10001, zero.path("code").asInt(),
                "⭐⭐ **perHour=0 等于禁言全站**（所有请求都超限）—— "
                        + "而管理员会以为「我只是想严格一点」。必须由校验拦住。实际："
                        + zero.path("message").asText());

        assertEquals(10001, updateParams(admin, Map.of("postRateLimit", Map.of("perHour", 1001)))
                .path("code").asInt(), "超过 1000 应被拒（999999 等于没有限制）");
        assertEquals(10001, updateParams(admin, Map.of("commentRateLimit", Map.of("perHour", -5)))
                .path("code").asInt(), "负数应被拒");

        // ⭐ 边界值应通过
        assertEquals(0, updateParams(admin, Map.of("commentRateLimit", Map.of("perHour", 1)))
                .path("code").asInt(), "⭐ 1 是合法下界");
        assertEquals(0, updateParams(admin, Map.of("commentRateLimit", Map.of("perHour", 1000)))
                .path("code").asInt(), "⭐ 1000 是合法上界");

        System.out.println("[param] ✅ 上下界：0 / 1001 / 负数被拒，1 与 1000 通过");
    }

    // ==================================================================================
    //  ⭐⭐ 与 AI 配置同源
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ aiAuditThreshold 与 AI 配置同源（改一处两处都变）")
    void aiThresholdIsSharedWithAiConfig() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        // ⭐ 从参数中心改
        assertEquals(0, updateParams(admin, Map.of("aiAuditThreshold", 0.95)).path("code").asInt(),
                "改阈值应成功");

        // ⭐ AI 配置接口应看到同一个值
        JsonNode aiConfig = parse(mockMvc.perform(get("/ai/config")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0.95, aiConfig.path("data").path("auditThreshold").asDouble(), 1e-9,
                "⭐⭐ aiAuditThreshold 与 AI 配置**读的是同一个值** —— "
                        + "文档明确要求「不要做成两个独立的存储」。"
                        + "若做成两处存储，管理员在参数中心改了、AI 那边没变，"
                        + "**而两边都显示成功**");

        // ⭐ 从 AI 配置改，参数中心也应看到
        assertEquals(0, parse(mockMvc.perform(put("/ai/config")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("auditThreshold", 0.55))))
                .andExpect(status().isOk()).andReturn()).path("code").asInt());

        JsonNode paramsRes = getParams(admin);
        assertEquals(0.55, paramsRes.path("data").path("aiAuditThreshold").asDouble(), 1e-9,
                "⭐⭐ 反过来也一样：AI 配置改完后参数中心立刻反映同一值");

        System.out.println("[param] ✅ AI 阈值同源：参数中心 ↔ AI 配置双向一致");
    }

    // ==================================================================================
    //  ⭐ 审计与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 改参数写 EDIT_PARAM 审计日志（含前后快照）")
    void updateIsAudited() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = parse(mockMvc.perform(get("/user/me")
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk()).andReturn())
                .path("data").path("userId").asLong();

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", adminId);
        assertEquals(0, updateParams(admin, Map.of("postRateLimit", Map.of("perHour", 5)))
                .path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, target_type, target_id, after_snapshot FROM operation_log "
                        + "WHERE operator_id = ? AND action = 'EDIT_PARAM'", adminId);
        assertEquals(1, logs.size(), "⭐⭐ 改参数必须留痕 —— 限流改动直接影响全站体验，"
                + "必须能回答「改之前是多少、谁改的」。实际：" + logs.size() + " 条");
        assertEquals("config", logs.get(0).get("target_type"));
        String snapshot = String.valueOf(logs.get(0).get("after_snapshot"));
        assertTrue(snapshot.contains("before") && snapshot.contains("after"),
                "⭐⭐ 快照应含前后值。实际：" + snapshot);
        assertTrue(snapshot.contains("5"), "⭐ 后快照应含新限流值");

        System.out.println("[param] ✅ 审计：EDIT_PARAM 含 before/after");
    }

    @Test
    @DisplayName("⭐⭐ 只有管理员能读写参数")
    void onlyAdminCanManageParams() throws Exception {
        String user = registerAs(PHONE_USER, "user");

        assertEquals(10003, getParams(user).path("code").asInt(),
                "⭐⭐ 普通用户不能看参数（限流阈值是运营信息）");
        assertEquals(10003, updateParams(user, Map.of("postRateLimit", Map.of("perHour", 1)))
                .path("code").asInt(), "⭐⭐ 普通用户更不能改参数 —— 能改限流等于能瘫痪全站");
        assertEquals(10002, getParams(null).path("code").asInt(), "未登录应 10002");

        System.out.println("[param] ✅ 权限：普通用户 10003 / 未登录 10002");
    }
}
