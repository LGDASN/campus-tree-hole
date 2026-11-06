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
 * ⭐⭐ 操作日志的验证 —— {@code GET /admin/operation-logs}（3.11.3）。
 *
 * <h2>本类守的四条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 只读：没有删除接口</b></li>
 *   <li><b>⭐⭐ 按 targetId 反查</b>（"这条帖子被谁动过"）</li>
 *   <li><b>⭐⭐ 快照不含内容原文</b>（与 TTL 销毁不冲突）</li>
 *   <li><b>⭐ 筛选、分页、时间区间、权限</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminOperationLogApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_ADMIN = "13990000291";
    private static final String PHONE_AUDITOR = "13990000292";
    private static final String PHONE_USER = "13990000293";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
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

    /** 直接插一条操作日志（写入侧已由各接口的 @LogOperation 覆盖，这里只需验证读） */
    private Long insertLog(Long operatorId, String role, String action, String targetType,
                           Long targetId, String reason, String beforeJson, String afterJson) {
        jdbcTemplate.update(
                "INSERT INTO operation_log (operator_id, operator_role, action, target_type, "
                        + "target_id, reason, before_snapshot, after_snapshot) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                operatorId, role, action, targetType, targetId, reason, beforeJson, afterJson);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM operation_log WHERE operator_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, operatorId);
    }

    private JsonNode list(String token, String... kv) throws Exception {
        var req = get("/admin/operation-logs");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode findItem(JsonNode res, Long logId) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("logId").asLong() == logId) {
                return n;
            }
        }
        return null;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 只读：没有删除接口
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 只有 GET，没有任何删除日志的接口（审计不可篡改）")
    void noDeleteEndpointExists() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = userIdOf(admin);
        // ⭐ 先造一条真实日志，验证"删不掉"
        Long logId = insertLog(adminId, "admin", "EDIT_WORD", "word", 1L, "待删测试", null, "{\"id\":1}");

        // ⚠️ 本项目全局异常处理器把 405 转成 **HTTP 200 + 业务错误码**，
        //    因此不能只看 HTTP 状态，必须看业务码。
        JsonNode del = parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/admin/operation-logs/" + logId)
                                .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn());
        assertFalse(del.path("code").asInt() == 0,
                "⭐⭐⭐ 删除单条日志的业务码不能是 0（成功）—— "
                        + "审计日志**绝不能有删除接口**：日志的价值就在不可篡改，"
                        + "**滥用者第一步就是删掉自己的记录**。实际响应：" + del);

        // ⭐ 清空日志的接口也不存在
        JsonNode delAll = parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/admin/operation-logs")
                                .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn());
        assertFalse(delAll.path("code").asInt() == 0,
                "⭐ 不存在「清空日志」接口，实际响应：" + delAll);

        // ⭐⭐⭐ 最硬的证据：日志行仍然在库里
        Integer stillThere = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE id = ?", Integer.class, logId);
        assertEquals(1, stillThere,
                "⭐⭐⭐ 删除请求**没有真的删掉日志** —— 这是审计不可篡改的最终证据");

        System.out.println("[oplog] ✅ 只读：DELETE 业务码非 0（" + del.path("code").asInt()
                + "），且日志行仍在库中");
    }

    // ==================================================================================
    //  ⭐⭐ 按 targetId 反查
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 按 targetId 反查「这条帖子被谁动过、按什么理由」")
    void queryByTargetId() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = userIdOf(admin);
        Long postId = 888801L;

        insertLog(adminId, "admin", "BLOCK_POST", "post", postId, "包含人身攻击内容",
                "{\"status\":\"published\"}", "{\"status\":\"blocked\"}");
        insertLog(adminId, "admin", "LIMIT_POST", "post", 888802L, "内容质量差",
                "{\"status\":\"published\"}", "{\"status\":\"limited\"}");

        JsonNode res = list(admin, "targetId", String.valueOf(postId));
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);
        assertEquals(1, res.path("data").path("list").size(),
                "⭐⭐ 按 targetId 反查应只命中那条帖子的日志 —— "
                        + "回答「这条帖子被谁动过、按什么理由」是审计的核心场景。实际："
                        + res.path("data").path("list").size());

        JsonNode item = res.path("data").path("list").get(0);
        assertEquals("BLOCK_POST", item.path("action").asText());
        assertEquals("包含人身攻击内容", item.path("reason").asText(),
                "⭐ 理由必须能查到（审计要能回答「为什么」）");
        assertEquals(postId, item.path("targetId").asLong());

        System.out.println("[oplog] ✅ 按 targetId 反查：命中 1 条（BLOCK_POST + 理由）");
    }

    // ==================================================================================
    //  ⭐⭐ 快照不含内容原文
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 快照只含变更字段，不含内容原文（与 TTL 销毁不冲突）")
    void snapshotHasOnlyChangedFields() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = userIdOf(admin);
        Long postId = 888803L;

        // ⭐ 模拟一次"合规"的处置快照：只有 status
        Long logId = insertLog(adminId, "admin", "BLOCK_POST", "post", postId,
                "包含人身攻击内容",
                "{\"status\":\"published\"}",
                "{\"status\":\"blocked\",\"postStatus\":\"blocked\",\"notified\":true}");

        JsonNode item = findItem(list(admin, "size", "100"), logId);
        assertNotNull(item, "应能查到日志");

        String before = item.path("beforeSnapshot").asText();
        String after = item.path("afterSnapshot").asText();

        // ⭐ 快照里应有变更字段
        assertTrue(before.contains("published"), "⭐ 前快照应含原状态，实际：" + before);
        assertTrue(after.contains("blocked"), "⭐ 后快照应含新状态，实际：" + after);

        // ⭐⭐ 关键：快照里不该出现内容正文
        String raw = item.toString();
        assertFalse(raw.contains("正文") || raw.contains("content"),
                "⭐⭐ 快照**不该含内容原文** —— operation_log 是长期保留的表，"
                        + "若把正文抄进去，内容「删了还在」："
                        + "用户以为过期消失了，管理员却随时能读到原文，"
                        + "**这与 TTL 销毁机制直接冲突**。实际：" + raw);

        System.out.println("[oplog] ✅ 快照：只含 status 等变更字段，无正文");
    }

    // ==================================================================================
    //  ⭐ 筛选
    // ==================================================================================

    @Test
    @DisplayName("⭐ 按 operatorId / action / targetType / 时间范围筛选")
    void filtersWork() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long adminId = userIdOf(admin);
        Long auditorId = userIdOf(auditor);

        Long l1 = insertLog(adminId, "admin", "EDIT_WORD", "word", 1L, "新增敏感词", null, "{\"id\":1}");
        Long l2 = insertLog(auditorId, "auditor", "BLOCK_POST", "post", 2L, "屏蔽内容",
                "{\"status\":\"published\"}", "{\"status\":\"blocked\"}");

        // ---- operatorId ----
        JsonNode byOperator = list(admin, "operatorId", String.valueOf(adminId), "size", "100");
        assertNotNull(findItem(byOperator, l1), "应含管理员自己的日志");
        assertEquals(null, findItem(byOperator, l2), "不该含审核员的日志");

        // ---- action ----
        JsonNode byAction = list(admin, "action", "BLOCK_POST", "size", "100");
        assertNotNull(findItem(byAction, l2), "应含 BLOCK_POST");
        assertEquals(null, findItem(byAction, l1), "不该含 EDIT_WORD");

        // ---- targetType ----
        JsonNode byTarget = list(admin, "targetType", "word", "size", "100");
        assertNotNull(findItem(byTarget, l1), "应含 word 类日志");
        assertEquals(null, findItem(byTarget, l2), "不该含 post 类日志");

        // ---- 时间范围（未来时间 → 空）----
        String future = java.time.LocalDateTime.now().plusDays(1).toString();
        JsonNode futureRange = list(admin, "startTime", future, "size", "100");
        assertEquals(0, futureRange.path("data").path("list").size(),
                "⭐ 未来时间起的范围应查不到记录");

        // ---- 时间区间颠倒 → 10001 ----
        String past = java.time.LocalDateTime.now().minusDays(1).toString();
        assertEquals(10001, list(admin, "startTime", future, "endTime", past).path("code").asInt(),
                "⭐ 时间区间颠倒必须报错 —— 静默返回空列表会让管理员以为"
                        + "「这段时间没人动过」，而不是「我参数传错了」");

        System.out.println("[oplog] ✅ 筛选：operatorId/action/targetType/时间 均生效");
    }

    @Test
    @DisplayName("⭐ 分页结构 + 倒序 + 参数校验")
    void paginationAndValidation() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long adminId = userIdOf(admin);
        for (int i = 1; i <= 3; i++) {
            insertLog(adminId, "admin", "EDIT_PARAM", "config", 0L, "改参数" + i, null, "{\"k\":" + i + "}");
        }

        JsonNode res = list(admin, "page", "1", "size", "2");
        JsonNode data = res.path("data");
        assertEquals(2, data.path("list").size(), "size=2 应返回 2 条");
        assertTrue(data.path("total").asLong() >= 3, "⭐ 审计需要 total（「共 N 条」）");
        assertEquals(1, data.path("page").asInt());
        assertEquals(2, data.path("size").asInt());

        // ⭐ 倒序：最新在前
        long first = data.path("list").get(0).path("logId").asLong();
        long second = data.path("list").get(1).path("logId").asLong();
        assertTrue(first > second, "⭐ 应按时间/ID 倒序（审计习惯：先看最近发生了什么）");

        assertEquals(10001, list(admin, "page", "0").path("code").asInt(), "page 从 1 起");
        assertEquals(10001, list(admin, "size", "101").path("code").asInt(), "size 超 100 应被拒");

        System.out.println("[oplog] ✅ 分页：total/page/size 正确，倒序，参数校验生效");
    }

    // ==================================================================================
    //  ⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只有管理员能看操作日志")
    void onlyAdminCanRead() throws Exception {
        String user = registerAs(PHONE_USER, "user");
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        assertEquals(10003, list(user, "size", "10").path("code").asInt(),
                "⭐⭐ 普通用户不能看操作日志（里面有全部管理动作）");
        assertEquals(10003, list(auditor, "size", "10").path("code").asInt(),
                "⭐⭐ **审核员也不能看** —— 日志里包含其他审核员的处置记录与操作习惯，"
                        + "只对管理员开放");
        assertEquals(10002, list(null, "size", "10").path("code").asInt(), "未登录应 10002");

        System.out.println("[oplog] ✅ 权限：普通用户/审核员 10003，未登录 10002");
    }
}
