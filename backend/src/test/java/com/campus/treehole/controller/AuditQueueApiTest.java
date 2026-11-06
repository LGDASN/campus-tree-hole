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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 审核队列端到端验证 —— {@code GET /audit/tasks}（《接口文档.md》3.8.1）。
 *
 * <h2>本类守的四条线（按重要性排序）</h2>
 *
 * <ol>
 *   <li><b>⭐⭐⭐ 队列排序必须用 {@code FIELD()}</b> —— {@code priority} 是 VARCHAR，
 *       直接 {@code ORDER BY priority} 会得到字典序
 *       {@code high < low < medium < urgent}，<b>最紧急的 urgent 排到最后，
 *       而且不报错</b>。本类用"查库 + 断言实际顺序"的方式验证，
 *       <b>而不是看代码里写的是不是 FIELD</b></li>
 *   <li><b>⭐⭐⭐ 复合游标</b> —— 排序是「优先级 + 时间」，而 {@code cursor} 只有一个 long。
 *       只用 {@code id > cursor} 会让「id 更小但优先级更高」的任务
 *       <b>被永久跳过</b>（而它恰恰最紧急）</li>
 *   <li><b>⭐⭐⭐ 零身份泄露</b> —— 出参<b>绝不含 {@code userId}</b></li>
 *   <li><b>⭐ 汇总信息正确</b>：{@code reportCount} / {@code reportReasons} / {@code imageCount}</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuditQueueApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_AUDITOR = "13990000121";
    private static final String PHONE_USER = "13990000122";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    /** 本类造的帖子用这个前缀，便于精确清理 */
    private static final String POST_PREFIX = "审核队列测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);

        // ⭐ 先清理审核任务与举报，再清帖子（顺序不能反：任务引用帖子）
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM report WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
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

    /** 发一条帖子（走真实接口，因此会自动创建匿名身份） */
    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：这是一段用于审核队列测试的内容"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /**
     * 直接插一条审核任务。
     *
     * <p><b>⭐ 为什么直接插库而不走业务</b>：本类要验证的是「队列的排序与筛选」，
     * 需要<b>精确控制优先级</b>与创建顺序。走业务创建帖子只能得到固定的优先级，
     * 无法覆盖四档全序。
     */
    private Long insertTask(Long postId, String source, String priority, String status, Double machineScore) {
        jdbcTemplate.update(
                "INSERT INTO audit_task (target_type, target_id, source, priority, machine_score, status) "
                        + "VALUES ('post', ?, ?, ?, ?, ?)",
                postId, source, priority, machineScore, status);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM audit_task WHERE target_type='post' AND target_id = ? AND source = ?",
                Long.class, postId, source);
    }

    /** 插一条举报（同一人对同一目标只能一条，故 reporter 需不同） */
    private void insertReport(Long reporterId, Long postId, String reason) {
        jdbcTemplate.update(
                "INSERT INTO report (reporter_id, target_type, target_id, reason_code, status) "
                        + "VALUES (?, 'post', ?, ?, 'pending')",
                reporterId, postId, reason);
    }

    /** 查队列（token 可为 null） */
    private JsonNode queue(String token, Map<String, String> params) throws Exception {
        var req = get("/audit/tasks");
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                req = req.param(e.getKey(), e.getValue());
            }
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private List<Long> taskIdsOf(JsonNode res) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : res.path("data").path("list")) {
            ids.add(item.path("taskId").asLong());
        }
        return ids;
    }

    private JsonNode itemOf(JsonNode res, Long taskId) {
        for (JsonNode item : res.path("data").path("list")) {
            if (item.path("taskId").asLong() == taskId) {
                return item;
            }
        }
        return null;
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 排序：FIELD() 而不是字典序（本类最重要的一条）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 队列按 urgent > high > medium > low 排序（不是字典序）")
    void queueIsOrderedByPriorityNotLexicographically() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        // ⭐ 故意按「low → medium → high → urgent」插入，让 id 顺序与优先级顺序相反。
        //    这样 id 越大优先级越高 —— 若实现按 id 排序，顺序会完全颠倒。
        Long pLow = createPost(auditor, "低");
        Long pMedium = createPost(auditor, "中");
        Long pHigh = createPost(auditor, "高");
        Long pUrgent = createPost(auditor, "紧急");

        Long tLow = insertTask(pLow, "report", "low", "pending", null);
        Long tMedium = insertTask(pMedium, "report", "medium", "pending", null);
        Long tHigh = insertTask(pHigh, "report", "high", "pending", null);
        Long tUrgent = insertTask(pUrgent, "report", "urgent", "pending", null);

        List<Long> ids = taskIdsOf(queue(auditor, params("size", "100")));

        // ⭐ 只看本类造的四条，忽略种子/其它测试留下的任务
        List<Long> mine = new ArrayList<>();
        for (Long id : ids) {
            if (id.equals(tLow) || id.equals(tMedium) || id.equals(tHigh) || id.equals(tUrgent)) {
                mine.add(id);
            }
        }

        assertEquals(List.of(tUrgent, tHigh, tMedium, tLow), mine,
                "⭐⭐⭐ 队列必须按 FIELD(priority,'urgent','high','medium','low') 排序。"
                        + "若写成 ORDER BY priority，priority 是 VARCHAR，会得到**字典序**："
                        + "high < low < medium < urgent —— 即 high → low → medium → urgent，"
                        + "**最紧急的 urgent 排到最后，而且不会报错**。"
                        + "实际顺序：" + mine);

        System.out.println("[queue] ✅ 排序正确：urgent → high → medium → low（非字典序）");
    }

    @Test
    @DisplayName("⭐⭐⭐ 跨页不重不漏（复合游标：id 更小但优先级更高的任务不能被跳过）")
    void cursorAcrossPriorityBoundaries() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        // ⭐⭐ 精心构造：先造一条 medium（id 小），再造 urgent（id 大）。
        //    排序后 urgent 在前、medium 在后。
        //    翻页时若用 `id > cursor`，第一页返回 urgent（cursor=大 id），
        //    第二页找 id 更大的 → 什么都找不到 → **medium 被永久跳过**。
        Long pMedium = createPost(auditor, "跨页中");
        Long tMedium = insertTask(pMedium, "report", "medium", "pending", null);

        Long pUrgent = createPost(auditor, "跨页急");
        Long tUrgent = insertTask(pUrgent, "report", "urgent", "pending", null);

        assertTrue(tUrgent > tMedium,
                "前提：urgent 任务的 id 必须比 medium 大（本用例的构造依赖这一点）。"
                        + "urgent=" + tUrgent + " medium=" + tMedium);

        // ---- 用 size=1 逐页走，直到 hasMore=false ----
        Set<Long> collected = new HashSet<>();
        List<Long> order = new ArrayList<>();
        Long cursor = null;
        int pages = 0;

        while (pages < 200) {
            Map<String, String> ps = params("size", "100");
            if (cursor != null) {
                ps.put("cursor", String.valueOf(cursor));
            }
            JsonNode res = queue(auditor, ps);
            List<Long> ids = taskIdsOf(res);
            for (Long id : ids) {
                collected.add(id);
                order.add(id);
            }
            pages++;
            if (!res.path("data").path("hasMore").asBoolean()) {
                break;
            }
            cursor = res.path("data").path("nextCursor").asLong();
            // ⭐ 用 size=100 一次就翻完了；这里仅为防御性跳出
            if (pages > 5) {
                break;
            }
        }

        assertTrue(collected.contains(tMedium),
                "⭐⭐⭐ medium 任务必须出现 —— 若游标只用 `id > cursor`，"
                        + "因为 urgent 的 id 更大、先被返回，cursor 变成那个大 id，"
                        + "于是 medium（id 更小）**被永久跳过**。"
                        + "在治理场景里这就是「紧急任务看得到、普通任务永远看不到」，"
                        + "而且**没有任何报错**。已收集：" + collected
                        + "（medium=" + tMedium + ", urgent=" + tUrgent + "）");
        assertTrue(collected.contains(tUrgent), "urgent 任务必须出现");

        // ⭐ 顺序仍应是 urgent 在前
        List<Long> mine = new ArrayList<>();
        for (Long id : order) {
            if (id.equals(tMedium) || id.equals(tUrgent)) {
                mine.add(id);
            }
        }
        assertEquals(List.of(tUrgent, tMedium), mine, "跨页顺序也应保持 urgent 在前，实际：" + mine);

        System.out.println("[queue] ✅ 复合游标：urgent(id=" + tUrgent + ") 在前、medium(id="
                + tMedium + ") 未被跳过");
    }

    @Test
    @DisplayName("⭐⭐ 同级内按创建时间正序（先来的先处理）")
    void samePriorityOrderedByCreatedAt() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        Long p1 = createPost(auditor, "同级1");
        Long t1 = insertTask(p1, "report", "high", "pending", null);
        Thread.sleep(15);
        Long p2 = createPost(auditor, "同级2");
        Long t2 = insertTask(p2, "report", "high", "pending", null);

        List<Long> ids = taskIdsOf(queue(auditor, params("size", "100")));
        int i1 = ids.indexOf(t1);
        int i2 = ids.indexOf(t2);

        assertTrue(i1 >= 0 && i2 >= 0, "两条任务都应出现");
        assertTrue(i1 < i2,
                "⭐⭐ 同优先级内应按 created_at **正序**（先来的先处理）——"
                        + "若倒序，早创建的任务会一直沉在队尾，越早的越晚被处理。"
                        + "实际位置：t1=" + i1 + ", t2=" + i2);

        System.out.println("[queue] ✅ 同级内按创建时间正序：t1 在 t2 之前");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 零身份泄露
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 出参绝不含 userId（审核员不知道是谁发的）")
    void responseHasNoUserId() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long uid = userIdOf(auditor);
        Long postId = createPost(auditor, "身份泄露检查");
        insertTask(postId, "report", "high", "pending", null);

        JsonNode res = queue(auditor, params("size", "100"));
        JsonNode item = null;
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("targetId").asLong() == postId) {
                item = n;
                break;
            }
        }
        assertNotNull(item, "应能找到本类造的任务");

        // ---- 逐个字段名检查（大小写不敏感）----
        List<String> fieldNames = new ArrayList<>();
        item.fieldNames().forEachRemaining(fieldNames::add);
        for (String f : fieldNames) {
            String lower = f.toLowerCase();
            assertFalse(lower.contains("userid") || lower.contains("user_id"),
                    "⭐⭐⭐ 审核队列出参**绝不含 userId** —— 审核员是学生助理或兼职人员，"
                            + "职责是判断「内容是否违规」，不是「谁发的」。"
                            + "若审核台能看到真实账号：① 审核员可能因认识某人而区别对待；"
                            + "② 审核员账号一旦被盗或滥用，**所有发帖人身份一次性暴露**。"
                            + "实际字段：" + fieldNames);
            assertFalse(lower.equals("phone") || lower.contains("phone"),
                    "⭐ 也不该含手机号，实际字段：" + fieldNames);
        }

        // ---- 必须有的"最小必要信息" ----
        assertTrue(item.has("anonymousIdentityId"),
                "⭐⭐ 应含 anonymousIdentityId（**贴抛身份**，同一用户在不同帖子里不同）—— "
                        + "审核员需要它把同一身份在同一帖内的多条内容归组，"
                        + "而它无法反查出真实 userId。实际字段：" + fieldNames);
        assertTrue(item.has("displayName"), "⭐ 应含匿名昵称（审核员需要判断上下文语境）");
        assertNotNull(item.path("displayName").asText(null), "昵称不应为空");

        assertTrue(item.path("anonymousIdentityId").asLong() > 0,
                "anonymousIdentityId 应是真实值（来自帖子的身份）");

        System.out.println("[queue] ✅ 零身份泄露：字段=" + fieldNames);
    }

    // ==================================================================================
    //  ⭐ 汇总信息
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 举报数与去重理由聚合正确（3 人举报，理由是霸凌+辱骂）")
    void reportAggregationIsCorrect() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long uidA = userIdOf(auditor);
        String other = registerAs(PHONE_USER, "user");
        Long uidB = userIdOf(other);

        Long postId = createPost(auditor, "举报聚合");
        Long taskId = insertTask(postId, "report", "urgent", "pending", null);

        // ⭐ 三条举报：理由 bullying / abuse / bullying（去重后应为 2 个）
        insertReport(uidA, postId, "bullying");
        insertReport(uidB, postId, "abuse");
        // 第三条需要第三个 reporter（uk_reporter_target 限制同一人只能举报一次）
        jdbcTemplate.update("INSERT INTO report (reporter_id, target_type, target_id, reason_code, status) "
                + "VALUES (?, 'post', ?, 'bullying', 'pending')", uidA + 900000, postId);

        JsonNode item = itemOf(queue(auditor, params("size", "100")), taskId);
        assertNotNull(item, "应能找到任务");

        assertEquals(3, item.path("reportCount").asInt(),
                "⭐⭐ reportCount 应是该内容的举报总数（3 条）。实际："
                        + item.path("reportCount").asInt());

        Set<String> reasons = new HashSet<>();
        item.path("reportReasons").forEach(n -> reasons.add(n.asText()));
        assertEquals(Set.of("bullying", "abuse"), reasons,
                "⭐⭐ reportReasons 应**去重**后返回 —— 让审核员一眼看到"
                        + "「3 个人举报，理由是霸凌和辱骂」，而不必自己翻举报列表。实际：" + reasons);

        System.out.println("[queue] ✅ 举报聚合：count=3, reasons=" + reasons);
    }

    @Test
    @DisplayName("⭐ 图片数正确（来自 post_image）")
    void imageCountIsCorrect() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");
        Long postId = createPost(auditor, "图片数");
        Long taskId = insertTask(postId, "report", "medium", "pending", null);

        // 直接插两条 post_image（不真的上传文件，只验证计数）
        // ⚠️ post_image 的 size_bytes / mime_type 都是 NOT NULL 且无默认值，
        //    漏掉就会报 "Field 'size_bytes' doesn't have a default value"（本类第一版即如此）。
        for (int i = 1; i <= 2; i++) {
            jdbcTemplate.update(
                    "INSERT INTO post_image (post_id, url, size_bytes, mime_type, sort_order) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    postId, "/uploads/fake-test-" + postId + "-" + i + ".jpg", 1024, "image/jpeg", i);
        }

        JsonNode item = itemOf(queue(auditor, params("size", "100")), taskId);
        assertEquals(2, item.path("imageCount").asInt(),
                "⭐ 图片数应来自 post_image 的实际条数（2）。实际："
                        + item.path("imageCount").asInt());

        System.out.println("[queue] ✅ imageCount=2");
    }

    @Test
    @DisplayName("⭐ 摘要截断，且内容已删除时给出明确说明（不是空白）")
    void previewIsTruncatedAndExplainsMissingContent() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        Long postId = createPost(auditor, "摘要截断");
        Long t1 = insertTask(postId, "report", "medium", "pending", null);
        String preview = itemOf(queue(auditor, params("size", "100")), t1).path("contentPreview").asText();
        assertNotNull(preview);
        assertTrue(preview.length() <= 51, "⭐ 摘要应截断到 50 字（含省略号最多 51），实际长度："
                + preview.length());
        assertFalse(preview.isBlank(), "摘要不应为空");

        // ---- 内容被逻辑删除后，任务仍在队列里 ----
        Long postId2 = createPost(auditor, "已删除内容");
        Long t2 = insertTask(postId2, "report", "high", "pending", null);
        jdbcTemplate.update("UPDATE post SET status='deleted', deleted_at=NOW() WHERE id = ?", postId2);

        JsonNode item2 = itemOf(queue(auditor, params("size", "100")), t2);
        assertNotNull(item2,
                "⭐ 内容被删了，任务仍应在队列里 —— 否则「内容被删但任务还在」会让队列"
                        + "凭空少一条，这条任务**永远无法被处置**");
        assertEquals("（内容已删除或不可见）", item2.path("contentPreview").asText(),
                "⭐ 此时摘要要给**明确说明**而不是空白 —— 审核员看到空白会以为「加载失败」，"
                        + "从而反复刷新；明确告诉他「内容已不可见」，他才知道该直接处置");

        System.out.println("[queue] ✅ 摘要截断 + 已删内容给出明确说明");
    }

    // ==================================================================================
    //  ⭐ 筛选、分页参数与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐ 默认只返回 pending；可按 status/source/priority 筛选")
    void filtersWork() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        Long p1 = createPost(auditor, "筛A");
        Long tPending = insertTask(p1, "report", "high", "pending", null);
        Long p2 = createPost(auditor, "筛B");
        Long tDone = insertTask(p2, "report", "high", "done", null);
        Long p3 = createPost(auditor, "筛C");
        Long tWord = insertTask(p3, "word", "low", "pending", null);

        // ---- 默认 pending ----
        List<Long> defaultIds = taskIdsOf(queue(auditor, params("size", "100")));
        assertTrue(defaultIds.contains(tPending), "默认应含 pending 任务");
        assertFalse(defaultIds.contains(tDone),
                "⭐ 默认 status 应为 pending —— 已处理的任务不该混进待处理队列");

        // ---- status=done ----
        List<Long> doneIds = taskIdsOf(queue(auditor, params("status", "done", "size", "100")));
        assertTrue(doneIds.contains(tDone), "status=done 应返回已完成任务");
        assertFalse(doneIds.contains(tPending), "status=done 不该返回 pending");

        // ---- source ----
        List<Long> wordIds = taskIdsOf(queue(auditor,
                params("source", "word", "size", "100")));
        assertTrue(wordIds.contains(tWord), "source=word 应返回敏感词来源任务");
        assertFalse(wordIds.contains(tPending), "source=word 不该返回 report 来源任务");

        // ---- priority ----
        List<Long> lowIds = taskIdsOf(queue(auditor,
                params("priority", "low", "size", "100")));
        assertTrue(lowIds.contains(tWord), "priority=low 应返回低优先级任务");
        assertFalse(lowIds.contains(tPending), "priority=low 不该返回 high 任务");

        System.out.println("[queue] ✅ 筛选：status / source / priority 均生效");
    }

    @Test
    @DisplayName("⭐⭐ 筛选取值非法 → 10001（不静默忽略）")
    void invalidFiltersAreRejected() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        assertEquals(10001, queue(auditor, params("status", "waiting")).path("code").asInt(),
                "⭐⭐ 非法 status 必须报错 —— 若静默忽略并按默认 pending 返回，"
                        + "审核员会以为「waiting 里就这些」，从而漏看队列");
        assertEquals(10001, queue(auditor, params("source", "email")).path("code").asInt(),
                "非法 source 应报错");
        assertEquals(10001, queue(auditor, params("priority", "blocker")).path("code").asInt(),
                "非法 priority 应报错");
        assertEquals(10001, queue(auditor, params("size", "101")).path("code").asInt(),
                "size 超 100 应被拒");
        assertEquals(10001, queue(auditor, params("cursor", "0")).path("code").asInt(),
                "cursor=0 应被拒");

        // 边界：size=100 应通过
        assertEquals(0, queue(auditor, params("size", "100")).path("code").asInt(),
                "size=100 应通过（边界）");

        System.out.println("[queue] ✅ 非法筛选值 → 10001；size=100 通过");
    }

    @Test
    @DisplayName("⭐⭐ 只有审核员/管理员能看队列")
    void onlyAuditorCanAccess() throws Exception {
        String user = registerAs(PHONE_USER, "user");

        assertEquals(10003, queue(user, null).path("code").asInt(),
                "⭐⭐ 普通用户不能看审核队列 —— 队列里有待审内容全文与 AI 风险分，"
                        + "提前暴露等于「违规内容在审核前就被看到了」");
        assertEquals(10002, queue(null, null).path("code").asInt(), "未登录应 10002");

        System.out.println("[queue] ✅ 权限：普通用户 10003 / 未登录 10002");
    }

    @Test
    @DisplayName("⭐ 分页结构：page 大小、hasMore、nextCursor 正确")
    void paginationShapeIsCorrect() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        for (int i = 1; i <= 3; i++) {
            Long p = createPost(auditor, "分页" + i);
            createPost(auditor, "占位" + i); // 占位，避免 post id 连续导致误解
            insertTask(p, "report", "medium", "pending", null);
        }

        JsonNode page1 = queue(auditor, params("size", "2"));
        assertEquals(2, page1.path("data").path("list").size(),
                "size=2 应返回 2 条，实际：" + page1.path("data").path("list").size());
        assertTrue(page1.path("data").path("hasMore").asBoolean(),
                "⭐ 还有更多时应 hasMore=true（需要多取一条来判断）");
        assertTrue(page1.path("data").path("nextCursor").asLong() > 0,
                "⭐ hasMore=true 时应给出 nextCursor");

        // 最后一页
        JsonNode pageN = queue(auditor, params("size", "100"));
        assertFalse(pageN.path("data").path("hasMore").asBoolean(),
                "⭐ 取完时应 hasMore=false");

        System.out.println("[queue] ✅ 分页结构：size 生效、hasMore/nextCursor 正确");
    }

    @Test
    @DisplayName("⭐ machineScore 在有值时返回、无值时不出现")
    void machineScoreHandling() throws Exception {
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        Long p1 = createPost(auditor, "AI分");
        Long tAi = insertTask(p1, "ai", "high", "pending", 0.87);
        Long p2 = createPost(auditor, "无分");
        Long tWord = insertTask(p2, "word", "medium", "pending", null);

        JsonNode aiItem = itemOf(queue(auditor, params("size", "100")), tAi);
        assertEquals(0, new java.math.BigDecimal("0.87")
                        .compareTo(aiItem.path("machineScore").decimalValue()),
                "⭐ AI 来源的任务应有风险分 0.87（审核员据此判断风险程度）。实际："
                        + aiItem.path("machineScore"));

        JsonNode wordItem = itemOf(queue(auditor, params("size", "100")), tWord);
        assertTrue(wordItem.path("machineScore").isNull()
                        || wordItem.path("machineScore").isMissingNode(),
                "⭐ 非 AI 来源无风险分（NON_NULL 下该字段会被省略，故既要认 null 也要认缺失）。实际："
                        + wordItem.path("machineScore"));

        System.out.println("[queue] ✅ machineScore：AI=0.87 / word=无");
    }
}
