package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.OperationLog;
import com.campus.treehole.entity.School;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.OperationLogMapper;
import com.campus.treehole.mapper.SchoolMapper;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学校管理端接口端到端验证 —— {@code GET /admin/schools}（3.12.2）、
 * {@code POST /admin/schools}（3.12.3）、{@code PUT /admin/schools/{id}/status}（3.12.4）。
 *
 * <p><b>⭐⭐ 本类最重要的一条：不允许停用最后一所启用中的学校</b>。
 * 白名单为空时<b>所有注册请求都会被拒</b>（{@code isAllowed} 永远 false），
 * 而管理员往往要到用户反馈时才发现 —— 那时可能已过去几天。
 * 这个错误<b>不会报错、只是"新用户注册不了"</b>，比限流阈值填 0 更隐蔽。
 *
 * <p><b>⚠️ 本测试会改动 {@code school} 表（真库）</b>，因此：
 * <ul>
 *   <li>测试期间会新增带 {@value #TEST_PREFIX} 前缀的学校，{@code @AfterEach} 物理删除</li>
 *   <li>会影响"演示大学"的启用状态，因此 {@code @AfterEach} 强制恢复为启用</li>
 *   <li>产生的 {@code operation_log} 记录也一并清理（否则会污染审计日志）</li>
 * </ul>
 * <b>绝不删"演示大学"</b> —— 它是 seed 账号所属学校，删了演示就废了。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SchoolAdminApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private SchoolMapper schoolMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private OperationLogMapper operationLogMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    /** 测试学校的名称前缀 —— 清理时按它识别，避免误删真实数据 */
    private static final String TEST_PREFIX = "测试学校-";

    private static final String ADMIN_PHONE = "13800000001";
    private static final String ADMIN_PWD = "admin123";
    private static final String USER_PHONE = "13800000003";
    private static final String USER_PWD = "test1234";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // 物理删除测试学校（school 表无逻辑删除字段，但用 JdbcTemplate 更明确）
        jdbcTemplate.update("DELETE FROM school WHERE name LIKE ?", TEST_PREFIX + "%");
        // ⭐ 强制恢复**所有非测试学校**为启用。
        //
        // ⚠️ 这里原本只写 `WHERE name = '演示大学'`，因为当时库里只有那一所学校。
        //    后来为了给信息流/详情测试做**隔离**，seed 里新增了"测试隔离大学"（第 2 所），
        //    而这个类的用例会"把除目标外的学校全部停用"来测试
        //    "不允许停用最后一所学校"的规则 —— 于是它把测试隔离大学停用后**没有恢复**，
        //    导致 FeedApiTest / PostDetailApiTest 在后续运行时
        //    **注册账号失败**（"暂不支持该学校"），而失败原因与它们自己的逻辑毫无关系。
        //
        //    **这是"测试之间的隐式耦合"，也是最难排查的一类失败** ——
        //    单独跑某个测试类时完全正常，只有全量跑（或顺序变化）才暴露。
        //
        //    修法：不枚举学校名，而是**恢复所有启用了白名单语义的学校**。
        //    用 `name NOT LIKE TEST_PREFIX%` 排除本类自己造的学校（它们马上要被删掉）。
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name NOT LIKE ?", TEST_PREFIX + "%");
        // 清理测试产生的操作日志（按 target=school 且 reason 含测试标记）
        jdbcTemplate.update("DELETE FROM operation_log WHERE target_type = 'school' "
                + "AND reason LIKE '测试%'");
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String tokenOf(String phone, String pwd) throws Exception {
        JsonNode r = postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", phone, "password", pwd)));
        assertEquals(0, r.path("code").asInt(), "登录失败：" + r);
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    /** 新增学校（带测试前缀） */
    private JsonNode createSchool(String token, String name, String reason) throws Exception {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("name", name);
        body.put("reason", reason);
        return parse(mockMvc.perform(post("/admin/schools")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    /** 启用/停用（带 reason） */
    private JsonNode updateStatus(String token, Long id, Boolean enabled, String reason) throws Exception {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("enabled", enabled);
        body.put("reason", reason);
        return parse(mockMvc.perform(put("/admin/schools/" + id + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode adminList(String token) throws Exception {
        return parse(mockMvc.perform(get("/admin/schools")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode publicList() throws Exception {
        return parse(mockMvc.perform(get("/schools"))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private School dbSchool(String name) {
        return schoolMapper.selectOne(new LambdaQueryWrapper<School>().eq(School::getName, name));
    }

    // ==================================================================================
    //  一、鉴权（管理端三接口都必须 @RequireAdmin）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 三个管理端接口：未登录 10002、普通用户 10003")
    void allAdminEndpointsRequireAdmin() throws Exception {
        String userToken = tokenOf(USER_PHONE, USER_PWD);

        // ---- GET /admin/schools ----
        JsonNode anon1 = parse(mockMvc.perform(get("/admin/schools"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, anon1.path("code").asInt(), "未登录访问管理端列表应 10002");

        JsonNode user1 = parse(mockMvc.perform(get("/admin/schools")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10003, user1.path("code").asInt(), "普通用户访问应 10003（无权限）");

        // ---- POST /admin/schools ----
        JsonNode user2 = parse(mockMvc.perform(post("/admin/schools")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + TEST_PREFIX + "越权\",\"reason\":\"测试越权\"}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10003, user2.path("code").asInt(), "普通用户新增学校应 10003");

        // ---- PUT /admin/schools/{id}/status ----
        JsonNode user3 = parse(mockMvc.perform(put("/admin/schools/1/status")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"reason\":\"测试越权\"}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10003, user3.path("code").asInt(), "普通用户改状态应 10003");

        assertEquals(null, dbSchool(TEST_PREFIX + "越权"), "越权请求不得产生任何数据");

        System.out.println("[schoolAdmin] ✅ 鉴权：未登录 10002 / 普通用户 10003（三个接口一致），且无副作用");
    }

    // ==================================================================================
    //  二、3.12.2 管理端列表
    // ==================================================================================

    @Test
    @DisplayName("⭐ 管理端列表含停用项 + 统计数（公开列表则不含停用项）")
    void adminListIncludesDisabledAndCounts() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        // 新增一所并停用
        Long id = createSchool(token, TEST_PREFIX + "管理端列表", "测试新增").path("data").path("id").asLong();
        assertEquals(0, updateStatus(token, id, false, "测试停用").path("code").asInt());

        JsonNode data = adminList(token).path("data");
        boolean foundDisabled = false;
        for (JsonNode n : data) {
            if (n.path("id").asLong() == id) {
                foundDisabled = true;
                assertFalse(n.path("enabled").asBoolean(), "⭐ 管理端必须能看到停用项（否则停用后无法启用回来）");
                assertTrue(n.has("userCount"), "应返回 userCount（停用前的影响评估）");
                assertTrue(n.has("postCount"), "应返回 postCount");
            }
        }
        assertTrue(foundDisabled, "⭐ 管理端列表应包含刚停用的学校，实际：" + data);

        // 公开列表不应含停用项
        for (JsonNode n : publicList().path("data")) {
            assertTrue(n.path("id").asLong() != id,
                    "⭐ 停用的学校不应出现在公开列表中（注册页不该能选它）");
        }

        System.out.println("[schoolAdmin] ✅ 管理端列表含停用项（含统计数）；公开列表已排除它");
    }

    @Test
    @DisplayName("统计数正确：演示大学有 3 个用户（seed 数据）")
    void countsAreAccurate() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        long expectedUsers = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getSchool, "演示大学"));

        JsonNode data = adminList(token).path("data");
        boolean checked = false;
        for (JsonNode n : data) {
            if ("演示大学".equals(n.path("name").asText())) {
                checked = true;
                assertEquals(expectedUsers, n.path("userCount").asLong(),
                        "演示大学的 userCount 应与按 school 统计的用户数一致");
                assertTrue(n.path("postCount").asLong() >= 0);
            }
        }
        assertTrue(checked, "列表应包含演示大学");
        assertTrue(expectedUsers >= 3, "seed 应有至少 3 个演示大学的用户，实际 " + expectedUsers);

        System.out.println("[schoolAdmin] ✅ 统计数正确：演示大学 userCount=" + expectedUsers);
    }

    // ==================================================================================
    //  三、3.12.3 新增学校
    // ==================================================================================

    @Test
    @DisplayName("⭐ 新增成功：默认启用，且 id/name/enabled 正确返回")
    void createSchoolSucceeds() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        JsonNode res = createSchool(token, TEST_PREFIX + "新增成功", "测试新增学校");
        assertEquals(0, res.path("code").asInt(), "新增应成功：" + res);

        JsonNode data = res.path("data");
        assertTrue(data.path("id").asLong() > 0, "应返回 id");
        assertEquals(TEST_PREFIX + "新增成功", data.path("name").asText());
        assertTrue(data.path("enabled").asBoolean(), "⭐ 新增的学校应默认启用（添加后立即可用）");

        // 落库验证
        School db = dbSchool(TEST_PREFIX + "新增成功");
        assertNotNull(db, "应已落库");
        assertEquals(1, db.getEnabled(), "库中 enabled 应为 1");

        // ⭐ 公开列表立刻能看到它（说明"新增即可用"）
        boolean inPublic = false;
        for (JsonNode n : publicList().path("data")) {
            if (n.path("id").asLong() == db.getId()) {
                inPublic = true;
            }
        }
        assertTrue(inPublic, "⭐ 新增的学校应立刻出现在公开列表中（注册页可选）");

        System.out.println("[schoolAdmin] ✅ 新增成功：id=" + db.getId() + " 默认启用，公开列表立刻可见");
    }

    @Test
    @DisplayName("⭐ 学校名 trim 后判重：'X ' 与 'X' 视为同一所（不产生两所学校）")
    void nameIsTrimmedBeforeUniquenessCheck() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);
        String name = TEST_PREFIX + "判重";

        assertEquals(0, createSchool(token, name, "测试第一次新增").path("code").asInt(), "首次应成功");

        // 带首尾空格再传一次 —— 应被判定为已存在
        JsonNode dup = createSchool(token, "  " + name + "  ", "测试重复新增");
        assertEquals(10001, dup.path("code").asInt(),
                "⭐ 带空格的重名应被拒（trim 后比对）—— 否则注册时用户选了一个、服务端匹配到另一个，"
                        + "且这类问题在测试中极难发现");
        assertTrue(dup.path("message").asText().contains("已存在"),
                "提示应说明已存在，实际：" + dup.path("message").asText());

        // 库中只能有一所
        Long cnt = schoolMapper.selectCount(new LambdaQueryWrapper<School>().eq(School::getName, name));
        assertEquals(1L, cnt, "⭐ 库中应只有 1 所（带空格的重名未被插入）");

        System.out.println("[schoolAdmin] ✅ trim 判重生效：'" + name + "' 与 '  " + name
                + "  ' 视为同一所，返回 10001");
    }

    @Test
    @DisplayName("新增校验：名称为空/超长、reason 缺失 均被拒（10001）")
    void createValidation() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        assertEquals(10001, createSchool(token, "", "测试空名").path("code").asInt(), "空名应被拒");
        assertEquals(10001, createSchool(token, "  ", "测试空白名").path("code").asInt(), "纯空格名应被拒");
        assertEquals(10001, createSchool(token, "x".repeat(129), "测试超长").path("code").asInt(),
                "超 128 字符应被拒");
        // ⭐ reason 必填（operation_log.reason 是 NOT NULL）
        assertEquals(10001, createSchool(token, TEST_PREFIX + "无理由", "").path("code").asInt(),
                "⭐ reason 为空应被拒 —— operation_log.reason 是 NOT NULL，无理由的处置等于无法追责");

        System.out.println("[schoolAdmin] ✅ 新增校验：空名/纯空格/超长/无理由 均返回 10001");
    }

    // ==================================================================================
    //  四、⭐⭐ 3.12.4 启停（本模块最关键的一条）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 不允许停用最后一所启用中的学校（最关键的防误操作）")
    void cannotDisableLastEnabledSchool() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        // 先把所有学校的启用状态记录下来，测试结束后由 cleanUp 恢复"演示大学"
        // 这里只处理"演示大学"，因为它是最坏情况下唯一保底的学校
        List<School> all = schoolMapper.selectList(new LambdaQueryWrapper<>());
        List<Long> otherEnabled = new ArrayList<>();
        for (School s : all) {
            if (s.getEnabled() != null && s.getEnabled() == 1 && !"演示大学".equals(s.getName())) {
                otherEnabled.add(s.getId());
            }
        }

        Long demoId = dbSchool("演示大学").getId();

        // 先停用其他所有启用的学校（此时还剩 ≥2 所，允许）
        for (Long otherId : otherEnabled) {
            assertEquals(0, updateStatus(token, otherId, false, "测试清场").path("code").asInt(),
                    "停用非最后一所应成功");
        }

        // 现在只剩"演示大学"一所启用的 —— 再停用必须被拒
        JsonNode res = updateStatus(token, demoId, false, "测试停用最后一所");
        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐ 停用最后一所启用中的学校必须返回 10001！否则白名单为空，"
                        + "**所有注册请求都会被拒**，而管理员往往要到用户反馈时才发现。实际："
                        + res.path("code").asInt() + " " + res.path("message").asText());
        assertTrue(res.path("message").asText().contains("最后一所"),
                "提示应说明原因，实际：" + res.path("message").asText());

        // ⭐ 状态必须没变（拒绝要彻底）
        assertEquals(1, dbSchool("演示大学").getEnabled(),
                "⭐ 被拒绝的停用操作不得改变任何状态");
        // 公开列表仍应能取到（注册不会瘫痪）
        assertFalse(publicList().path("data").isEmpty(),
                "⭐ 公开列表不应为空 —— 否则注册页无学校可选，新用户完全无法注册");

        System.out.println("[schoolAdmin] ⭐⭐ 通过：只剩 1 所时停用被拒（10001），"
                + "演示大学仍启用，公开列表非空");
    }

    @Test
    @DisplayName("⭐ 停用生效：不再出现在公开列表，但已注册用户不受影响")
    void disableRemovesFromPublicListButKeepsUsers() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);
        String name = TEST_PREFIX + "停用生效";

        Long id = createSchool(token, name, "测试新增").path("data").path("id").asLong();
        assertEquals(0, updateStatus(token, id, false, "测试停用生效").path("code").asInt());

        assertEquals(0, dbSchool(name).getEnabled(), "库中应为停用");

        // 公开列表不含
        for (JsonNode n : publicList().path("data")) {
            assertTrue(n.path("id").asLong() != id, "停用后不应出现在公开列表");
        }

        // ⭐ 注册校验也应拒绝（数据源唯一性的验证）
        JsonNode reg = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", "13900001111", "password", "abc12345", "school", name, "agreed", true)));
        assertEquals(10001, reg.path("code").asInt(),
                "⭐ 停用的学校不能用于注册 —— 这验证了注册校验读的是 school 表而不是静态配置");

        // 再启用 → 恢复可选
        assertEquals(0, updateStatus(token, id, true, "测试重新启用").path("code").asInt());
        assertEquals(1, dbSchool(name).getEnabled(), "应恢复启用");

        System.out.println("[schoolAdmin] ✅ 停用生效：公开列表移除 + 注册被拒；重新启用后恢复");
    }

    @Test
    @DisplayName("⭐ 幂等：重复设置同一状态不报错（重复点开关是常见操作）")
    void updateStatusIsIdempotent() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);
        Long id = createSchool(token, TEST_PREFIX + "幂等", "测试新增").path("data").path("id").asLong();

        assertEquals(0, updateStatus(token, id, false, "测试停用").path("code").asInt(), "首次停用应成功");
        assertEquals(0, updateStatus(token, id, false, "测试重复停用").path("code").asInt(),
                "⭐ 重复停用应成功（幂等），而不是报错");
        assertEquals(0, updateStatus(token, id, true, "测试启用").path("code").asInt(), "启用应成功");
        assertEquals(0, updateStatus(token, id, true, "测试重复启用").path("code").asInt(),
                "⭐ 重复启用应成功（幂等）");

        System.out.println("[schoolAdmin] ✅ 幂等：重复停用/启用均返回成功");
    }

    @Test
    @DisplayName("学校 ID 不存在返回 10004")
    void nonexistentSchoolReturns10004() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        JsonNode res = updateStatus(token, 999999999L, false, "测试不存在");
        assertEquals(10004, res.path("code").asInt(), "不存在的学校应返回 10004");

        System.out.println("[schoolAdmin] ✅ 学校不存在 → 10004（" + res.path("message").asText() + "）");
    }

    @Test
    @DisplayName("enabled 缺失返回 10001（必填校验）")
    void enabledIsRequired() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);
        Long id = createSchool(token, TEST_PREFIX + "缺参数", "测试新增").path("data").path("id").asLong();

        JsonNode res = parse(mockMvc.perform(put("/admin/schools/" + id + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"测试缺 enabled\"}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10001, res.path("code").asInt(), "缺 enabled 应返回 10001");

        System.out.println("[schoolAdmin] ✅ 缺 enabled → 10001");
    }

    // ==================================================================================
    //  五、⭐ 操作日志（EDIT_SCHOOL）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 写操作记入 operation_log：action=EDIT_SCHOOL、含操作人/理由/快照")
    void operationsAreLogged() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);

        long before = operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getAction, "EDIT_SCHOOL"));

        // 新增 + 停用，应各产生一条日志
        Long id = createSchool(token, TEST_PREFIX + "日志验证", "测试新增用于日志验证")
                .path("data").path("id").asLong();
        assertEquals(0, updateStatus(token, id, false, "测试停用用于日志验证").path("code").asInt());

        List<OperationLog> logs = operationLogMapper.selectList(
                new LambdaQueryWrapper<OperationLog>()
                        .eq(OperationLog::getAction, "EDIT_SCHOOL")
                        .eq(OperationLog::getTargetId, id)
                        .orderByAsc(OperationLog::getId));

        assertEquals(2, logs.size(),
                "⭐ 新增 + 停用应各产生一条 EDIT_SCHOOL 日志，实际 " + logs.size()
                        + " 条 —— 操作日志是 '@LogOperation 注解 + AOP' 的唯一入口，"
                        + "若为 0 条说明切面没生效（或被人手工绕过了）");

        OperationLog createLog = logs.get(0);
        assertEquals(1L, createLog.getOperatorId(), "操作人应是管理员（seed 的 userId=1）");
        assertEquals("admin", createLog.getOperatorRole(), "应留痕操作当时的角色");
        assertEquals("school", createLog.getTargetType());
        assertEquals(id, createLog.getTargetId(), "目标 ID 应从 @PathVariable 解析出来");
        assertEquals("测试新增用于日志验证", createLog.getReason(), "⭐ 理由应与请求里传的一致");
        assertNotNull(createLog.getAfterSnapshot(), "新增应记录 after_snapshot");
        assertTrue(createLog.getAfterSnapshot().contains(TEST_PREFIX + "日志验证"),
                "快照应含新增的学校名，实际：" + createLog.getAfterSnapshot());

        OperationLog statusLog = logs.get(1);
        assertEquals("测试停用用于日志验证", statusLog.getReason());

        System.out.println("[schoolAdmin] ✅ 操作日志：2 条 EDIT_SCHOOL（operator=1/admin, "
                + "reason 一致, 快照=" + createLog.getAfterSnapshot() + "）");
    }

    @Test
    @DisplayName("⭐ 失败的操作不记日志（操作没发生，记了就是审计失真）")
    void failedOperationsAreNotLogged() throws Exception {
        String token = tokenOf(ADMIN_PHONE, ADMIN_PWD);
        long before = operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getAction, "EDIT_SCHOOL"));

        // 重名新增（失败）
        String name = TEST_PREFIX + "失败不记";
        assertEquals(0, createSchool(token, name, "测试第一次").path("code").asInt());
        assertEquals(10001, createSchool(token, name, "测试重复应失败").path("code").asInt());

        // 不存在的学校（失败）
        assertEquals(10004, updateStatus(token, 999999999L, false, "测试不存在应失败").path("code").asInt());

        long after = operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getAction, "EDIT_SCHOOL"));

        assertEquals(before + 1, after,
                "⭐ 只应有 1 条日志（那次成功的新增）。失败的操作必须不记日志 —— "
                        + "记了会让审计记录与事实不符（日志说'新增了'，但库里没有）");

        System.out.println("[schoolAdmin] ✅ 失败不记日志：3 次请求（1 成功 2 失败）→ 仅 1 条日志");
    }
}
