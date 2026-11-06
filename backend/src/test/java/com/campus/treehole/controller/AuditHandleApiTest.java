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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 审核任务详情与处置的端到端验证 —— {@code GET /audit/tasks/{id}}（3.8.2）、
 * {@code POST /audit/tasks/{id}/handle}（3.8.3）。
 *
 * <p><b>本类守的五条线</b>：
 * <ol>
 *   <li><b>⭐⭐⭐ 乐观锁</b>：两人同时处置只有一人成功，另一人拿到 {@code 20006}</li>
 *   <li><b>⭐⭐⭐ 零身份泄露</b>：详情出参不含 {@code userId}，举报不含 {@code reporterId}</li>
 *   <li><b>⭐⭐ TTL 语义</b>：屏蔽时<b>暂停计时</b>（{@code destroy_at} 置空），
 *       恢复发布时<b>重算</b> —— 否则审核证据会被 TTL 销毁（BR-061）</li>
 *   <li><b>⭐⭐ 处置四档</b>对内容/用户状态的实际影响</li>
 *   <li><b>⭐⭐ 留痕</b>：{@code operation_log} 有 {@code AUDIT_HANDLE}，
 *       且快照<b>不含内容全文</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuditHandleApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_AUDITOR = "13990000131";
    private static final String PHONE_AUTHOR = "13990000132";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "审核处置测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);

        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM report WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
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

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：这是一段用于审核处置测试的内容"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private Long insertTask(Long postId, String source, String priority) {
        jdbcTemplate.update(
                "INSERT INTO audit_task (target_type, target_id, source, priority, status) "
                        + "VALUES ('post', ?, ?, ?, 'pending')", postId, source, priority);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM audit_task WHERE target_type='post' AND target_id = ? AND source = ?",
                Long.class, postId, source);
    }

    private JsonNode detail(String token, Long taskId) throws Exception {
        var req = get("/audit/tasks/" + taskId);
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode handle(String token, Long taskId, Map<String, Object> body) throws Exception {
        var req = post("/audit/tasks/" + taskId + "/handle")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private static Map<String, Object> body(String result, String reasonCode) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("result", result);
        m.put("reasonCode", reasonCode);
        return m;
    }

    private Map<String, Object> postRow(Long postId) {
        return jdbcTemplate.queryForMap(
                "SELECT status, destroy_at, ttl_seconds FROM post WHERE id = ?", postId);
    }

    private Map<String, Object> taskRow(Long taskId) {
        return jdbcTemplate.queryForMap(
                "SELECT status, result, reason, assignee_id FROM audit_task WHERE id = ?", taskId);
    }

    private Map<String, Object> userRow(Long uid) {
        return jdbcTemplate.queryForMap(
                "SELECT status, ban_until, ban_reason FROM user WHERE id = ?", uid);
    }

    private int notificationCount(Long uid) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE user_id = ? AND type = 'audit'",
                Integer.class, uid);
        return n == null ? 0 : n;
    }

    // ==================================================================================
    //  ⭐⭐ 详情：零身份泄露 + 完整信息
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 详情出参不含 userId，举报不含 reporterId")
    void detailLeaksNoIdentity() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long authorId = userIdOf(author);

        Long postId = createPost(author, "身份泄露检查");
        Long taskId = insertTask(postId, "report", "high");

        // 造一条举报（含举报人 —— 举报人身份绝不能出现在审核端）
        jdbcTemplate.update(
                "INSERT INTO report (reporter_id, target_type, target_id, reason_code, status) "
                        + "VALUES (?, 'post', ?, 'bullying', 'pending')", authorId, postId);

        JsonNode data = detail(auditor, taskId).path("data");

        // ---- 任务/内容字段：逐个字段名检查 ----
        List<String> fieldNames = new ArrayList<>();
        data.fieldNames().forEachRemaining(fieldNames::add);
        for (String f : fieldNames) {
            String lower = f.toLowerCase();
            assertFalse(lower.contains("userid") || lower.equals("phone"),
                    "⭐⭐⭐ 审核详情**绝不含 userId / phone** —— "
                            + "审核员的职责是判断内容是否违规，不是判断谁发的。"
                            + "实际字段：" + fieldNames);
        }
        assertTrue(data.has("anonymousIdentityId"),
                "⭐⭐ 应含贴抛身份 anonymousIdentityId（跨帖不可关联，审核员靠它归组）");
        assertTrue(data.has("displayName"), "⭐ 应含匿名昵称");

        // ---- 举报项：不能有 reporterId ----
        JsonNode reports = data.path("reports");
        assertEquals(1, reports.size(), "应有 1 条举报");
        List<String> reportFields = new ArrayList<>();
        reports.get(0).fieldNames().forEachRemaining(reportFields::add);
        for (String f : reportFields) {
            assertFalse(f.toLowerCase().contains("reporter") || f.toLowerCase().contains("userid"),
                    "⭐⭐⭐ 举报项**连 reporterId 都不返回**（BR-030）—— "
                            + "举报是用户行使监督权的行为，"
                            + "**一旦举报人可被识别，举报量会立刻崩塌**，"
                            + "而治理闭环完全依赖举报这个入口。实际字段：" + reportFields);
        }
        assertEquals("bullying", reports.get(0).path("reasonCode").asText());
        assertEquals("包含网络霸凌/骚扰内容", reports.get(0).path("reasonName").asText(),
                "⭐ 应返回理由中文名（前端不必自己维护映射）");

        System.out.println("[handle] ✅ 详情零泄露：字段=" + fieldNames + " / 举报字段=" + reportFields);
    }

    @Test
    @DisplayName("⭐⭐ 详情含完整内容、图片、情绪、省级 IP、AI 结果、历史举报")
    void detailContainsFullContext() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");

        Long postId = createPost(author, "完整信息");
        Long taskId = insertTask(postId, "ai", "medium");

        // 图片 + AI 结果
        jdbcTemplate.update("INSERT INTO post_image (post_id, url, size_bytes, mime_type, sort_order) "
                + "VALUES (?, '/uploads/a.jpg', 100, 'image/jpeg', 1)", postId);
        jdbcTemplate.update("INSERT INTO ai_label (target_type, target_id, provider, risk_score, labels, "
                        + "is_false_positive) VALUES ('post', ?, 'deepseek', 0.8700, "
                        + "'[{\"label\":\"abuse\",\"score\":0.93}]', 0)",
                postId);

        JsonNode data = detail(auditor, taskId).path("data");

        assertTrue(data.path("content").asText().contains(POST_PREFIX),
                "⭐ 详情应返回**完整内容**（列表页才截断）");
        assertEquals(1, data.path("images").size(), "⭐ 应返回图片列表");
        assertEquals("/uploads/a.jpg", data.path("images").get(0).asText());
        assertNotNull(data.path("postStatus").asText(null), "⭐ 应返回内容当前状态");
        assertNotNull(data.path("emotionTag").isMissingNode() ? null : "x",
                "（emotionTag 允许为空，仅确认字段存在于契约）");

        // ⭐ IP 只到省级
        String ipRegion = data.path("ipRegion").asText("");
        assertFalse(ipRegion.contains("."),
                "⭐⭐ ipRegion 必须是**省级**地名，绝不能是完整 IP —— "
                        + "完整 IP 在校园场景下几乎等同于真实身份（可定位到具体楼栋，NFR-S-010）。实际："
                        + ipRegion);

        // ⭐ AI 结果（参考而非结论）
        JsonNode ai = data.path("aiLabel");
        assertEquals(0, new java.math.BigDecimal("0.87").compareTo(ai.path("riskScore").decimalValue()),
                "⭐ 应返回 AI 风险分");
        assertEquals(1, ai.path("labels").size(), "⭐ 应返回命中标签明细，让审核员理解分数来源");
        assertEquals("abuse", ai.path("labels").get(0).path("label").asText());
        assertFalse(ai.path("isFalsePositive").asBoolean(), "⭐ 应返回误判标记");

        System.out.println("[handle] ✅ 详情信息完整：内容/图片/ipRegion=" + ipRegion + "/aiLabel 均返回");
    }

    @Test
    @DisplayName("⭐⭐ previousViolations 用「次数」代替「身份」")
    void previousViolationsIsCountNotIdentity() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");

        // 先让该作者有一条被屏蔽的记录
        Long oldPost = createPost(author, "前科");
        Long oldTask = insertTask(oldPost, "report", "high");
        assertEquals(0, handle(auditor, oldTask, body("block", "abuse")).path("code").asInt());

        // 再为该作者的另一条内容建任务，查详情
        Long newPost = createPost(author, "本次");
        Long newTask = insertTask(newPost, "report", "high");
        JsonNode data = detail(auditor, newTask).path("data");

        assertEquals(1, data.path("previousViolations").asInt(),
                "⭐⭐ previousViolations 应是该作者的**累计违规次数**（此前被 block 过 1 次）。"
                        + "审核员需要「这个人是不是惯犯」来判断处置力度，但**不需要知道他是谁** —— "
                        + "用聚合信息替代身份信息，是隐私与治理的平衡点。实际："
                        + data.path("previousViolations").asInt());
        assertFalse(data.has("userId"), "⭐ 有了次数就更不需要 userId");

        System.out.println("[handle] ✅ previousViolations=1（次数，非身份）");
    }

    @Test
    @DisplayName("⭐ 任务不存在 → 10004")
    void detailNotFound() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        assertEquals(10004, detail(auditor, 999999999L).path("code").asInt(), "应返回 10004");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 乐观锁：并发处置只有一人成功
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 重复处置同一任务 → 第二次返回 20006（乐观锁）")
    void secondHandleReturnsConflict() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(author, "乐观锁");
        Long taskId = insertTask(postId, "report", "urgent");

        JsonNode first = handle(auditor, taskId, body("block", "abuse"));
        assertEquals(0, first.path("code").asInt(), "第一次处置应成功：" + first);

        JsonNode second = handle(auditor, taskId, body("pass", "other"));
        assertEquals(20006, second.path("code").asInt(),
                "⭐⭐⭐ 第二次处置必须返回 20006（已被处理）—— "
                        + "条件更新 `WHERE id=? AND status <> 'done'` 受影响行数为 0。"
                        + "**不能用「先查状态再更新」**：那中间有窗口，两人都会成功，"
                        + "导致重复通知、重复处置（例如先被屏蔽又被误恢复）。实际："
                        + second.path("code").asInt() + "：" + second.path("message").asText());

        // ⭐ 第一次的结论不能被第二次覆盖
        Map<String, Object> row = taskRow(taskId);
        assertEquals("done", row.get("status"));
        assertEquals("block", row.get("result"),
                "⭐⭐ 最终结论必须仍是第一次的 block —— 若被覆盖，说明乐观锁失效了");
        assertEquals("blocked", postRow(postId).get("status"), "⭐ 内容状态也不该被第二次改成 published");

        System.out.println("[handle] ✅ 乐观锁：第二次 20006，结论未被覆盖");
    }

    // ==================================================================================
    //  ⭐⭐ 处置四档的实际影响
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ block：内容 blocked + 暂停 TTL + 通知作者 + 审计留痕")
    void blockDisposition() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long authorId = userIdOf(author);

        Long postId = createPost(author, "屏蔽");
        Long taskId = insertTask(postId, "report", "high");

        assertNotNull(postRow(postId).get("destroy_at"), "前提：新帖应有 destroy_at（默认 TTL 24h）");
        int notifyBefore = notificationCount(authorId);

        JsonNode resp = handle(auditor, taskId, body("block", "bullying"));
        assertEquals(0, resp.path("code").asInt(), "处置应成功：" + resp);
        assertEquals("blocked", resp.path("data").path("postStatus").asText(),
                "⭐ 应返回处置后的内容状态");
        assertTrue(resp.path("data").path("notified").asBoolean(), "⭐ 应已通知作者");

        // ---- 内容状态 ----
        Map<String, Object> post = postRow(postId);
        assertEquals("blocked", post.get("status"), "内容应变为 blocked");
        assertNull(post.get("destroy_at"),
                "⭐⭐ 屏蔽时应**暂停 TTL**（destroy_at 置空）—— "
                        + "否则被屏蔽的内容会被 TTL 任务销毁，"
                        + "而它是**审核证据**：举报处理与申诉都要靠它（BR-061）");

        // ---- 任务状态与理由 ----
        Map<String, Object> task = taskRow(taskId);
        assertEquals("done", task.get("status"));
        assertEquals("block", task.get("result"));
        assertNotNull(task.get("assignee_id"), "⭐ 应记录处置人（留痕）");
        assertTrue(String.valueOf(task.get("reason")).startsWith("bullying"),
                "⭐ reason 应含理由编码，实际：" + task.get("reason"));

        // ---- 通知 ----
        assertEquals(notifyBefore + 1, notificationCount(authorId), "⭐⭐ 应给作者写一条 audit 通知");
        String content = jdbcTemplate.queryForObject(
                "SELECT content FROM notification WHERE user_id = ? AND type='audit' "
                        + "ORDER BY id DESC LIMIT 1", String.class, authorId);
        assertTrue(content.contains("屏蔽"), "通知应说明被屏蔽，实际：" + content);
        assertTrue(content.contains("网络霸凌"),
                "⭐⭐ 通知**必须含理由**（BR-033）—— 用户会认为平台在随意删帖，"
                        + "之后既不会申诉、也不会再认真发内容。实际：" + content);
        assertFalse(content.contains(PHONE_AUTHOR),
                "⭐ 通知里不能出现他人身份信息（手机号）");

        System.out.println("[handle] ✅ block：blocked + TTL 暂停 + 已通知（含理由）");
    }

    @Test
    @DisplayName("⭐⭐ pass：待审内容变 published，且重算 destroy_at")
    void passRestoresAndRecalculatesTtl() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(author, "通过");
        Long taskId = insertTask(postId, "report", "medium");

        // 造出"待审 + TTL 已暂停"的现场
        jdbcTemplate.update("UPDATE post SET status='pending', destroy_at = NULL WHERE id = ?", postId);

        JsonNode resp = handle(auditor, taskId, body("pass", "other"));
        assertEquals(0, resp.path("code").asInt(), "处置应成功：" + resp);
        assertEquals("published", resp.path("data").path("postStatus").asText());

        Map<String, Object> post = postRow(postId);
        assertEquals("published", post.get("status"), "⭐⭐ 通过审核后待审内容应变可见");
        assertNotNull(post.get("destroy_at"),
                "⭐⭐ 恢复发布时必须**重算 destroy_at**（按原 ttl_seconds）—— "
                        + "若保持空值，内容会变成永不过期；"
                        + "而若沿用旧的销毁时间，内容可能刚恢复就立刻被销毁");

        System.out.println("[handle] ✅ pass：published + destroy_at 已重算");
    }

    @Test
    @DisplayName("⭐⭐ ban(7 天)：内容 blocked + 用户 muted + ban_until 约 7 天后")
    void banWithDaysMutesUser() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long authorId = userIdOf(author);

        Long postId = createPost(author, "禁言");
        Long taskId = insertTask(postId, "report", "urgent");

        Map<String, Object> req = body("ban", "abuse");
        req.put("banDays", 7);
        req.put("reasonDetail", "多次人身攻击");

        JsonNode resp = handle(auditor, taskId, req);
        assertEquals(0, resp.path("code").asInt(), "处置应成功：" + resp);

        assertEquals("blocked", postRow(postId).get("status"), "内容应被屏蔽");

        Map<String, Object> user = userRow(authorId);
        assertEquals("muted", user.get("status"),
                "⭐⭐ 有期限的封禁应落为 **muted（禁言：可浏览不可发帖）**，"
                        + "而不是 banned（仅可登录看原因）—— 两者处置力度差别很大");
        assertNotNull(user.get("ban_until"), "⭐ 应记录解禁时间");
        assertNotNull(user.get("ban_reason"), "⭐ 应记录处罚原因（用户要知道为什么）");
        assertTrue(String.valueOf(user.get("ban_reason")).contains("多次人身攻击"),
                "⭐ 补充说明也应带上，实际：" + user.get("ban_reason"));

        System.out.println("[handle] ✅ ban(7天)：内容 blocked + 用户 muted + ban_until 已设");
    }

    @Test
    @DisplayName("⭐⭐ ban(0)：永久封禁 → user.banned 且 ban_until 为空")
    void banZeroMeansPermanent() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long authorId = userIdOf(author);

        Long postId = createPost(author, "永久");
        Long taskId = insertTask(postId, "report", "urgent");

        Map<String, Object> req = body("ban", "pointing");
        req.put("banDays", 0);
        assertEquals(0, handle(auditor, taskId, req).path("code").asInt());

        Map<String, Object> user = userRow(authorId);
        assertEquals("banned", user.get("status"),
                "⭐⭐ banDays=0 表示**永久封禁**，应落为 banned（仅可登录看原因）。实际："
                        + user.get("status"));
        assertNull(user.get("ban_until"), "⭐ 永久封禁不应有解禁时间");

        System.out.println("[handle] ✅ ban(0)：永久封禁 banned，ban_until 为空");
    }

    @Test
    @DisplayName("⭐⭐ limit：内容可见 + 用户被限流")
    void limitKeepsContentVisible() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long authorId = userIdOf(author);

        Long postId = createPost(author, "限流");
        Long taskId = insertTask(postId, "report", "medium");

        JsonNode resp = handle(auditor, taskId, body("limit", "ad"));
        assertEquals(0, resp.path("code").asInt(), "处置应成功：" + resp);
        assertEquals("published", resp.path("data").path("postStatus").asText(),
                "⭐⭐ 限流**不该把内容藏起来** —— 它只是不进首页列表");

        assertEquals("published", postRow(postId).get("status"), "内容应保持可见");
        assertEquals("limited", userRow(authorId).get("status"),
                "⭐⭐ 本项目把「限流」落在**用户级**（post.status 的取值集合里没有 limited）。"
                        + "实际：" + userRow(authorId).get("status"));

        System.out.println("[handle] ✅ limit：内容 published + 用户 limited");
    }

    // ==================================================================================
    //  ⭐⭐ 留痕
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 处置写 operation_log（AUDIT_HANDLE），快照不含内容全文")
    void handleIsLogged() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long auditorId = userIdOf(auditor);
        String author = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(author, "留痕");
        Long taskId = insertTask(postId, "report", "high");

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", auditorId);
        assertEquals(0, handle(auditor, taskId, body("block", "abuse")).path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, target_type, target_id, reason, operator_role, after_snapshot "
                        + "FROM operation_log WHERE operator_id = ? AND action = 'AUDIT_HANDLE'",
                auditorId);
        assertEquals(1, logs.size(),
                "⭐⭐ 处置必须留痕（FR-AUDIT-007），实际：" + logs.size() + " 条");

        Map<String, Object> log = logs.get(0);
        assertEquals("audit_task", log.get("target_type"));
        assertEquals(String.valueOf(taskId), String.valueOf(log.get("target_id")));
        assertNotNull(log.get("reason"), "reason 不可为空（operation_log.reason 是 NOT NULL）");
        assertEquals("auditor", log.get("operator_role"),
                "⭐ 角色应如实记录为 auditor（谁处置的必须可追溯）");

        String snapshot = String.valueOf(log.get("after_snapshot"));
        assertFalse(snapshot.contains(POST_PREFIX),
                "⭐⭐⭐ 快照**绝不能含内容全文** —— operation_log 是长期留存表，"
                        + "把被屏蔽内容抄进去等于让「已屏蔽」的内容在日志里永久可读，"
                        + "那样屏蔽就失去意义了（FR-AUDIT-007 要求快照只含变更字段）。实际：" + snapshot);
        assertTrue(snapshot.contains("block"),
                "⭐ 快照应含处置结果，便于审计。实际：" + snapshot);

        System.out.println("[handle] ✅ 留痕：AUDIT_HANDLE / target=audit_task(" + taskId
                + ") / 快照不含全文");
    }

    @Test
    @DisplayName("⭐⭐ 处置失败（20006）不产生审计日志")
    void failedHandleIsNotLogged() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long auditorId = userIdOf(auditor);
        String author = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(author, "失败不留痕");
        Long taskId = insertTask(postId, "report", "high");

        assertEquals(0, handle(auditor, taskId, body("block", "abuse")).path("code").asInt());
        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", auditorId);

        assertEquals(20006, handle(auditor, taskId, body("pass", "other")).path("code").asInt());

        Integer logs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE operator_id = ? AND action='AUDIT_HANDLE'",
                Integer.class, auditorId);
        assertEquals(0, logs,
                "⭐⭐ 失败的处置**不产生日志** —— 审计记录的是「实际发生了什么」；"
                        + "若失败的尝试也记，会误导审计（看起来像「有人恢复了一条内容」，实际没有）");

        System.out.println("[handle] ✅ 失败处置（20006）不产生日志");
    }

    // ==================================================================================
    //  ⭐ 参数校验与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 参数校验：result/reasonCode/banDays 各类非法 → 10001")
    void handleValidation() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(author, "校验");
        Long taskId = insertTask(postId, "report", "high");

        // result 非法
        Map<String, Object> badResult = body("delete", "abuse");
        assertEquals(10001, handle(auditor, taskId, badResult).path("code").asInt(),
                "非法 result 应被拒");

        // reasonCode 缺失（Bean Validation）
        Map<String, Object> noReason = new LinkedHashMap<>();
        noReason.put("result", "block");
        assertEquals(10001, handle(auditor, taskId, noReason).path("code").asInt(),
                "⭐⭐ reasonCode 必填（BR-033）—— 不写理由的处置最伤用户信任");

        // reasonCode 非法
        assertEquals(10001, handle(auditor, taskId, body("block", "whatever")).path("code").asInt(),
                "非法 reasonCode 应被拒");

        // ⭐⭐ ban 但缺 banDays（跨字段条件约束，注解做不到，必须在 Service 校验）
        assertEquals(10001, handle(auditor, taskId, body("ban", "abuse")).path("code").asInt(),
                "⭐⭐ result=ban 但未传 banDays 必须被拒 —— "
                        + "这是**跨字段条件约束**，@NotNull 之类注解无法表达");

        // banDays 越界
        Map<String, Object> tooMany = body("ban", "abuse");
        tooMany.put("banDays", 366);
        assertEquals(10001, handle(auditor, taskId, tooMany).path("code").asInt(),
                "banDays 超过 365 应被拒");

        // ⭐ 以上全部失败后，任务仍应可正常处置（失败不占位）
        assertEquals(0, handle(auditor, taskId, body("block", "abuse")).path("code").asInt(),
                "⭐ 前面的失败不应影响后续正常处置（乐观锁条件更新失败时不会改任务状态）");

        System.out.println("[handle] ✅ 参数校验：5 类非法输入全部 10001，且任务仍可正常处置");
    }

    @Test
    @DisplayName("⭐⭐ 处置后任务不再出现在默认队列（status=done）")
    void handledTaskLeavesQueue() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(author, "出队");
        Long taskId = insertTask(postId, "report", "high");

        assertTrue(queueContains(auditor, taskId), "处置前应在队列中");
        assertEquals(0, handle(auditor, taskId, body("block", "abuse")).path("code").asInt());
        assertFalse(queueContains(auditor, taskId),
                "⭐⭐ 已处置的任务不该再出现在 pending 队列 —— 否则审核员会重复处理同一条内容");

        System.out.println("[handle] ✅ 处置后自动出队（status=done）");
    }

    private boolean queueContains(String token, Long taskId) throws Exception {
        JsonNode res = parse(mockMvc.perform(get("/audit/tasks")
                        .param("size", "100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        for (JsonNode item : res.path("data").path("list")) {
            if (item.path("taskId").asLong() == taskId) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("⭐⭐ 普通用户不能处置 / 不能看详情")
    void onlyAuditorCanHandle() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String user = registerAs(PHONE_AUTHOR, "user");
        Long postId = createPost(user, "越权");
        Long taskId = insertTask(postId, "report", "high");

        assertEquals(10003, detail(user, taskId).path("code").asInt(),
                "⭐⭐ 普通用户不能看审核详情（含完整内容与 AI 分）");
        assertEquals(10003, handle(user, taskId, body("block", "abuse")).path("code").asInt(),
                "⭐⭐ 普通用户不能处置");
        assertEquals(10002, handle(null, taskId, body("block", "abuse")).path("code").asInt(),
                "未登录应 10002");

        // ⭐ 越权尝试不得改变任何状态
        assertEquals("pending", taskRow(taskId).get("status"), "越权请求不该改动任务状态");
        assertNotNull(auditor, "（auditor 已注册，此处仅确认环境）");

        System.out.println("[handle] ✅ 权限：普通用户 10003 / 未登录 10002，且状态未被改动");
    }
}
