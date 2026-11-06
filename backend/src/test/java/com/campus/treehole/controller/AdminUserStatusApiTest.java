package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.MaintenanceService;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 账号处置的验证 —— {@code PUT /admin/users/{id}/status}（3.11.2）。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 禁止处置管理员</b>（防误操作把自己封了）</li>
 *   <li><b>⭐⭐⭐ 到期自动解除</b>（`ban_until` 有效，定时任务能扫到）</li>
 *   <li><b>⭐⭐ 四档状态语义</b>（normal / muted / limited / banned）</li>
 *   <li><b>⭐⭐ reason 必填 + 审计留痕</b></li>
 *   <li><b>⭐ 参数校验 + 权限</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminUserStatusApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MaintenanceService maintenanceService;

    private static final String P = "139";
    private static final String PHONE_ADMIN = "13990000281";
    private static final String PHONE_ADMIN2 = "13990000282";
    private static final String PHONE_USER = "13990000283";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ? OR target_id = ?",
                    u.getId(), u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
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

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private JsonNode setStatus(String token, Long userId, String status, Integer banDays, String reason)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        if (banDays != null) {
            body.put("banDays", banDays);
        }
        if (reason != null) {
            body.put("reason", reason);
        }
        var req = put("/admin/users/" + userId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private Map<String, Object> userRow(Long userId) {
        return jdbcTemplate.queryForMap(
                "SELECT status, ban_until, ban_reason, role FROM user WHERE id = ?", userId);
    }

    // ==================================================================================
    //  ⭐⭐⭐ 保护性约束：禁止处置管理员
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 不能处置管理员账号（含自己）")
    void cannotSanctionAdmin() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = userIdOf(admin);
        String admin2 = registerAs(PHONE_ADMIN2, "admin");
        Long admin2Id = userIdOf(admin2);

        // ⭐ 处置自己
        JsonNode self = setStatus(admin, adminId, "muted", 7, "测试自我封禁");
        assertEquals(10003, self.path("code").asInt(),
                "⭐⭐⭐ **不能把自己封了** —— 若只有一个管理员账号，误操作会让系统"
                        + "再也没人能解封（无法恢复）。实际：" + self.path("message").asText());

        // ⭐ 处置另一个管理员
        JsonNode other = setStatus(admin, admin2Id, "banned", 30, "测试处置同伴");
        assertEquals(10003, other.path("code").asInt(),
                "⭐⭐⭐ 也不能处置**另一个管理员** —— 这是防止权限滥用的最后一道闸");

        // ⭐ 两个管理员都必须保持原状（status 未变）
        assertEquals("normal", userRow(adminId).get("status"),
                "⭐⭐ 越权请求不得产生任何副作用：**连被尝试处置的管理员自己也仍是 normal**");
        assertEquals("normal", userRow(admin2Id).get("status"),
                "⭐⭐ 被尝试处置的另一个管理员同样必须仍是 normal");

        assertNotNull(admin2, "（admin2 仅用于造数据）");
        System.out.println("[status] ✅ 保护性约束：自处置与处置他管理员均 10003");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 到期自动解除
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 设置 banDays 时写入 ban_until，定时任务能扫到并自动解除")
    void banUntilIsSetAndAutoReleaseWorks() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String token = registerAs(PHONE_USER, "user");
        Long userId = userIdOf(token);

        JsonNode res = setStatus(admin, userId, "muted", 7, "多次发布人身攻击内容");
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);
        assertEquals("muted", res.path("data").path("status").asText());
        assertNotNull(res.path("data").path("banUntil").asText(null),
                "⭐ 响应应返回解禁时间");

        Map<String, Object> row = userRow(userId);
        assertEquals("muted", row.get("status"), "状态应落库");
        assertEquals("多次发布人身攻击内容", row.get("ban_reason"),
                "⭐⭐ reason 必须落库并**同步告知用户**（BR-033）");
        assertNotNull(row.get("ban_until"), "⭐⭐ ban_until 必须写入 —— 否则定时任务扫不到，"
                + "用户会被**永久禁言**而无人察觉");

        // ⭐⭐ 关键：把 ban_until 改成过去，让定时任务的扫描条件成立
        jdbcTemplate.update("UPDATE user SET ban_until = ? WHERE id = ?",
                java.time.LocalDateTime.now().minusMinutes(1), userId);

        // ⭐ 直接调定时任务干活的 Service（不依赖调度器开关）
        int released = maintenanceService.releaseExpiredSanctions(java.time.LocalDateTime.now());
        assertTrue(released >= 1, "⭐⭐ 定时任务应扫到这条到期禁言并解除。实际解除数：" + released);

        Map<String, Object> after = userRow(userId);
        assertEquals("normal", after.get("status"),
                "⭐⭐⭐ **到期必须自动恢复 normal** —— 若不做，用户会发现「明明该解禁了却还是发不了帖」，"
                        + "而平台没有任何提示，这比直接永久封禁更伤信任");
        assertNull(after.get("ban_until"), "⭐ ban_until 应清空");
        assertEquals("多次发布人身攻击内容", after.get("ban_reason"),
                "⭐ ban_reason 保留作为处罚历史（申诉时平台要能说明当时为什么罚他）");

        System.out.println("[status] ✅ 到期自动解除：muted → normal，ban_until 清空，reason 保留");
    }

    // ==================================================================================
    //  ⭐⭐ 四档状态语义
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 四档状态：muted 禁言 / limited 限流 / banned 封禁 / normal 恢复")
    void fourStatusesWork() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String token = registerAs(PHONE_USER, "user");
        Long userId = userIdOf(token);

        // ---- muted ----
        assertEquals(0, setStatus(admin, userId, "muted", 3, "禁言测试").path("code").asInt());
        assertEquals("muted", userRow(userId).get("status"));
        assertNotNull(userRow(userId).get("ban_until"), "禁言有期限");

        // ---- limited（限流：可发布但不进首页列表）----
        JsonNode limited = setStatus(admin, userId, "limited", null, "内容质量差但未违规");
        assertEquals(0, limited.path("code").asInt(),
                "⭐ limited 不需要 banDays（它没有期限概念）");
        assertEquals("limited", userRow(userId).get("status"));
        assertNull(userRow(userId).get("ban_until"),
                "⭐ 限流不该带解禁时间 —— 它的解除靠人工改成 normal");

        // ---- banned + 0 = 永久 ----
        JsonNode banned = setStatus(admin, userId, "banned", 0, "严重违规，永久封禁");
        assertEquals(0, banned.path("code").asInt());
        assertEquals("banned", userRow(userId).get("status"));
        assertNull(userRow(userId).get("ban_until"),
                "⭐⭐ banDays=0 表示**永久** —— ban_until 必须为 null，"
                        + "否则定时任务会在到期时把它自动解封（那与「永久」矛盾）");

        // ---- normal 恢复 ----
        JsonNode normal = setStatus(admin, userId, "normal", null, "申诉通过，恢复账号");
        assertEquals(0, normal.path("code").asInt());
        assertEquals("normal", userRow(userId).get("status"), "应恢复 normal");
        assertNull(userRow(userId).get("ban_until"), "解禁后不应有 ban_until");

        System.out.println("[status] ✅ 四档：muted/limited/banned(永久)/normal 均正确");
    }

    @Test
    @DisplayName("⭐⭐ 禁言立即生效：用户发帖被拒（10007）")
    void mutedUserCannotPost() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String token = registerAs(PHONE_USER, "user");
        Long userId = userIdOf(token);

        assertEquals(0, setStatus(admin, userId, "muted", 7, "禁言生效测试").path("code").asInt());

        // ⭐ 用同一个 token 发帖：必须被拒
        JsonNode post = parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post("/posts")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "content", "管理员状态测试帖-禁言后发帖"))))
                .andExpect(status().isOk()).andReturn());

        assertEquals(10007, post.path("code").asInt(),
                "⭐⭐ 禁言必须**立即生效** —— 若处置后用户还能发帖，那这次处置等于没做。"
                        + "实际：" + post.path("code").asInt() + "：" + post.path("message").asText());

        System.out.println("[status] ✅ 禁言立即生效：发帖被拒 10007");
    }

    // ==================================================================================
    //  ⭐⭐ 审计留痕
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 处置写审计日志（EDIT_USER_STATUS，含前后快照）")
    void statusChangeIsLogged() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = userIdOf(admin);
        String token = registerAs(PHONE_USER, "user");
        Long userId = userIdOf(token);

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", adminId);
        assertEquals(0, setStatus(admin, userId, "muted", 5, "审计留痕测试").path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, target_type, target_id, reason, operator_role, after_snapshot "
                        + "FROM operation_log WHERE operator_id = ? AND action = 'EDIT_USER_STATUS'", adminId);
        assertEquals(1, logs.size(), "⭐⭐ 账号处置是**影响最大的写操作之一**（用户可能立刻无法发言），"
                + "必须可追溯。实际：" + logs.size() + " 条");

        Map<String, Object> log = logs.get(0);
        assertEquals("user", log.get("target_type"), "target 应指向用户");
        assertEquals(String.valueOf(userId), String.valueOf(log.get("target_id")),
                "⭐ target_id 应是被处置的用户");
        assertEquals("审计留痕测试", log.get("reason"),
                "⭐⭐ reason 应写进审计日志（annotation 的 reason = #request.reason）");
        assertEquals("admin", log.get("operator_role"), "⭐ 操作人角色应如实记录");

        String snapshot = String.valueOf(log.get("after_snapshot"));
        assertTrue(snapshot.contains("before") && snapshot.contains("after"),
                "⭐⭐ 快照应含**前后**状态 —— 账号处置必须能回答「改之前是什么状态」。实际：" + snapshot);
        assertTrue(snapshot.contains("muted"), "⭐ 后快照应含新状态");
        assertTrue(snapshot.contains("normal"), "⭐ 前快照应含原状态");

        System.out.println("[status] ✅ 审计：EDIT_USER_STATUS 含 before/after，reason 已记录");
    }

    // ==================================================================================
    //  ⭐ 参数校验与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 参数校验：状态非法 / 缺 banDays / 越界 / 原因为空 → 10001；用户不存在 → 10004")
    void validation() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String token = registerAs(PHONE_USER, "user");
        Long userId = userIdOf(token);

        assertEquals(10001, setStatus(admin, userId, "sleeping", 7, "非法状态").path("code").asInt(),
                "非法状态应被拒");
        assertEquals(10001, setStatus(admin, userId, "muted", null, "缺天数").path("code").asInt(),
                "⭐⭐ muted/banned 缺 banDays 必须报错（跨字段条件约束，注解表达不了）");
        assertEquals(10001, setStatus(admin, userId, "muted", 366, "天数越界").path("code").asInt(),
                "⭐⭐ 天数超过 365 应被拒 —— 一个手滑打成 3650 就是十年");
        assertEquals(10001, setStatus(admin, userId, "muted", -1, "负数").path("code").asInt(),
                "负数天数应被拒");
        assertEquals(10001, setStatus(admin, userId, "muted", 7, "").path("code").asInt(),
                "⭐⭐ reason 为空必须被拒 —— 用户收到「你被禁言 7 天」却不知原因，"
                        + "只会引发申诉与投诉");
        assertEquals(10001, setStatus(admin, userId, "muted", 7, null).path("code").asInt(),
                "reason 缺失同样被拒");

        assertEquals(10004, setStatus(admin, 999999999L, "muted", 7, "不存在").path("code").asInt(),
                "用户不存在应返回 10004");

        System.out.println("[status] ✅ 校验：5 类非法输入 10001，用户不存在 10004");
    }

    @Test
    @DisplayName("⭐⭐ 只有管理员能处置账号")
    void onlyAdminCanChangeStatus() throws Exception {
        String token = registerAs(PHONE_USER, "user");
        Long userId = userIdOf(token);
        String other = registerAs(PHONE_ADMIN2, "user");
        Long otherId = userIdOf(other);

        assertEquals(10003, setStatus(token, otherId, "muted", 7, "普通用户越权").path("code").asInt(),
                "⭐⭐ 普通用户不能处置他人账号");
        assertEquals(10002, setStatus(null, otherId, "muted", 7, "未登录").path("code").asInt(),
                "未登录应 10002");

        System.out.println("[status] ✅ 权限：普通用户 10003 / 未登录 10002");
    }

}
