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
 * ⭐⭐ 提交举报的验证 —— {@code POST /reports}（《接口文档.md》3.6.2）。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 合并靠唯一索引</b>：多个用户举报同一内容 → <b>只有一条</b>审核任务，
 *       后续的 {@code merged=true} 且 {@code post.report_count} 递增</li>
 *   <li><b>⭐⭐⭐ 同一人不能重复举报</b>（{@code uk_reporter_target}）→ {@code 20004}</li>
 *   <li><b>⭐⭐⭐ {@code self_harm} 不限制内容</b>：帖子状态不变、返回求助文案</li>
 *   <li><b>⭐⭐ 举报数达 5 升一级优先级</b></li>
 *   <li><b>⭐ 目标不存在/已销毁 → 20002；理由非法 → 10001</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "举报测试帖-";

    /** 5 个不同举报人（用于验证合并与升级） */
    private static final String[] REPORTER_PHONES = {
            "13990000221", "13990000222", "13990000223", "13990000224", "13990000225", "13990000226"
    };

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
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM report WHERE reporter_id = ?", u.getId());
            // ⭐ 限流计数也要清，否则连续用例会撞 30 次/小时上限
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

    private String register(String phone) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
    }

    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：用于举报接口测试的内容"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private JsonNode report(String token, Map<String, Object> body) throws Exception {
        var req = post("/reports").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private static Map<String, Object> body(String targetType, Long targetId, String reasonCode) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("targetType", targetType);
        m.put("targetId", targetId);
        m.put("reasonCode", reasonCode);
        return m;
    }

    private int reportTaskCount(Long postId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_task WHERE target_type='post' AND target_id = ? "
                        + "AND source='report'", Integer.class, postId);
        return n == null ? 0 : n;
    }

    private int postReportCount(Long postId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT report_count FROM post WHERE id = ?", Integer.class, postId);
        return n == null ? 0 : n;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 合并靠唯一索引
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 多个用户举报同一内容：只建一条任务，后续 merged=true 且计数递增")
    void multipleReportersMergeIntoOneTask() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        Long postId = createPost(author, "合并");

        // ---- 第 1 个举报人：新建任务 ----
        String r1 = register(REPORTER_PHONES[1]);
        JsonNode first = report(r1, body("post", postId, "ad"));
        assertEquals(0, first.path("code").asInt(), "首次举报应成功：" + first);
        assertFalse(first.path("data").path("merged").asBoolean(),
                "⭐ 首次举报应 merged=false（新建了审核任务）");
        assertEquals(1, reportTaskCount(postId), "应只有 1 条举报任务");
        assertEquals(1, postReportCount(postId), "report_count 应为 1");

        // ---- 第 2、3 个举报人：合并 ----
        String r2 = register(REPORTER_PHONES[2]);
        JsonNode second = report(r2, body("post", postId, "ad"));
        assertEquals(0, second.path("code").asInt(), "第二个用户举报应成功（不是重复举报）：" + second);
        assertTrue(second.path("data").path("merged").asBoolean(),
                "⭐⭐ 第二个用户举报同一内容时 merged=true —— 合并靠 `uk_target_source` 唯一索引："
                        + "插入冲突即「已有任务」。若写成「先查后插」，两个用户并发举报会产生两个任务");
        assertEquals(1, reportTaskCount(postId),
                "⭐⭐⭐ 无论多少人举报，同一内容同一来源**只有一条**审核任务");
        assertEquals(2, postReportCount(postId), "⭐⭐ report_count 应递增到 2（这是「多少人举报」的信号）");

        String r3 = register(REPORTER_PHONES[3]);
        report(r3, body("post", postId, "ad"));
        assertEquals(1, reportTaskCount(postId), "第三人举报后任务数仍为 1");
        assertEquals(3, postReportCount(postId), "report_count 应为 3");

        System.out.println("[report-api] ✅ 合并：3 人举报 → 1 条任务 / report_count=3");
    }

    @Test
    @DisplayName("⭐⭐⭐ 同一人重复举报同一内容 → 20004（uk_reporter_target）")
    void sameReporterCannotReportTwice() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        Long postId = createPost(author, "重复举报");
        String reporter = register(REPORTER_PHONES[1]);

        assertEquals(0, report(reporter, body("post", postId, "abuse")).path("code").asInt(),
                "首次举报应成功");

        JsonNode again = report(reporter, body("post", postId, "abuse"));
        assertEquals(20004, again.path("code").asInt(),
                "⭐⭐⭐ 同一人对同一目标只能举报一次 —— 否则**一个用户狂点举报就能把任意内容"
                        + "顶上 urgent**，那是最容易被滥用的机制。实际：" + again.path("message").asText());

        assertEquals(1, postReportCount(postId),
                "⭐ 重复举报不该把 report_count 也加上去（那会让人误以为有 2 个举报人）");

        System.out.println("[report-api] ✅ 重复举报：20004，计数未污染");
    }

    // ==================================================================================
    //  ⭐⭐⭐ self_harm：不限制内容
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ self_harm 举报：返回求助文案，但帖子状态完全不变（不限制内容）")
    void selfHarmDoesNotRestrictContent() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        Long postId = createPost(author, "自伤");
        String reporter = register(REPORTER_PHONES[1]);

        JsonNode res = report(reporter, body("post", postId, "self_harm"));
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        assertTrue(res.path("data").path("crisisIntervention").asBoolean(),
                "⭐⭐ self_harm 应标记危机干预");
        String helpText = res.path("data").path("helpText").asText("");
        assertFalse(helpText.isBlank(),
                "⭐⭐ 应返回心理援助文案 —— 干预的目标是「让用户看到求助途径」");
        assertTrue(helpText.contains("心理") || helpText.contains("热线"),
                "⚠️ 文案里要给出具体求助渠道，只说「保重」没有意义。实际：" + helpText);

        // ⭐⭐ 关键：内容本身不该被任何限制
        Map<String, Object> post = jdbcTemplate.queryForMap(
                "SELECT status FROM post WHERE id = ?", postId);
        assertEquals("published", post.get("status"),
                "⭐⭐⭐ **self_harm 举报绝不能改变内容状态**（BR-052）—— "
                        + "限制内容会让真正需要帮助的人**失去求助渠道**。"
                        + "干预的对象是「人」，不是「内容」");
        assertEquals(1, reportTaskCount(postId),
                "⭐ 但仍要建审核任务（需要人工关注这个人），只是不处置内容");

        System.out.println("[report-api] ✅ self_harm：返回求助文案，内容状态仍为 published");
    }

    @Test
    @DisplayName("⭐ 其他理由不返回求助文案")
    void otherReasonsHaveNoCrisisText() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        Long postId = createPost(author, "非法求助");
        String reporter = register(REPORTER_PHONES[1]);

        JsonNode res = report(reporter, body("post", postId, "ad"));
        assertFalse(res.path("data").path("crisisIntervention").asBoolean(),
                "⭐ 非 self_harm 理由不该标记危机干预 —— 否则每个举报都弹援助资源，反而分散注意力");
        assertNull(res.path("data").path("helpText").isMissingNode()
                        ? null : res.path("data").path("helpText").asText(null),
                "⭐ 非 self_harm 不该返回求助文案");

        System.out.println("[report-api] ✅ 非自伤理由：无危机干预标记、无求助文案");
    }

    // ==================================================================================
    //  ⭐⭐ 优先级
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 高危理由建 urgent 任务；举报数达 5 时升一级")
    void priorityAndEscalation() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        Long postId = createPost(author, "优先级");
        String r1 = register(REPORTER_PHONES[1]);
        report(r1, body("post", postId, "bullying"));

        String priority = jdbcTemplate.queryForObject(
                "SELECT priority FROM audit_task WHERE target_type='post' AND target_id=? AND source='report'",
                String.class, postId);
        assertEquals("urgent", priority, "⭐ bullying 是高危理由，任务应为 urgent");
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT deadline_at FROM audit_task WHERE target_type='post' AND target_id=? "
                        + "AND source='report'", Object.class, postId),
                "⭐ 高危举报应有 deadline（FR-AUDIT-009：15 分钟未处理提醒）");

        // ---- 另一个帖子：medium 理由 + 5 人举报 → 升到 high ----
        //    ⚠️ 注意 r1 已经注册过了，这里复用它；再注册 4 个新的（共 5 个举报人）
        Long post2 = createPost(author, "升级");
        report(r1, body("post", post2, "ad"));               // 举报人 1
        for (int i = 2; i <= 5; i++) {                        // 举报人 2~5
            String r = register(REPORTER_PHONES[i]);
            report(r, body("post", post2, "ad"));
        }
        String escalated = jdbcTemplate.queryForObject(
                "SELECT priority FROM audit_task WHERE target_type='post' AND target_id=? AND source='report'",
                String.class, post2);
        assertEquals("high", escalated,
                "⭐⭐ 举报数达 5 时优先级升一级（medium → high）—— "
                        + "单条举报可能是私人恩怨，但 5 个不同用户都举报时它大概率真的有问题。"
                        + "实际：" + escalated);

        System.out.println("[report-api] ✅ 优先级：bullying=urgent；5 人举报 → high");
    }

    // ==================================================================================
    //  ⭐ 校验
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 目标不存在/已销毁 → 20002；理由非法 → 10001")
    void validation() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        String reporter = register(REPORTER_PHONES[1]);
        Long postId = createPost(author, "校验");

        assertEquals(20002, report(reporter, body("post", 999999999L, "abuse")).path("code").asInt(),
                "⭐ 目标不存在应返回 20002，而不是「举报成功」—— "
                        + "举报一条不存在的内容会让审核员面对一个打不开的目标");

        assertEquals(10001, report(reporter, body("post", postId, "not_a_reason")).path("code").asInt(),
                "⭐⭐ 理由编码非法必须被拒 —— 否则会写出「谁也不知道这是什么理由」的数据，"
                        + "而优先级也无法计算");

        assertEquals(10001, report(reporter, body("user", postId, "abuse")).path("code").asInt(),
                "⭐ targetType 只允许 post/comment —— 不允许举报「用户」，否则会变成打击报复工具");

        // ⭐ 已销毁的帖子不可举报
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW(3) WHERE id = ?", postId);
        assertEquals(20002, report(reporter, body("post", postId, "abuse")).path("code").asInt(),
                "⭐ 已销毁的内容不该被举报");

        System.out.println("[report-api] ✅ 校验：20002（不存在/已销毁）、10001（理由/类型非法）");
    }

    @Test
    @DisplayName("⭐⭐ 未登录 → 10002；评论举报目标不存在 → 20002")
    void authAndCommentTarget() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        Long postId = createPost(author, "未登录");

        assertEquals(10002, report(null, body("post", postId, "abuse")).path("code").asInt(),
                "⭐ 举报必须登录（一人一内容只能举报一次，需要举报人身份）");

        String reporter = register(REPORTER_PHONES[1]);
        assertEquals(20002, report(reporter, body("comment", 999999999L, "abuse")).path("code").asInt(),
                "⭐ 评论不存在应返回 20002");

        System.out.println("[report-api] ✅ 未登录 10002；评论目标不存在 20002");
    }

    @Test
    @DisplayName("⭐ 补充说明超 500 字 / 截图超 3 张 → 10001")
    void lengthValidation() throws Exception {
        String author = register(REPORTER_PHONES[0]);
        String reporter = register(REPORTER_PHONES[1]);
        Long postId = createPost(author, "长度");

        Map<String, Object> longDetail = body("post", postId, "abuse");
        longDetail.put("reasonDetail", "长".repeat(501));
        assertEquals(10001, report(reporter, longDetail).path("code").asInt(),
                "⭐ 补充说明超 500 字应在入口拦住 —— 否则会以数据库异常失败，"
                        + "用户看到的是「系统繁忙」");

        Map<String, Object> manyUrls = body("post", postId, "abuse");
        manyUrls.put("evidenceUrls", List.of("a.jpg", "b.jpg", "c.jpg", "d.jpg"));
        assertEquals(10001, report(reporter, manyUrls).path("code").asInt(),
                "⭐ 证据截图最多 3 张");

        System.out.println("[report-api] ✅ 长度校验：说明 501 字、截图 4 张均被拒");
    }
}
