package com.campus.treehole.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.ai.AiAuditResult;
import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.ContentAuditClient;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.task.AiAuditAsyncService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ AI 内容识别的验证 —— 《开发流程文档.md》阶段五任务 2。
 *
 * <h2>本类守的四条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ AI 不在发帖主链路</b>：识别慢（模拟 3 秒）时发帖仍然**立刻返回**</li>
 *   <li><b>⭐⭐⭐ 降级</b>：识别失败 / 返回 null / 抛异常时，发帖照常成功、不写假标签</li>
 *   <li><b>⭐⭐ 达阈值补建审核任务</b>：风险分 ≥ 阈值 → {@code audit_task(source='ai')}，
 *       且优先级按分数细分、urgent 有 deadline</li>
 *   <li><b>⭐⭐ 开关关闭时完全不调用 AI</b>（答辩断网的场景）</li>
 * </ol>
 *
 * <p><b>⚠️ 怎么测异步</b>：{@code auditAsync} 立即返回，真正的识别在线程池里。
 * 因此断言前需要<b>轮询等待</b>（{@link #await(Supplier)}），
 * 而不是 {@code Thread.sleep(500)} 然后赌它跑完了。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiAuditTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AiAuditService aiAuditService;
    @Autowired private AiAuditAsyncService aiAuditAsyncService;
    @Autowired private AiProperties aiProperties;

    /** ⭐ 替换真实客户端：不联网，且能精确控制返回 */
    @MockBean private ContentAuditClient contentAuditClient;

    private static final String P = "139";
    private static final String PHONE = "13990000161";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "AI识别测试帖-";

    private String originalApiKey;
    private boolean originalAuditEnabled;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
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
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));

        // 还原 AI 配置（用例会临时打开开关）
        if (originalApiKey != null) {
            aiProperties.setApiKey(originalApiKey);
        }
        aiProperties.setAuditEnabled(originalAuditEnabled);
    }

    @BeforeEach
    void rememberConfig() {
        originalApiKey = aiProperties.getApiKey();
        originalAuditEnabled = aiProperties.isAuditEnabled();
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String register() throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", PHONE, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
    }

    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：这是一段用于 AI 识别测试的内容"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /** 打开 AI 开关并给一个假 key（让 {@code available()} 为 true） */
    private void enableAi() {
        aiProperties.setAuditEnabled(true);
        aiProperties.setApiKey("test-fake-key");
    }

    /** 轮询等待条件成立（异步断言，最长 3 秒） */
    private void await(Supplier<Boolean> condition, String message) {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.get())) {
                return;
            }
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertTrue(condition.get(), message);
    }

    private Map<String, Object> labelRow(Long postId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT risk_score, labels, emotion_guess, emotion_source, is_false_positive "
                        + "FROM ai_label WHERE target_type='post' AND target_id = ?", postId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<Map<String, Object>> aiTasks(Long postId) {
        return jdbcTemplate.queryForList(
                "SELECT priority, machine_score, status, deadline_at FROM audit_task "
                        + "WHERE target_type='post' AND target_id = ? AND source='ai'", postId);
    }

    // ==================================================================================
    //  ⭐⭐⭐ 开关关闭：完全不调用 AI
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ AI 关闭时发帖完全正常，且一次都不调用客户端")
    void disabledAiIsNeverCalled() throws Exception {
        aiProperties.setAuditEnabled(false);
        aiProperties.setApiKey("");

        String token = register();
        Long postId = createPost(token, "关闭AI");
        assertNotNull(postId, "AI 关闭时发帖必须成功");

        // 给它一点时间"万一"被调用了
        Thread.sleep(200);

        verify(contentAuditClient, never()).audit(anyString());
        assertNull(labelRow(postId), "AI 关闭时不该写 ai_label");
        assertEquals(0, aiTasks(postId).size(), "AI 关闭时不该建审核任务");

        System.out.println("[ai-audit] ✅ 关闭 AI：发帖正常、客户端零调用、无标签无任务");
    }

    @Test
    @DisplayName("⭐⭐ 开关打开但没有 api-key 时同样不调用（部署常见状态）")
    void missingApiKeySkipsSilently() throws Exception {
        aiProperties.setAuditEnabled(true);
        aiProperties.setApiKey("");

        assertFalse(aiAuditService.available(),
                "⭐⭐ 开关打开但没配 key 时，available() 必须为 false —— "
                        + "否则每条内容都会发起一次注定 401 的请求，白白消耗线程与连接，"
                        + "还会把日志刷满 401");

        String token = register();
        Long postId = createPost(token, "无Key");
        Thread.sleep(200);

        verify(contentAuditClient, never()).audit(anyString());
        assertNull(labelRow(postId), "无 key 时不该写 ai_label");

        System.out.println("[ai-audit] ✅ 无 api-key：静默跳过，零调用");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 异步：不在发帖主链路
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 识别慢 3 秒时，发帖仍然立刻返回（AI 不在主链路）")
    void slowAiDoesNotBlockPosting() throws Exception {
        enableAi();
        // ⭐ 让"AI"慢 3 秒
        when(contentAuditClient.audit(anyString())).thenAnswer(inv -> {
            Thread.sleep(3000);
            return new AiAuditResult(0.1, List.of(), "none");
        });

        String token = register();
        long start = System.currentTimeMillis();
        Long postId = createPost(token, "慢AI");
        long cost = System.currentTimeMillis() - start;

        assertNotNull(postId, "发帖必须成功");
        assertTrue(cost < 1500,
                "⭐⭐⭐ 发帖耗时不能受 AI 影响 —— 这是本项目铁律「AI 挂掉不阻断发帖」的核心。"
                        + "本用例让 AI 慢 3 秒，若发帖也慢 3 秒，说明识别跑在了主链路上（同步）。"
                        + "实际耗时：" + cost + "ms（应远小于 3000）");

        System.out.println("[ai-audit] ✅ 发帖耗时 " + cost + "ms（AI 慢 3s 也未被拖住）");
    }

    // ==================================================================================
    //  ⭐⭐ 达阈值补建审核任务
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 风险分 ≥ 阈值：写标签 + 补建 urgent 审核任务（含 machineScore 与 deadline）")
    void highRiskCreatesAuditTask() throws Exception {
        enableAi();
        when(contentAuditClient.audit(anyString()))
                .thenReturn(new AiAuditResult(0.95, List.of("abuse", "porn"), "angry"));

        String token = register();
        Long postId = createPost(token, "高风险");

        await(() -> labelRow(postId) != null, "应写入 ai_label");

        Map<String, Object> label = labelRow(postId);
        assertEquals("ai", label.get("emotion_source"),
                "⭐ emotion_source 必须写 'ai' —— 用户手选的情绪在 post.emotion_tag，两者不能混");
        assertTrue(String.valueOf(label.get("labels")).contains("abuse"),
                "⭐ 标签应落库（管理端详情页要展示「AI 为什么给这个分」）。实际："
                        + label.get("labels"));

        await(() -> !aiTasks(postId).isEmpty(), "风险分 0.95 应补建审核任务");
        Map<String, Object> task = aiTasks(postId).get(0);
        assertEquals("urgent", task.get("priority"),
                "⭐⭐ 风险分 0.95 ≥ 0.9 应给 urgent（肉眼可见的违规不该慢慢排队）。实际："
                        + task.get("priority"));
        assertNotNull(task.get("machine_score"), "⭐ machine_score 应记录 AI 风险分");
        assertNotNull(task.get("deadline_at"),
                "⭐⭐ urgent 任务必须有 deadline（FR-AUDIT-009：15 分钟未处理提醒）—— "
                        + "没有截止时间，urgent 就只是「名字叫紧急」");
        assertEquals("pending", task.get("status"));

        System.out.println("[ai-audit] ✅ 高风险：ai_label + urgent 任务（含 machineScore/deadline）");
    }

    @Test
    @DisplayName("⭐⭐ 风险分 < 阈值：写标签但**不建**审核任务")
    void lowRiskWritesLabelOnly() throws Exception {
        enableAi();
        when(contentAuditClient.audit(anyString()))
                .thenReturn(new AiAuditResult(0.2, List.of(), "calm"));

        String token = register();
        Long postId = createPost(token, "低风险");

        await(() -> labelRow(postId) != null, "应写入 ai_label");
        Thread.sleep(200);

        assertNotNull(labelRow(postId), "⭐⭐ 未达阈值也应写 ai_label —— "
                + "它是「识别过什么」的事实记录，供管理端查看与标记误判");
        assertEquals(0, aiTasks(postId).size(),
                "风险分 0.2 < 阈值 0.7，不该建审核任务（否则审核队列会被正常内容淹没）");

        System.out.println("[ai-audit] ✅ 低风险：仅写标签，不建任务");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 降级
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 客户端返回 null（超时/失败）：不写假标签、不建任务、不抛异常")
    void degradeWhenClientReturnsNull() throws Exception {
        enableAi();
        when(contentAuditClient.audit(anyString())).thenReturn(null);

        String token = register();
        Long postId = createPost(token, "降级");
        assertNotNull(postId, "AI 不可用时发帖必须成功");

        Thread.sleep(300);

        assertNull(labelRow(postId),
                "⭐⭐⭐ 客户端返回 null 时**绝不能**写一条 riskScore=0 的标签 —— "
                        + "那会让管理端以为「AI 认为这条内容安全」，是**伪造结论**");
        assertEquals(0, aiTasks(postId).size(), "降级时不该建审核任务");

        System.out.println("[ai-audit] ✅ 降级：不写假标签、不建任务、发帖正常");
    }

    @Test
    @DisplayName("⭐⭐⭐ 客户端抛异常：同样被吞掉，发帖不受影响")
    void degradeWhenClientThrows() throws Exception {
        enableAi();
        when(contentAuditClient.audit(anyString()))
                .thenThrow(new RuntimeException("模拟 AI 服务 500"));

        String token = register();
        Long postId = createPost(token, "异常");
        assertNotNull(postId, "AI 抛异常时发帖必须成功");

        Thread.sleep(300);
        assertNull(labelRow(postId), "异常时不该写标签");

        System.out.println("[ai-audit] ✅ 客户端异常：被吞掉，发帖正常");
    }

    // ==================================================================================
    //  ⭐ 幂等与 upsert
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 重复识别不重复建任务，且 ai_label 走 upsert 不报唯一键冲突")
    void reAuditIsIdempotent() throws Exception {
        enableAi();
        when(contentAuditClient.audit(anyString()))
                .thenReturn(new AiAuditResult(0.85, List.of("abuse"), "angry"));

        String token = register();
        Long postId = createPost(token, "重复识别");
        await(() -> !aiTasks(postId).isEmpty(), "第一次应建任务");

        // ⭐ 直接再跑两次识别（模拟编辑后重识别 / 人工重跑）
        aiAuditAsyncService.audit("post", postId, POST_PREFIX + "重复识别：内容");
        aiAuditAsyncService.audit("post", postId, POST_PREFIX + "重复识别：内容");
        Thread.sleep(400);

        assertEquals(1, aiTasks(postId).size(),
                "⭐⭐ 重复识别**不能**建出多条 AI 任务 —— 靠 `uk_target_source` 唯一索引防重。"
                        + "若变成 3 条，审核员会看到同一内容重复排队。实际：" + aiTasks(postId).size());

        Integer labelCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_label WHERE target_type='post' AND target_id = ?",
                Integer.class, postId);
        assertEquals(1, labelCount,
                "⭐⭐ ai_label 必须走 upsert（`uk_target` 一条内容只留最新结果）—— "
                        + "若用普通 insert，第二次会因唯一键冲突抛异常，而那是异步线程里，"
                        + "表现为「编辑过的帖子永远拿不到新识别结果」");

        System.out.println("[ai-audit] ✅ 幂等：3 次识别 → 1 条任务 + 1 条标签");
    }

    @Test
    @DisplayName("⭐⭐ 与敏感词任务并存：source 不同，各自一条")
    void aiTaskCoexistsWithWordTask() throws Exception {
        enableAi();
        when(contentAuditClient.audit(anyString()))
                .thenReturn(new AiAuditResult(0.92, List.of("abuse"), "angry"));

        String token = register();
        Long postId = createPost(token, "并存");

        // 手动造一条 word 来源的任务，验证两条共存
        jdbcTemplate.update("INSERT INTO audit_task (target_type, target_id, source, priority, status) "
                + "VALUES ('post', ?, 'word', 'high', 'pending')", postId);

        await(() -> aiTasks(postId).size() == 1, "应建 AI 任务");

        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_task WHERE target_type='post' AND target_id = ?",
                Integer.class, postId);
        assertEquals(2, total,
                "⭐⭐ AI 任务与词库任务**各自一条**（唯一索引是 target+source）—— 这是刻意的："
                        + "两条任务来自两条不同判据，审核员需要分别看到「词库拦了它」与「AI 也认为有问题」。"
                        + "合并会丢掉『AI 也认为有问题』这个信息");

        System.out.println("[ai-audit] ✅ word + ai 两条任务并存");
    }
}
