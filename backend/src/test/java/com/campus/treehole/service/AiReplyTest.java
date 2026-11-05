package com.campus.treehole.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.ai.AiProperties;
import com.campus.treehole.ai.AiReplyClient;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ AI 暖心回复的验证 —— 《开发流程文档.md》阶段五任务 3。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 过审后才展示</b>（BR-051）：只有 {@code review_status='passed'} 才出现在详情页</li>
 *   <li><b>⭐⭐ 触发条件</b>：拦截级 / 负面情绪 且 <b>无评论</b> 才生成</li>
 *   <li><b>⭐⭐ 兜底模板必备</b>：AI 失败时页面不空白（文档明确要求）</li>
 *   <li><b>⭐⭐ 强制标识</b>（FR-AI-005）：{@code is_ai_generated=1} + 披露文案不可为空</li>
 *   <li><b>⭐ 幂等</b>：同一帖子最多 1 条（{@code uk_post}，BR-054 防刷屏）</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiReplyTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AiProperties aiProperties;
    @Autowired private AiReplyService aiReplyService;

    /** ⭐ 替换真实客户端：不联网，可控返回 */
    @MockBean private AiReplyClient aiReplyClient;

    @Value("${treehole.schedule.enabled:false}")
    private boolean scheduleEnabled;

    private static final String P = "139";
    private static final String PHONE = "13990000171";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "暖心回复测试帖-";

    private boolean originalEnabled;
    private String originalKey;
    private int originalLimit;

    @BeforeEach
    void remember() {
        originalEnabled = aiProperties.isReplyEnabled();
        originalKey = aiProperties.getApiKey();
        originalLimit = aiProperties.getReplyDailyLimit();
    }

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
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

        aiProperties.setReplyEnabled(originalEnabled);
        aiProperties.setApiKey(originalKey);
        aiProperties.setReplyDailyLimit(originalLimit);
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

    /** 发帖；返回 postId。{@code emotionTag} 可空 */
    private Long createPost(String token, String suffix, String emotionTag) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("content", POST_PREFIX + suffix + "：最近压力好大，有点撑不住了");
        if (emotionTag != null) {
            body.put("emotionTag", emotionTag);
        }
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private void enableAi() {
        aiProperties.setReplyEnabled(true);
        aiProperties.setApiKey("test-fake-key");
    }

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

    private Map<String, Object> replyRow(Long postId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT content, review_status, is_ai_generated, ai_disclosure_text, provider "
                        + "FROM ai_reply WHERE post_id = ?", postId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private int replyCount(Long postId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_reply WHERE post_id = ?", Integer.class, postId);
        return n == null ? 0 : n;
    }

    // ==================================================================================
    //  ⭐⭐ 触发条件
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 负面情绪 + 无评论 → 生成回复，且过审后可见")
    void negativeEmotionTriggersReply() throws Exception {
        enableAi();
        when(aiReplyClient.generateReply(anyString(), any()))
                .thenReturn("别一个人扛着，愿意说出来就已经很勇敢了。");

        String token = register();
        Long postId = createPost(token, "负面情绪", "anxious");

        await(() -> replyRow(postId) != null, "负面情绪应触发暖心回复");

        Map<String, Object> row = replyRow(postId);
        assertEquals("passed", row.get("review_status"),
                "⭐⭐ 干净内容应直接 passed —— 若一律 pending，AI 回复**永远不展示**"
                        + "（本项目没有 AI 回复的人工审核入口），功能等于白做");
        assertEquals(Boolean.TRUE, row.get("is_ai_generated"),
                "⭐⭐ is_ai_generated 必须为 1（FR-AI-005 法定义务）");
        assertEquals("本回复由 AI 生成", row.get("ai_disclosure_text"),
                "⭐⭐ 披露文案不可为空 —— 任何渲染此内容的接口都必须返回它");

        // ⭐ 详情页应能看到它
        JsonNode detail = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        JsonNode aiReply = detail.path("data").path("aiReply");
        assertFalse(aiReply.isMissingNode() || aiReply.isNull(),
                "⭐⭐ 过审后的回复必须出现在详情页（否则功能没有意义）");
        assertTrue(aiReply.path("content").asText().contains("勇敢"),
                "详情页返回的应是生成的文案，实际：" + aiReply);

        System.out.println("[ai-reply] ✅ 负面情绪触发：passed + 强制标识 + 详情页可见");
    }

    @Test
    @DisplayName("⭐⭐ 已有评论 → 不再生成（AI 不该在别人聊起来后插话）")
    void hasCommentsSkipsReply() throws Exception {
        enableAi();
        when(aiReplyClient.generateReply(anyString(), any())).thenReturn("回复文案");

        String token = register();
        Long postId = createPost(token, "已有评论", "sad");

        // ⭐ 在触发器跑起来之前先插一条评论（模拟"发帖后很快有人回复"）
        jdbcTemplate.update("INSERT INTO comment (post_id, anonymous_identity_id, content, status) "
                        + "VALUES (?, (SELECT id FROM anonymous_identity WHERE post_id = ? LIMIT 1), '我也一样', 'published')",
                postId, postId);
        // 若上一条因身份为空失败，则用一个通用身份兜底
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM comment WHERE post_id = ?", Integer.class, postId);
        if (cnt == null || cnt == 0) {
            jdbcTemplate.update("INSERT INTO comment (post_id, anonymous_identity_id, content, status) "
                            + "SELECT ?, id, '我也一样', 'published' FROM anonymous_identity LIMIT 1", postId);
        }

        Thread.sleep(600);

        assertEquals(0, replyCount(postId),
                "⭐⭐ 已有评论时**不该**生成 AI 回复 —— 真人已经回应，AI 再插话会立刻显得机械。"
                        + "这条是本功能最影响观感的约束");

        System.out.println("[ai-reply] ✅ 已有评论：不生成");
    }

    @Test
    @DisplayName("⭐ 既无拦截级也无负面情绪 → 不生成")
    void neutralPostGetsNoReply() throws Exception {
        enableAi();
        when(aiReplyClient.generateReply(anyString(), any())).thenReturn("不该出现的回复");

        String token = register();
        Long postId = createPost(token, "中性", "happy");

        Thread.sleep(500);
        assertEquals(0, replyCount(postId),
                "⭐ 情绪为 happy 且未被拦截时不该生成 —— 否则每个帖子下面都挂一条 AI 回复，"
                        + "那会让整个社区显得没有人味");
        verify(aiReplyClient, never()).generateReply(anyString(), any());

        System.out.println("[ai-reply] ✅ 中性内容：不生成、零调用");
    }

    @Test
    @DisplayName("⭐⭐ 功能关闭 → 完全不生成、零 AI 调用")
    void disabledFeatureDoesNothing() throws Exception {
        aiProperties.setReplyEnabled(false);
        aiProperties.setApiKey("");

        String token = register();
        Long postId = createPost(token, "关闭", "anxious");

        Thread.sleep(500);
        assertEquals(0, replyCount(postId), "功能关闭时不该生成");
        verify(aiReplyClient, never()).generateReply(anyString(), any());

        System.out.println("[ai-reply] ✅ 功能关闭：零生成、零调用");
    }

    // ==================================================================================
    //  ⭐⭐ 兜底模板
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ AI 返回 null → 用兜底模板，页面不空白")
    void fallbackTemplateWhenAiFails() throws Exception {
        enableAi();
        when(aiReplyClient.generateReply(anyString(), any())).thenReturn(null);

        String token = register();
        Long postId = createPost(token, "兜底", "sad");

        await(() -> replyRow(postId) != null, "AI 失败也应有兜底回复");

        Map<String, Object> row = replyRow(postId);
        String content = String.valueOf(row.get("content"));
        assertFalse(content.isBlank(),
                "⭐⭐⭐ **兜底模板必备** —— AI 服务超时/欠费/断网时，"
                        + "若直接返回 null，帖子详情页的 AI 回复位就是空白，"
                        + "答辩现场会很难看。文档明确要求「保证页面不空白」");
        assertTrue(content.length() > 10, "兜底文案应是一句完整的话，实际：" + content);
        assertEquals(Boolean.TRUE, row.get("is_ai_generated"),
                "⭐ 兜底模板也是 AI 行为的产物，同样必须标识（不能因为是预置文案就不标）");

        System.out.println("[ai-reply] ✅ 兜底模板生效：" + content);
    }

    @Test
    @DisplayName("⭐⭐ 未配 Key 时不发起 HTTP，直接用兜底")
    void noApiKeyUsesFallbackWithoutHttp() throws Exception {
        aiProperties.setReplyEnabled(true);
        aiProperties.setApiKey("");

        String token = register();
        Long postId = createPost(token, "无Key兜底", "angry");

        await(() -> replyRow(postId) != null, "未配 Key 也应有兜底回复");
        verify(aiReplyClient, never()).generateReply(anyString(), any());

        System.out.println("[ai-reply] ✅ 无 Key：不发 HTTP，直接用兜底");
    }

    // ==================================================================================
    //  ⭐⭐ 过审（BR-051）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ AI 回复自身命中拦截词 → pending，不对外展示")
    void dirtyReplyStaysPendingAndHidden() throws Exception {
        enableAi();
        // ⭐ 让"AI"输出命中词库 intercept 档的内容（种子词「废物」为 intercept）
        when(aiReplyClient.generateReply(anyString(), any()))
                .thenReturn("你这废物就别哭了");

        String token = register();
        Long postId = createPost(token, "脏回复", "sad");

        await(() -> replyRow(postId) != null, "应生成回复记录");

        Map<String, Object> row = replyRow(postId);
        assertEquals("pending", row.get("review_status"),
                "⭐⭐⭐ **AI 回复本身也必须过审**（BR-051）—— "
                        + "若 AI 输出了违规内容却直接 passed，那 AI 就成了绕过审核的后门。"
                        + "命中拦截级时应留 pending 等人工。实际：" + row.get("review_status"));

        // ⭐ 详情页不应展示它
        JsonNode detail = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        JsonNode aiReply = detail.path("data").path("aiReply");
        assertTrue(aiReply.isMissingNode() || aiReply.isNull(),
                "⭐⭐⭐ 未过审的回复**绝不能**出现在详情页 —— 接口按 review_status=passed 过滤。"
                        + "实际返回：" + aiReply);

        System.out.println("[ai-reply] ✅ 脏回复：pending + 详情页不可见");
    }

    // ==================================================================================
    //  ⭐ 幂等
    // ==================================================================================

    @Test
    @DisplayName("⭐ 同一帖子最多 1 条回复（uk_post 防刷屏）")
    void oneReplyPerPost() throws Exception {
        enableAi();
        when(aiReplyClient.generateReply(anyString(), any())).thenReturn("第一次生成的文案");

        String token = register();
        Long postId = createPost(token, "幂等", "anxious");
        await(() -> replyRow(postId) != null, "应生成回复");

        // ⭐ 再手动触发两次（模拟重复登记 / 并发）
        aiReplyService.generateAndSave(postId, POST_PREFIX + "幂等：内容", "anxious");
        aiReplyService.generateAndSave(postId, POST_PREFIX + "幂等：内容", "anxious");
        Thread.sleep(200);

        assertEquals(1, replyCount(postId),
                "⭐ uk_post 保证同一帖子最多 1 条 AI 回复（BR-054 防刷屏）—— "
                        + "重复触发必须被唯一键挡住并返回已有记录，而不是抛异常或刷出多条");

        System.out.println("[ai-reply] ✅ 幂等：3 次触发 → 1 条回复");
    }

    @Test
    @DisplayName("⭐ 日限额：达到上限后不再生成")
    void dailyLimitStopsGeneration() throws Exception {
        enableAi();
        aiProperties.setReplyDailyLimit(1);
        when(aiReplyClient.generateReply(anyString(), any())).thenReturn("限额内的文案");

        // ⭐ 先消耗掉限额：直接造一条今天的记录
        jdbcTemplate.update("INSERT INTO ai_reply (post_id, content, provider, is_ai_generated, "
                + "ai_disclosure_text, review_status) VALUES (999999001, '占位', 'deepseek', 1, "
                + "'本回复由 AI 生成', 'passed')");

        String token = register();
        Long postId = createPost(token, "限额", "sad");
        Thread.sleep(600);

        assertEquals(0, replyCount(postId),
                "⭐ 达到日限额后不该再生成 —— 这是防止额度被一夜刷光的最低成本手段");

        jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = 999999001");
        System.out.println("[ai-reply] ✅ 日限额：超限不生成");
    }
}
