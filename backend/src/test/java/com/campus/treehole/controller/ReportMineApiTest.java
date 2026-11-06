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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 「我的举报」的验证 —— {@code GET /reports/mine}（《接口文档.md》3.6.3）。
 *
 * <h2>本类守的四条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 只返回自己的举报</b>（横向越权防护）</li>
 *   <li><b>⭐⭐⭐ 不含被举报方处置细节</b>（FR-REPORT-004）</li>
 *   <li><b>⭐⭐ 状态区分 valid / invalid / duplicate</b>（不能统一成"已处理"）</li>
 *   <li><b>⭐ 筛选、分页、参数校验</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportMineApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000231";
    private static final String PHONE_B = "13990000232";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "我的举报测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM report WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM report WHERE reporter_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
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

    private String register(String phone) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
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
                                "content", POST_PREFIX + suffix + "：用于「我的举报」测试"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private JsonNode report(String token, Long postId, String reasonCode) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("targetType", "post");
        body.put("targetId", postId);
        body.put("reasonCode", reasonCode);
        return parse(mockMvc.perform(post("/reports")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode mine(String token, String... kv) throws Exception {
        var req = get("/reports/mine");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode findItem(JsonNode res, Long reportId) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("reportId").asLong() == reportId) {
                return n;
            }
        }
        return null;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 只返回自己的举报
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 只能看到自己的举报（横向越权防护）")
    void onlySeesOwnReports() throws Exception {
        String author = register(PHONE_A);
        Long post1 = createPost(author, "A举报");
        Long post2 = createPost(author, "B举报");

        String userA = register(PHONE_B);
        Long reportA = report(userA, post1, "ad").path("data").path("reportId").asLong();

        // ⭐ 另一个人（用不同手机号注册）举报另一条
        String userC = register("13990000233");
        Long reportC = report(userC, post2, "abuse").path("data").path("reportId").asLong();

        JsonNode aList = mine(userA);
        assertNotNull(findItem(aList, reportA), "A 应看到自己的举报");
        assertEquals(null, findItem(aList, reportC),
                "⭐⭐⭐ A **不能**看到 C 的举报 —— reporter_id 来自登录态，绝不接受客户端传入。"
                        + "否则任何人都能翻别人的举报记录，**直接暴露「谁举报了什么」**");

        JsonNode cList = mine(userC);
        assertNotNull(findItem(cList, reportC), "C 应看到自己的举报");
        assertEquals(null, findItem(cList, reportA), "⭐ C 也不能看到 A 的举报");
        assertNotNull(author, "（author 仅用于造数据）");

        System.out.println("[report-mine] ✅ 越权防护：各自只能看到自己的举报");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 不含被举报方处置细节
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 出参不含处置细节（FR-REPORT-004）：无 assignee、无被举报人处罚信息")
    void noDispositionDetailsLeaked() throws Exception {
        String author = register(PHONE_A);
        Long postId = createPost(author, "口径边界");
        String reporter = register(PHONE_B);
        Long reportId = report(reporter, postId, "bullying").path("data").path("reportId").asLong();

        // ⭐ 模拟"已处理"：处置结论只写对内容的处理，并给 assignee_id
        jdbcTemplate.update("UPDATE report SET status='valid', handle_result='已屏蔽该内容', "
                + "handled_at=NOW(3), handler_id=999 WHERE id = ?", reportId);
        // ⭐ 同时在 audit_task 里写入"对被举报人的处罚力度"——这部分绝不能出现在我的举报里
        jdbcTemplate.update("UPDATE audit_task SET status='done', result='ban', "
                + "reason='bullying|封禁7天', assignee_id=999 WHERE target_type='post' "
                + "AND target_id = ? AND source='report'", postId);

        JsonNode item = findItem(mine(reporter), reportId);
        assertNotNull(item, "应能查到这条举报");

        List<String> names = new ArrayList<>();
        item.fieldNames().forEachRemaining(names::add);
        for (String f : names) {
            String lower = f.toLowerCase();
            // ⚠️ 用**精确字段名**判断，不用子串：
            //    `handleResult` 的小写形式 `handleresult` 里包含子串 `handler`，
            //    用 contains("handler") 会把合法字段误判为违规（本类第一版就踩了这个坑）
            assertFalse(lower.equals("assigneeid") || lower.equals("assignee")
                            || lower.equals("handlerid") || lower.equals("handler"),
                    "⭐⭐⭐ 出参不能含「谁处理的」—— 审核员身份不该暴露给举报人。实际字段：" + names);
            assertFalse(lower.contains("ban") || lower.contains("mute")
                            || lower.contains("userstatus") || lower.contains("punish"),
                    "⭐⭐⭐ 出参不能含被举报方的处罚信息。实际字段：" + names);
        }

        // ⭐ 关键：处置细节不能通过 handleResult 或任何字段泄露出来
        String raw = item.toString();
        assertFalse(raw.contains("封禁"),
                "⭐⭐⭐ 绝不能出现「封禁」等处罚力度 —— FR-REPORT-004：可以告诉举报人"
                        + "「已屏蔽该内容」，但不能告诉「该用户被封禁 7 天」。"
                        + "**知道处置力度会让举报变成一种「报复工具」**："
                        + "用户举报的目的从「让内容消失」变成「看他被罚得多重」。实际：" + raw);
        assertFalse(raw.contains("7天") || raw.contains("7 天"),
                "⭐⭐ 不能泄露处罚天数，实际：" + raw);
        assertFalse(raw.contains("audit_task") || raw.contains("result"),
                "⭐ 也不该把 audit_task 的字段带出来：" + raw);

        // ⭐ 但"对内容的处理结论"必须给（这是举报人应得的反馈）
        assertEquals("已屏蔽该内容", item.path("handleResult").asText(),
                "⭐⭐ 对**内容**的处理结论必须返回 —— 举报进度对用户可见是必要的，"
                        + "否则用户会认为「举报没用」，下次就不举报了");

        System.out.println("[report-mine] ✅ 边界：有「已屏蔽该内容」，无「封禁 7 天」/ assignee");
    }

    // ==================================================================================
    //  ⭐⭐ 状态区分
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 状态区分 valid / invalid / duplicate（不统一成「已处理」）")
    void statusesAreDistinguishable() throws Exception {
        String author = register(PHONE_A);
        String reporter = register(PHONE_B);

        Long p1 = createPost(author, "成立");
        Long p2 = createPost(author, "不成立");
        Long p3 = createPost(author, "重复");

        Long r1 = report(reporter, p1, "abuse").path("data").path("reportId").asLong();
        Long r2 = report(reporter, p2, "ad").path("data").path("reportId").asLong();
        Long r3 = report(reporter, p3, "rumor").path("data").path("reportId").asLong();

        jdbcTemplate.update("UPDATE report SET status='valid' WHERE id = ?", r1);
        jdbcTemplate.update("UPDATE report SET status='invalid' WHERE id = ?", r2);
        jdbcTemplate.update("UPDATE report SET status='duplicate' WHERE id = ?", r3);

        JsonNode list = mine(reporter);
        assertEquals("valid", findItem(list, r1).path("status").asText());
        assertEquals("invalid", findItem(list, r2).path("status").asText());
        assertEquals("duplicate", findItem(list, r3).path("status").asText());

        // ⭐ 状态名由后端翻译，前端不必维护映射
        assertEquals("举报成立", findItem(list, r1).path("statusName").asText(),
                "⭐ 状态名称应由后端翻译（前端各自维护一份映射迟早不一致）");
        assertEquals("举报不成立", findItem(list, r2).path("statusName").asText(),
                "⭐⭐ 「举报不成立」必须能表达出来 —— 统一成「已处理」会让用户认为平台在和稀泥");
        assertEquals("重复举报", findItem(list, r3).path("statusName").asText());

        System.out.println("[report-mine] ✅ 状态：valid/invalid/duplicate 三种文案均可表达");
    }

    @Test
    @DisplayName("⭐ 理由名称由后端翻译")
    void reasonNameIsTranslated() throws Exception {
        String author = register(PHONE_A);
        Long postId = createPost(author, "理由名");
        String reporter = register(PHONE_B);
        Long reportId = report(reporter, postId, "bullying").path("data").path("reportId").asLong();

        JsonNode item = findItem(mine(reporter), reportId);
        assertEquals("bullying", item.path("reasonCode").asText());
        assertEquals("网络霸凌/骚扰", item.path("reasonName").asText(),
                "⭐ 理由名称应由后端翻译，与 GET /reports/reasons 保持一致");

        System.out.println("[report-mine] ✅ 理由名称：" + item.path("reasonName").asText());
    }

    // ==================================================================================
    //  ⭐ 筛选与分页
    // ==================================================================================

    @Test
    @DisplayName("⭐ 按状态筛选；非法状态 → 10001（不静默忽略）")
    void statusFilterWorks() throws Exception {
        String author = register(PHONE_A);
        String reporter = register(PHONE_B);
        Long p1 = createPost(author, "待处理");
        Long p2 = createPost(author, "已处理");
        Long r1 = report(reporter, p1, "ad").path("data").path("reportId").asLong();
        Long r2 = report(reporter, p2, "ad").path("data").path("reportId").asLong();
        jdbcTemplate.update("UPDATE report SET status='valid' WHERE id = ?", r2);

        JsonNode pending = mine(reporter, "status", "pending");
        assertNotNull(findItem(pending, r1), "pending 筛选应含待处理举报");
        assertEquals(null, findItem(pending, r2), "pending 筛选不该含已处理的");

        JsonNode valid = mine(reporter, "status", "valid");
        assertNotNull(findItem(valid, r2), "valid 筛选应含已处理的");
        assertEquals(null, findItem(valid, r1), "valid 筛选不该含待处理的");

        assertEquals(10001, mine(reporter, "status", "unknown").path("code").asInt(),
                "⭐⭐ 非法状态必须报错 —— 若静默忽略，用户会以为「我的举报里就这些」，"
                        + "反而更焦虑。实际提示：" + mine(reporter, "status", "unknown").path("message").asText());
        assertEquals(10001, mine(reporter, "size", "51").path("code").asInt(), "size 超 50 应被拒");

        System.out.println("[report-mine] ✅ 筛选：status 生效，非法值 10001");
    }

    @Test
    @DisplayName("⭐ 游标分页可用")
    void paginationWorks() throws Exception {
        String author = register(PHONE_A);
        String reporter = register(PHONE_B);
        for (int i = 1; i <= 3; i++) {
            Long pid = createPost(author, "分页" + i);
            report(reporter, pid, "ad");
        }

        JsonNode page1 = mine(reporter, "size", "1");
        assertEquals(1, page1.path("data").path("list").size(), "size=1 应返回 1 条");
        assertTrue(page1.path("data").path("hasMore").asBoolean(), "应有更多");
        long cursor = page1.path("data").path("nextCursor").asLong();
        assertTrue(cursor > 0, "应返回 nextCursor");

        JsonNode page2 = mine(reporter, "size", "1", "cursor", String.valueOf(cursor));
        long id1 = page1.path("data").path("list").get(0).path("reportId").asLong();
        long id2 = page2.path("data").path("list").get(0).path("reportId").asLong();
        assertFalse(id1 == id2, "⭐ 第二页不该重复第一页的记录");

        System.out.println("[report-mine] ✅ 分页：size/nextCursor 正常，不重复");
    }

    @Test
    @DisplayName("⭐⭐ 未登录 → 10002")
    void requiresLogin() throws Exception {
        assertEquals(10002, mine(null).path("code").asInt(),
                "⭐ 「我的举报」必须登录 —— 没有登录态就没有「我的」");
        System.out.println("[report-mine] ✅ 未登录 10002");
    }
}
