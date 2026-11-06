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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 管理端用户列表的验证 —— {@code GET /admin/users}（3.11.1）。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 手机号脱敏</b>（管理端也不给完整号码）</li>
 *   <li><b>⭐⭐⭐ 手机号精确匹配</b>：传号段直接报错，不能枚举</li>
 *   <li><b>⭐⭐ 不返回 passwordHash 等敏感字段</b></li>
 *   <li><b>⭐⭐ 筛选与分页正确</b>，非法枚举值报错</li>
 *   <li><b>⭐ 权限：仅管理员</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminUserApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_ADMIN = "13990000271";
    private static final String PHONE_USER = "13990000272";
    private static final String PHONE_MUTED = "13990000273";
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
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM report WHERE reporter_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM post WHERE content LIKE ?", "管理员用户测试帖-%");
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

    private JsonNode list(String token, String... kv) throws Exception {
        var req = get("/admin/users");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode findItem(JsonNode res, Long userId) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("userId").asLong() == userId) {
                return n;
            }
        }
        return null;
    }

    private JsonNode findItemByPhoneMask(JsonNode res, String maskedPhone) {
        for (JsonNode n : res.path("data").path("list")) {
            if (maskedPhone.equals(n.path("phone").asText())) {
                return n;
            }
        }
        return null;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 手机号脱敏
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 管理端手机号也脱敏（138****0000），且绝不出现完整号码")
    void phoneIsMaskedEvenForAdmin() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        registerAs(PHONE_USER, "user");

        JsonNode res = list(admin, "size", "100");
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        // ⭐ 找到测试用户（用脱敏形式）
        JsonNode item = findItemByPhoneMask(res, "139****0272");
        assertNotNull(item,
                "⭐⭐⭐ 手机号应被脱敏为 139****0272 —— 管理端也不给完整号码。实际列表："
                        + res.path("data").path("list"));

        // ⭐ 整个响应里不能出现完整手机号
        String raw = res.toString();
        assertFalse(raw.contains(PHONE_USER),
                "⭐⭐⭐ 响应体里**绝不能出现完整手机号** —— "
                        + "管理员是学生团队成员，不是平台正式员工，"
                        + "**没有理由知道其他同学的完整手机号**");
        assertTrue(item.path("phone").asText().contains("****"),
                "⭐ 脱敏形式应含 ****，实际：" + item.path("phone").asText());

        System.out.println("[admin] ✅ 手机号脱敏：" + item.path("phone").asText());
    }

    // ==================================================================================
    //  ⭐⭐⭐ 精确匹配（防号段枚举）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 按手机号查询必须精确：传号段直接报错（不能枚举）")
    void phoneQueryMustBeExact() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        registerAs(PHONE_USER, "user");

        // ⭐ 传号段 → 报错，而不是"列出所有 139 开头的用户"
        JsonNode segment = list(admin, "phone", "139");
        assertEquals(10001, segment.path("code").asInt(),
                "⭐⭐⭐ 传号段必须报错 —— 若支持 `LIKE '139%'`，"
                        + "就等于给管理员提供了一个**号段枚举接口**，"
                        + "可被用来批量试探哪些号码注册过。实际：" + segment.path("message").asText());

        assertEquals(10001, list(admin, "phone", "1399000027").path("code").asInt(),
                "⭐ 传部分号码也应报错（必须完整 11 位）");

        // ⭐ 传完整号码 → 精确命中 1 条
        JsonNode exact = list(admin, "phone", PHONE_USER);
        assertEquals(0, exact.path("code").asInt(), "完整手机号应能查询");
        assertEquals(1, exact.path("data").path("list").size(),
                "⭐⭐ 精确匹配只返回那一个用户。实际：" + exact.path("data").path("list").size());
        assertEquals("139****0272", exact.path("data").path("list").get(0).path("phone").asText(),
                "⭐ 返回的仍是脱敏形式");

        // ⭐ 传不存在的完整号码 → 空列表（不是报错）
        JsonNode none = list(admin, "phone", "13999999999");
        assertEquals(0, none.path("data").path("list").size(), "不存在的号码返回空列表");

        System.out.println("[admin] ✅ 精确匹配：号段 10001，完整号码命中 1 条，且仍脱敏");
    }

    // ==================================================================================
    //  ⭐⭐ 不泄露敏感字段
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 出参不含 passwordHash / lastLoginAt / 通知偏好等敏感字段")
    void noSensitiveFieldsLeaked() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        registerAs(PHONE_USER, "user");

        JsonNode item = findItemByPhoneMask(list(admin, "size", "100"), "139****0272");
        assertNotNull(item);

        List<String> names = new ArrayList<>();
        item.fieldNames().forEachRemaining(names::add);
        for (String f : names) {
            String lower = f.toLowerCase();
            assertFalse(lower.contains("password") || lower.contains("lastlogin")
                            || lower.contains("notify") || lower.contains("updated"),
                    "⭐⭐ 用户列表出参不该含敏感/内部字段（" + f + "）—— "
                            + "**直接返回 User 实体是最容易泄露的写法**："
                            + "实体加字段，接口就会自动多返回一个，而没人会去检查。"
                            + "实际字段：" + names);
        }
        assertTrue(names.contains("userId"), "⭐ 应给 userId（定位用户用它，不用手机号）");
        assertTrue(names.contains("violationCount"),
                "⭐ 应给 violationCount（判断是否累犯），实际：" + names);

        System.out.println("[admin] ✅ 出参字段：" + names);
    }

    // ==================================================================================
    //  ⭐⭐ 筛选与分页
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 按 status / role / school 筛选正确；非法枚举值报错")
    void filtersWork() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        registerAs(PHONE_USER, "user");
        registerAs(PHONE_MUTED, "user");
        // ⭐ 造一个被禁言的用户
        jdbcTemplate.update("UPDATE user SET status = 'muted', ban_until = ?, ban_reason = ? "
                        + "WHERE phone = ?",
                java.time.LocalDateTime.now().plusDays(3), "包含人身攻击内容", PHONE_MUTED);

        // ---- status 筛选 ----
        JsonNode muted = list(admin, "status", "muted", "size", "100");
        assertEquals(0, muted.path("code").asInt());
        assertNotNull(findItemByPhoneMask(muted, "139****0273"), "status=muted 应含被禁言用户");
        assertEquals(null, findItemByPhoneMask(muted, "139****0272"), "不该含 normal 用户");

        // ⭐ 禁言信息应可见（管理员需要知道为什么、到什么时候）
        JsonNode mutedItem = findItemByPhoneMask(muted, "139****0273");
        assertNotNull(mutedItem.path("banUntil").asText(null), "⭐ 应返回解禁时间");
        assertEquals("包含人身攻击内容", mutedItem.path("banReason").asText(),
                "⭐ 应返回处罚原因");

        // ---- role 筛选 ----
        JsonNode admins = list(admin, "role", "admin", "size", "100");
        assertNotNull(findItemByPhoneMask(admins, "139****0271"), "role=admin 应含管理员自己");

        // ---- school 筛选 ----
        JsonNode school = list(admin, "school", SCHOOL, "size", "100");
        assertEquals(0, school.path("code").asInt(), "school 筛选应可用");

        // ---- 非法枚举值 ----
        assertEquals(10001, list(admin, "status", "unknown").path("code").asInt(),
                "⭐⭐ 非法 status 必须报错 —— 静默忽略会让管理员以为「该类用户就这些」");
        assertEquals(10001, list(admin, "role", "superuser").path("code").asInt(),
                "非法 role 应报错");
        assertEquals(10001, list(admin, "page", "0").path("code").asInt(), "page 从 1 起");
        assertEquals(10001, list(admin, "size", "101").path("code").asInt(), "size 超 100 应被拒");

        System.out.println("[admin] ✅ 筛选：status/role/school 生效，非法值 10001");
    }

    @Test
    @DisplayName("⭐⭐ 分页结构正确（total / page / size 齐全）")
    void paginationStructure() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        registerAs(PHONE_USER, "user");
        registerAs(PHONE_MUTED, "user");

        JsonNode res = list(admin, "page", "1", "size", "2");
        assertEquals(0, res.path("code").asInt());
        JsonNode data = res.path("data");
        assertEquals(2, data.path("list").size(), "size=2 应返回 2 条");
        assertTrue(data.path("total").asLong() >= 2, "⭐⭐ 管理端需要 total（「共 N 条」），"
                + "所以这里用普通分页而不是游标。实际 total=" + data.path("total").asLong());
        assertEquals(1, data.path("page").asInt(), "应回显 page");
        assertEquals(2, data.path("size").asInt(), "应回显 size");

        // ⭐ 第二页
        JsonNode page2 = list(admin, "page", "2", "size", "2");
        assertEquals(2, page2.path("data").path("page").asInt(), "第二页 page=2");

        System.out.println("[admin] ✅ 分页：total=" + data.path("total").asLong() + "，page/size 回显正确");
    }

    // ==================================================================================
    //  ⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只有管理员能看用户列表（审核员也不行）")
    void onlyAdminCanList() throws Exception {
        String user = registerAs(PHONE_USER, "user");
        String auditor = registerAs(PHONE_MUTED, "auditor");

        assertEquals(10003, list(user, "size", "10").path("code").asInt(),
                "⭐⭐ 普通用户不能看用户列表");
        assertEquals(10003, list(auditor, "size", "10").path("code").asInt(),
                "⭐⭐ **审核员也不能看用户列表** —— 他们的职责是判断内容，不是处置人；"
                        + "能翻用户列表就等于能查所有人");
        assertEquals(10002, list(null, "size", "10").path("code").asInt(), "未登录应 10002");

        System.out.println("[admin] ✅ 权限：普通用户/审核员 10003，未登录 10002");
    }
}
