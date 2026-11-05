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

import java.math.BigDecimal;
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
 * ⭐⭐ AI 识别结果接口的验证 —— {@code GET /ai/labels}（3.10.1）、
 * {@code PUT /ai/labels/{id}/false-positive}（3.10.2）。
 *
 * <h2>本类守的四条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 零身份泄露</b>：出参不含 {@code userId} / 手机号</li>
 *   <li><b>⭐⭐ 筛选正确</b>：风险分区间、只看误判</li>
 *   <li><b>⭐⭐ 误判回流</b>：能标记、能取消、幂等</li>
 *   <li><b>⭐⭐ 情绪来源可区分</b>（FR-AI-011）：{@code user} vs {@code ai}</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiLabelApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_AUDITOR = "13990000191";
    private static final String PHONE_USER = "13990000192";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "AI标签测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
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

    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：用于 AI 识别结果接口测试"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /** 直接造一条识别记录（不依赖 AI 开关，保证用例可控） */
    private Long insertLabel(Long postId, double riskScore, String labelsJson,
                             String emotionGuess, String emotionSource) {
        jdbcTemplate.update(
                "INSERT INTO ai_label (target_type, target_id, provider, risk_score, labels, "
                        + "emotion_guess, emotion_source, is_false_positive) "
                        + "VALUES ('post', ?, 'deepseek', ?, ?, ?, ?, 0)",
                postId, BigDecimal.valueOf(riskScore), labelsJson, emotionGuess, emotionSource);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM ai_label WHERE target_type='post' AND target_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, postId);
    }

    private JsonNode list(String token, String... kv) throws Exception {
        var req = get("/ai/labels");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode findItem(JsonNode res, Long labelId) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("labelId").asLong() == labelId) {
                return n;
            }
        }
        return null;
    }

    private JsonNode mark(String token, Long labelId, Boolean value) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (value != null) {
            body.put("falsePositive", value);
        }
        var req = put("/ai/labels/" + labelId + "/false-positive")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    // ==================================================================================
    //  ⭐⭐⭐ 零身份泄露
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 出参不含 userId / 手机号，只给贴抛身份与昵称")
    void responseHasNoIdentity() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_USER, "user");
        Long postId = createPost(author, "零泄露");
        Long labelId = insertLabel(postId, 0.87, "[{\"label\":\"ad\"}]", null, "user");

        JsonNode res = list(auditor, "size", "100");
        JsonNode item = findItem(res, labelId);
        assertNotNull(item, "应能找到刚造的识别记录：" + res);

        List<String> names = new ArrayList<>();
        item.fieldNames().forEachRemaining(names::add);
        for (String f : names) {
            String lower = f.toLowerCase();
            assertFalse(lower.contains("userid") || lower.contains("user_id"),
                    "⭐⭐⭐ AI 识别结果出参**绝不含 userId** —— "
                            + "它与审核队列同一条纪律：AI 打分针对内容，不针对人。"
                            + "实际字段：" + names);
            assertFalse(lower.contains("phone"),
                    "⭐ 也不该含手机号，实际字段：" + names);
        }
        assertTrue(item.has("anonymousIdentityId"),
                "⭐⭐ 应含 anonymousIdentityId（**贴抛身份**，跨帖不可关联）");
        assertTrue(item.has("displayName"), "⭐ 应含匿名昵称");
        assertEquals(1, item.path("labels").size(), "⭐ 应返回命中标签，让审核员判断是哪类违规");
        assertEquals("ad", item.path("labels").get(0).path("label").asText());

        System.out.println("[ai-label] ✅ 零身份泄露：字段=" + names);
    }

    @Test
    @DisplayName("⭐⭐ emotionSource 区分用户手选与 AI 推断（FR-AI-011）")
    void emotionSourceIsDistinguishable() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_USER, "user");
        Long postId = createPost(author, "情绪来源");
        Long labelId = insertLabel(postId, 0.5, "[]", "anxious", "ai");

        JsonNode item = findItem(list(auditor, "size", "100"), labelId);
        assertEquals("ai", item.path("emotionSource").asText(),
                "⭐⭐ 必须能区分「情绪是用户自己选的还是机器猜的」—— "
                        + "两者混在一起统计时，情绪分布的数据就不可信了。"
                        + "例如「焦虑占 40%」，若其中一半是 AI 猜的，这个数字说明不了任何事");
        assertEquals("anxious", item.path("emotionGuess").asText());
        assertNotNull(item.path("provider").asText(null),
                "⭐ 应返回 provider（服务商与版本）—— 没有版本记录的 AI 效果对比没法做");

        System.out.println("[ai-label] ✅ emotionSource=ai / provider=" + item.path("provider").asText());
    }

    // ==================================================================================
    //  ⭐⭐ 筛选
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 风险分区间筛选与「只看误判」筛选正确")
    void filtersWork() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_USER, "user");
        Long p1 = createPost(author, "低分");
        Long p2 = createPost(author, "高分");
        Long low = insertLabel(p1, 0.2, "[]", null, "user");
        Long high = insertLabel(p2, 0.9, "[]", null, "user");

        // ---- 区间筛选 ----
        JsonNode res = list(auditor, "minScore", "0.5", "maxScore", "1", "size", "100");
        assertNotNull(findItem(res, high), "0.9 应落在 [0.5, 1] 区间");
        assertEquals(null, findItem(res, low), "0.2 不该出现在 [0.5, 1] 区间内");

        // ---- 只看误判 ----
        assertEquals(0, mark(auditor, high, true).path("code").asInt(), "标记应成功");
        JsonNode fp = list(auditor, "falsePositive", "true", "size", "100");
        assertNotNull(findItem(fp, high), "已标记误判的应出现在 falsePositive=true 结果里");
        assertEquals(null, findItem(fp, low), "未标记的不该出现");

        JsonNode notFp = list(auditor, "falsePositive", "false", "size", "100");
        assertEquals(null, findItem(notFp, high), "已标记的不该出现在 falsePositive=false 结果里");

        System.out.println("[ai-label] ✅ 筛选：风险分区间 + 只看误判均生效");
    }

    @Test
    @DisplayName("⭐⭐ 区间颠倒 → 10001（不返回空列表）")
    void reversedRangeIsRejected() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        JsonNode res = list(auditor, "minScore", "0.9", "maxScore", "0.1");
        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐ 区间传反了必须报错而不是返回空列表 —— "
                        + "否则审核员会以为「这段时间 AI 一条都没判过」，"
                        + "而不是「我参数传错了」。实际：" + res.path("message").asText());

        assertEquals(10001, list(auditor, "minScore", "-0.1").path("code").asInt(),
                "分数越界应报错");
        assertEquals(10001, list(auditor, "maxScore", "1.5").path("code").asInt(),
                "分数越界应报错");
        assertEquals(10001, list(auditor, "size", "101").path("code").asInt(),
                "size 超 100 应被拒");

        System.out.println("[ai-label] ✅ 参数校验：区间颠倒/越界/size 超限 → 10001");
    }

    // ==================================================================================
    //  ⭐⭐ 误判回流
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 标记误判 → 落库 + 写审计日志；可取消；幂等")
    void markFalsePositiveWorks() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long auditorId = userIdOf(auditor);
        String author = registerAs(PHONE_USER, "user");
        Long postId = createPost(author, "误判回流");
        Long labelId = insertLabel(postId, 0.8, "[]", null, "user");

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", auditorId);

        // ---- 标记 ----
        assertEquals(0, mark(auditor, labelId, true).path("code").asInt(), "标记应成功");
        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_false_positive FROM ai_label WHERE id = ?", Boolean.class, labelId),
                "⭐⭐ 标记必须落库 —— 它是「误判回流」的唯一凭据；"
                        + "没有它，误判就只是「用户抱怨一下」，无法变成改进依据");

        // ---- 审计留痕 ----
        Integer logs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE operator_id = ? "
                        + "AND action = 'EDIT_AI_LABEL'", Integer.class, auditorId);
        assertEquals(1, logs,
                "⭐ 管理端写操作必须留痕（项目硬约束）—— 误判标记会影响「误判率」这个治理指标，"
                        + "谁改的、什么时候改的必须可追溯");

        // ---- 幂等：再标一次仍成功 ----
        assertEquals(0, mark(auditor, labelId, true).path("code").asInt(),
                "⭐⭐ 重复标记应成功（幂等）—— 审核员可能连续点击，"
                        + "报错会让他以为「操作失败了」，反而更可能反复点");

        // ---- 取消标记 ----
        assertEquals(0, mark(auditor, labelId, false).path("code").asInt(), "取消标记应成功");
        assertEquals(Boolean.FALSE, jdbcTemplate.queryForObject(
                "SELECT is_false_positive FROM ai_label WHERE id = ?", Boolean.class, labelId),
                "⭐⭐ 必须支持取消标记 —— 审核员会标错（手滑、看错内容），"
                        + "没有取消通道的错误标记会永久污染误判率统计");

        System.out.println("[ai-label] ✅ 误判回流：标记/幂等/取消 + EDIT_AI_LABEL 审计日志");
    }

    @Test
    @DisplayName("⭐⭐ 记录不存在 → 10004；未传 falsePositive → 10001")
    void validationAndNotFound() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        assertEquals(10004, mark(auditor, 999999999L, true).path("code").asInt(),
                "记录不存在应返回 10004");

        String author = registerAs(PHONE_USER, "user");
        Long postId = createPost(author, "缺字段");
        Long labelId = insertLabel(postId, 0.6, "[]", null, "user");

        assertEquals(10001, mark(auditor, labelId, null).path("code").asInt(),
                "⭐⭐ 未传 falsePositive 必须报错而不是默认取消标记 —— "
                        + "若用基本类型 boolean，缺省会得到 false，"
                        + "一次字段名写错就会把别人的标记悄悄清掉");

        System.out.println("[ai-label] ✅ 校验：10004 / 未传字段 10001");
    }

    // ==================================================================================
    //  ⭐ 权限与分页
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只有审核员能看识别结果 / 标记误判")
    void onlyAuditorCanAccess() throws Exception {
        String user = registerAs(PHONE_USER, "user");

        assertEquals(10003, list(user, "size", "10").path("code").asInt(),
                "⭐⭐ 普通用户不能看 AI 识别结果 —— "
                        + "「你被打了 0.87 分」会诱发用户试探规则");
        assertEquals(10002, list(null, "size", "10").path("code").asInt(), "未登录应 10002");
        assertEquals(10003, mark(user, 1L, true).path("code").asInt(), "普通用户不能标记误判");

        System.out.println("[ai-label] ✅ 权限：普通用户 10003 / 未登录 10002");
    }

    @Test
    @DisplayName("⭐ 游标分页可用（回调数据不重不漏）")
    void paginationWorks() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        String author = registerAs(PHONE_USER, "user");

        List<Long> created = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            Long pid = createPost(author, "分页" + i);
            created.add(insertLabel(pid, 0.5, "[]", null, "user"));
        }

        JsonNode page1 = list(auditor, "size", "1");
        assertEquals(1, page1.path("data").path("list").size(), "size=1 应返回 1 条");
        assertTrue(page1.path("data").path("hasMore").asBoolean(), "应有更多");
        long cursor = page1.path("data").path("nextCursor").asLong();
        assertTrue(cursor > 0, "应返回 nextCursor");

        JsonNode page2 = list(auditor, "size", "1", "cursor", String.valueOf(cursor));
        long secondId = page2.path("data").path("list").get(0).path("labelId").asLong();
        assertFalse(secondId == page1.path("data").path("list").get(0).path("labelId").asLong(),
                "⭐ 第二页不该重复第一页的记录");

        System.out.println("[ai-label] ✅ 分页：size/nextCursor 正常，不重复");
    }
}
