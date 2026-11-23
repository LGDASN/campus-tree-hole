package com.campus.treehole.controller;

import com.campus.treehole.service.AuditService;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 审核端「不经任务直接处置」（3.8.6）+ AI 自动处置（3.10.5）的验证。
 *
 * <h2>守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐ 审核员能处置"没有任务"的帖子</b> —— 过去只有任务入口，
 *       审核员自己发现的违规内容无从下手</li>
 *   <li><b>⭐⭐ 直接处置同样留痕</b>（{@code operation_log.action=AUDIT_DIRECT_DISPOSE}）、
 *       同样通知作者、同样暂停 TTL</li>
 *   <li><b>⭐ 权限不放松</b>：普通用户调这个接口 → {@code 10003}，且不产生任何状态变化</li>
 *   <li><b>⭐ 审核视角能读到已屏蔽内容</b>（否则无法复核），但**别人依旧看不到**</li>
 *   <li><b>⭐ AI 自动处置只改状态、可恢复、幂等</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuditDirectDispositionApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AuditService auditService;

    private static final String PHONE = "13990000401";
    /** 第二个普通用户：用来验证"被屏蔽后别人看不到" */
    private static final String PHONE_B = "13990000402";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    /** 造数前缀：cleanUp 按它批量清理，避免污染演示数据 */
    private static final String PREFIX = "直接处置测试帖-";
    /** seed 里的审核员账号 */
    private static final String AUDITOR_PHONE = "13800000002";
    private static final String AUDITOR_PASSWORD = "admin123";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM like_record WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM operation_log WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id IN "
                + "(SELECT id FROM `user` WHERE phone IN (?,?))", PHONE, PHONE_B);
        jdbcTemplate.update("DELETE FROM `user` WHERE phone IN (?,?)", PHONE, PHONE_B);
    }

    // ==================================================================================
    //  ⭐⭐ 无任务也能处置
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 审核员可直接屏蔽一条没有任何审核任务的帖子（含通知与审计留痕）")
    void auditorCanDisposePostWithoutAnyTask() throws Exception {
        String userToken = register(PHONE);
        Long postId = createPost(userToken, PREFIX + "无任务", 86400);

        // 前提确认：这条帖子**没有**任何审核任务
        Integer taskCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_task WHERE target_type='post' AND target_id = ?",
                Integer.class, postId);
        assertEquals(0, taskCount, "前提：该帖子没有任何审核任务");

        String auditorToken = login(AUDITOR_PHONE, AUDITOR_PASSWORD);
        JsonNode res = disposePost(auditorToken, postId,
                "{\"result\":\"block\",\"reasonCode\":\"ad\"}");

        assertEquals(0, res.path("code").asInt(), "审核员应能直接处置：" + res);
        assertEquals("blocked", res.path("data").path("postStatus").asText());
        assertTrue(res.path("data").path("notified").asBoolean(),
                "要通知作者，否则用户只看到内容消失");

        String dbStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM post WHERE id = ?", String.class, postId);
        assertEquals("blocked", dbStatus);
        Object destroyAt = jdbcTemplate.queryForObject(
                "SELECT destroy_at FROM post WHERE id = ?", Object.class, postId);
        assertNull(destroyAt, "⭐⭐ 屏蔽必须暂停 TTL（内容是审核证据）");

        Integer logCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log "
                        + "WHERE action='AUDIT_DIRECT_DISPOSE' AND target_type='post' AND target_id = ?",
                Integer.class, postId);
        assertTrue(logCount != null && logCount >= 1, "直接处置必须留痕");

        Integer notifyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification "
                        + "WHERE target_type='post' AND target_id = ? AND type='audit'",
                Integer.class, postId);
        assertTrue(notifyCount != null && notifyCount >= 1, "作者应收到审核通知");
    }

    @Test
    @DisplayName("⭐ pass 能恢复被屏蔽的帖子（TTL 重新计时）")
    void passRestoresBlockedPost() throws Exception {
        String userToken = register(PHONE);
        Long postId = createPost(userToken, PREFIX + "恢复", 86400);
        String auditorToken = login(AUDITOR_PHONE, AUDITOR_PASSWORD);

        disposePost(auditorToken, postId, "{\"result\":\"block\",\"reasonCode\":\"ad\"}");
        JsonNode restored = disposePost(auditorToken, postId,
                "{\"result\":\"pass\",\"reasonCode\":\"other\",\"reasonDetail\":\"复核后确认无违规\"}");

        assertEquals(0, restored.path("code").asInt());
        assertEquals("published", restored.path("data").path("postStatus").asText());
        String dbStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM post WHERE id = ?", String.class, postId);
        assertEquals("published", dbStatus);
        Object destroyAt = jdbcTemplate.queryForObject(
                "SELECT destroy_at FROM post WHERE id = ?", Object.class, postId);
        assertNotNull(destroyAt, "恢复发布必须重新计算销毁时间（不能沿用被清空的 NULL）");
    }

    @Test
    @DisplayName("⭐ 普通用户调直接处置接口 → 10003（权限没有因为新接口而放松）")
    void normalUserCannotDisposeDirectly() throws Exception {
        String userToken = register(PHONE);
        Long postId = createPost(userToken, PREFIX + "越权", 86400);

        JsonNode res = disposePost(userToken, postId, "{\"result\":\"block\",\"reasonCode\":\"ad\"}");
        assertEquals(10003, res.path("code").asInt(), "普通用户必须被拒：" + res);
        String dbStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM post WHERE id = ?", String.class, postId);
        assertEquals("published", dbStatus, "被拒的请求不能产生任何状态变化");
    }

    @Test
    @DisplayName("⭐ 审核视角能读到已屏蔽内容；其他普通用户仍然看不到")
    void auditorCanStillReadBlockedPost() throws Exception {
        String authorToken = register(PHONE);
        String otherToken = register(PHONE_B);
        Long postId = createPost(authorToken, PREFIX + "复核可读", 86400);
        String auditorToken = login(AUDITOR_PHONE, AUDITOR_PASSWORD);
        disposePost(auditorToken, postId, "{\"result\":\"block\",\"reasonCode\":\"ad\"}");

        // 其他普通用户：不可见
        JsonNode asOther = parse(mockMvc.perform(get("/posts/" + postId)
                .header("Authorization", "Bearer " + otherToken)).andReturn());
        assertEquals(20002, asOther.path("code").asInt(), "被屏蔽后其他人应 20002：" + asOther);

        // 审核视角：可见 + 状态 blocked + 无 userId
        MvcResult r = mockMvc.perform(get("/audit/posts/" + postId)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk()).andReturn();
        JsonNode asAuditor = parse(r);
        assertEquals(0, asAuditor.path("code").asInt(), "审核视角必须能读到：" + asAuditor);
        assertEquals("blocked", asAuditor.path("data").path("postStatus").asText());
        assertFalse(asAuditor.path("data").has("userId"), "⭐⭐ 审核视角出参不得含 userId");
    }

    // ==================================================================================
    //  ⭐ AI 自动处置（3.10.5）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ AI 高风险自动屏蔽：只改状态、幂等、以 system 身份留痕")
    void aiAutoBlockBlocksPublishedPostOnce() throws Exception {
        String userToken = register(PHONE);
        Long postId = createPost(userToken, PREFIX + "AI自动处置", 86400);

        boolean first = auditService.autoBlockByAi("post", postId, 0.95);
        assertTrue(first, "风险分 0.95 应触发自动屏蔽");

        String dbStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM post WHERE id = ?", String.class, postId);
        assertEquals("blocked", dbStatus);
        Object destroyAt = jdbcTemplate.queryForObject(
                "SELECT destroy_at FROM post WHERE id = ?", Object.class, postId);
        assertNull(destroyAt, "自动屏蔽同样要暂停 TTL");

        Integer sysLog = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log "
                        + "WHERE action='AI_AUTO_BLOCK' AND operator_role='system' AND target_id = ?",
                Integer.class, postId);
        assertTrue(sysLog != null && sysLog >= 1, "AI 自动处置必须以 system 身份留痕");

        boolean second = auditService.autoBlockByAi("post", postId, 0.99);
        assertFalse(second, "已屏蔽的内容不应被重复处置（幂等）");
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

    private String login(String phone, String password) throws Exception {
        String body = "{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}";
        JsonNode res = parse(mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "登录应成功：" + res);
        return res.path("data").path("token").asText();
    }

    private JsonNode disposePost(String token, Long postId, String body) throws Exception {
        return parse(mockMvc.perform(post("/audit/posts/" + postId + "/disposition")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
