package com.campus.treehole.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.ai.impl.DeepSeekChatApi;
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
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐⭐ AI 服务降级的验证 —— 《开发流程文档.md》阶段五任务 4（也是任务 17 点名的 `AiDegradeTest`）。
 *
 * <hr>
 *
 * <h2>为什么要单独一个测试类，而且它比 AI 功能本身更重要</h2>
 *
 * <p>文档原文：<b>「答辩前必须验证：关闭 AI 后系统完全正常。现场很可能断网或额度耗尽，
 * 这是本项目稳定性的核心保障，也是『AI 是增强而非依赖』这一设计思想的证明。」</b>
 *
 * <p>因此本类逐行验证 5.7 的**降级矩阵**：
 *
 * <table border="1">
 *   <caption>降级矩阵（本类覆盖全部四行）</caption>
 *   <tr><th>场景</th><th>系统行为</th><th>对应用例</th></tr>
 *   <tr><td>AI 识别超时</td><td>记录日志，返回"未知"，<b>内容状态不变</b></td>
 *       <td>{@link #timeoutDegradesWithoutChangingContentStatus()}</td></tr>
 *   <tr><td>AI 识别失败 / 无额度</td><td>降级为纯敏感词结果</td>
 *       <td>{@link #garbageResponseDegradesGracefully()}</td></tr>
 *   <tr><td>AI 暖心回复超时 / 失败</td><td>使用兜底模板</td>
 *       <td>{@link #replyTimeoutUsesFallbackTemplate()}</td></tr>
 *   <tr><td>AI 全局开关关闭</td><td>完全不调用 AI</td>
 *       <td>{@link #disabledAiKeepsEveryCoreFeatureWorking()}</td></tr>
 * </table>
 *
 * <p><b>⭐ 本类的 mock 位置很关键</b>：只 mock 最底层的 {@link DeepSeekChatApi}（唯一 HTTP 出口），
 * 上层的 {@code HttpContentAuditClient} / {@code HttpAiReplyClient} 都是<b>真实实现</b>参与运行 ——
 * 这样测的是"真实降级链路"，而不是"我 mock 掉了整个客户端所以当然没事"。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiDegradeTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AiProperties aiProperties;
    @Autowired private ContentAuditClient contentAuditClient;
    @Autowired private AiReplyClient aiReplyClient;

    /** ⭐ 只 mock 最底层 HTTP 出口，上层客户端用真实实现 */
    @MockBean private DeepSeekChatApi deepSeekChatApi;

    private static final String P = "139";
    private static final String PHONE = "13990000181";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "降级测试帖-";

    private boolean origAudit;
    private boolean origReply;
    private String origKey;

    @BeforeEach
    void remember() {
        origAudit = aiProperties.isAuditEnabled();
        origReply = aiProperties.isReplyEnabled();
        origKey = aiProperties.getApiKey();
    }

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
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));

        aiProperties.setAuditEnabled(origAudit);
        aiProperties.setReplyEnabled(origReply);
        aiProperties.setApiKey(origKey);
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

    private JsonNode createPost(String token, String suffix, String emotionTag) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("content", POST_PREFIX + suffix + "：这是一段用于降级测试的内容");
        if (emotionTag != null) {
            body.put("emotionTag", emotionTag);
        }
        return parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    // ==================================================================================
    //  ① 全局关闭：所有核心功能正常
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ AI 全局关闭：发帖 / 详情 / 评论 / 点赞 / 审核队列 全部正常")
    void disabledAiKeepsEveryCoreFeatureWorking() throws Exception {
        // ---- AI 完全关闭（生产默认状态）----
        aiProperties.setAuditEnabled(false);
        aiProperties.setReplyEnabled(false);
        aiProperties.setApiKey("");

        String token = register();

        // ① 发帖
        JsonNode created = createPost(token, "核心功能", "anxious");
        assertEquals(0, created.path("code").asInt(), "AI 关闭时发帖必须成功");
        Long postId = created.path("data").path("postId").asLong();
        assertTrue(postId > 0, "应返回 postId");
        assertEquals("published", created.path("data").path("status").asText(),
                "⭐ AI 关闭**不该影响内容状态** —— "
                        + "状态由敏感词检测决定。若状态变成 pending，就说明 AI 缺失把内容拦了，"
                        + "而这正是「AI 是增强不是依赖」的反面");

        // ② 详情
        JsonNode detail = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, detail.path("code").asInt(), "详情必须正常");
        assertTrue(detail.path("data").path("content").asText().contains(POST_PREFIX),
                "详情应返回正文");

        // ③ 评论
        JsonNode comment = parse(mockMvc.perform(post("/posts/" + postId + "/comments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", "我也一样，加油"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, comment.path("code").asInt(), "评论必须正常：" + comment);

        // ④ 点赞
        JsonNode like = parse(mockMvc.perform(post("/posts/" + postId + "/like")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, like.path("code").asInt(), "点赞必须正常：" + like);

        // ⑤ 评论列表
        JsonNode comments = parse(mockMvc.perform(get("/posts/" + postId + "/comments")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, comments.path("code").asInt(), "评论列表必须正常");

        // ⑥ 一次 AI 调用都不该发生
        verify(deepSeekChatApi, never()).chat(anyString(), anyInt(), anyDouble(), anyInt(), anyBoolean());

        System.out.println("[degrade] ✅ AI 关闭：发帖/详情/评论/点赞/评论列表全部正常，零 AI 调用");
    }

    @Test
    @DisplayName("⭐⭐ AI 关闭时敏感词拦截照常生效（主防线与 AI 无关）")
    void wordFilterStillWorksWithoutAi() throws Exception {
        aiProperties.setAuditEnabled(false);
        aiProperties.setReplyEnabled(false);
        aiProperties.setApiKey("");

        String token = register();
        // 种子词「废物」是 intercept 档：应进入待审，与 AI 是否可用**无关**
        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + "敏感词：你这个废物"))))
                .andExpect(status().isOk()).andReturn());

        assertEquals(0, created.path("code").asInt(), "发帖本身应成功");
        assertEquals("pending", created.path("data").path("status").asText(),
                "⭐⭐ 「拦截」是**敏感词引擎**的职责，与 AI 无关 —— "
                        + "AI 关闭时它必须照常工作，否则关掉 AI 就等于关掉审核（灾难）");
        assertTrue(created.path("data").path("needsAudit").asBoolean(),
                "⭐ 应标记需要审核");

        Long postId = created.path("data").path("postId").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM audit_task WHERE target_type='post' "
                        + "AND target_id = ? AND source='word'", postId),
                "⭐ 词库来源的审核任务必须照常创建");

        System.out.println("[degrade] ✅ AI 关闭：敏感词拦截与审核任务照常工作");
    }

    // ==================================================================================
    //  ② 识别超时 / 失败：降级为纯敏感词结果，内容状态不变
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 识别超时（chat 返回 null）：内容状态不变，不发帖失败、不写假标签")
    void timeoutDegradesWithoutChangingContentStatus() throws Exception {
        aiProperties.setAuditEnabled(true);
        aiProperties.setApiKey("test-key");
        // ⭐ 底层返回 null —— 真实链路里这就是"读超时 5s / 4xx / 429 / 断网"的统一表现
        when(deepSeekChatApi.chat(anyString(), anyInt(), anyDouble(), anyInt(), anyBoolean()))
                .thenReturn(null);

        String token = register();
        JsonNode created = createPost(token, "超时", null);
        Long postId = created.path("data").path("postId").asLong();

        assertEquals("published", created.path("data").path("status").asText(),
                "⭐⭐⭐ **内容状态不变** —— AI 超时时帖子仍是 published。"
                        + "若因为 AI 不可用就把它置为 pending，那 AI 挂掉会让**所有人发的内容都进不了信息流**");

        // 给异步链路一点时间跑完
        Thread.sleep(400);

        assertEquals(0, count("SELECT COUNT(*) FROM ai_label WHERE target_type='post' AND target_id = ?", postId),
                "⭐⭐ 降级时**不写 ai_label** —— 写一条 riskScore=0 的记录等于伪造"
                        + "「AI 认为这条内容安全」的结论");
        assertEquals(0, count("SELECT COUNT(*) FROM audit_task WHERE target_type='post' "
                + "AND target_id = ? AND source='ai'", postId), "降级时不该建 AI 审核任务");

        // ⭐ 帖子对他人仍然可见（信息流里能搜到）
        // ⚠️ 信息流的 size 上限是 20（管理端才是 100）—— 传 50 会返回 10001，data 为 null
        JsonNode feed = parse(mockMvc.perform(get("/posts").param("size", "20")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        boolean found = false;
        for (JsonNode item : feed.path("data").path("list")) {
            if (item.path("postId").asLong() == postId) {
                found = true;
                break;
            }
        }
        assertTrue(found, "⭐⭐ 降级后帖子必须**照常出现在信息流** —— 这才是「无感知」的含义");

        System.out.println("[degrade] ✅ 识别超时：状态 published、无假标签、信息流可见");
    }

    @Test
    @DisplayName("⭐⭐ 识别返回脏数据（非 JSON）：解析失败 → 降级，不抛异常")
    void garbageResponseDegradesGracefully() throws Exception {
        aiProperties.setAuditEnabled(true);
        aiProperties.setApiKey("test-key");
        // ⭐ 真实链路里这对应"模型没按 JSON 输出"（JSON 模式也可能被截断/被包了前缀）
        when(deepSeekChatApi.chat(anyString(), anyInt(), anyDouble(), anyInt(), anyBoolean()))
                .thenReturn("抱歉，我无法判断这段内容的风险。");

        // 直接调客户端，确认它把脏数据降级成 null（而不是抛异常或返回乱码结果）
        AiAuditResult result = contentAuditClient.audit("随便一段文本");
        assertNull(result,
                "⭐⭐ 解析失败必须降级为 null —— 若这里抛异常，异步线程会打一条错误栈；"
                        + "若返回一个默认值（如 riskScore=0），则是**伪造 AI 结论**");

        String token = register();
        JsonNode created = createPost(token, "脏数据", null);
        assertEquals(0, created.path("code").asInt(), "发帖不受影响");
        Thread.sleep(300);
        Long postId = created.path("data").path("postId").asLong();
        assertEquals(0, count("SELECT COUNT(*) FROM ai_label WHERE target_type='post' AND target_id = ?", postId),
                "⭐ 解析失败时不该写任何 ai_label");

        System.out.println("[degrade] ✅ 脏数据：客户端返回 null，发帖正常，无标签");
    }

    @Test
    @DisplayName("⭐⭐ 回复超时：使用兜底模板（页面不空白）")
    void replyTimeoutUsesFallbackTemplate() throws Exception {
        aiProperties.setReplyEnabled(true);
        aiProperties.setAuditEnabled(false);
        aiProperties.setApiKey("test-key");
        when(deepSeekChatApi.chat(anyString(), anyInt(), anyDouble(), anyInt(), anyBoolean()))
                .thenReturn(null);

        // ⭐ 直接调真实客户端链路：HttpAiReplyClient → DeepSeekChatApi(返回 null)
        String generated = aiReplyClient.generateReply("最近好累", "sad");
        assertNull(generated, "底层失败时客户端返回 null（兜底由上层 AiReplyGenerator 负责）");

        // ⭐ 再走业务链路，确认真的用了兜底模板
        String token = register();
        Long postId = createPost(token, "回复超时", "sad").path("data").path("postId").asLong();

        long deadline = System.currentTimeMillis() + 3000;
        Integer n = 0;
        while (System.currentTimeMillis() < deadline) {
            n = count("SELECT COUNT(*) FROM ai_reply WHERE post_id = ?", postId);
            if (n != null && n > 0) {
                break;
            }
            Thread.sleep(30);
        }
        assertEquals(1, n, "⭐⭐ 回复失败时必须落一条兜底回复 —— 文档明确要求「保证页面不空白」");

        String content = jdbcTemplate.queryForObject(
                "SELECT content FROM ai_reply WHERE post_id = ?", String.class, postId);
        assertNotNull(content);
        assertTrue(content.length() > 10, "兜底文案应是一句完整的话，实际：" + content);
        String status = jdbcTemplate.queryForObject(
                "SELECT review_status FROM ai_reply WHERE post_id = ?", String.class, postId);
        assertEquals("passed", status, "兜底模板是预置文案，应直接可用");

        System.out.println("[degrade] ✅ 回复超时：兜底模板生效 →「" + content.substring(0, 12) + "…」");
    }

    // ==================================================================================
    //  ③ 无 key：一次 HTTP 都不发
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 开关打开但无 key：一次 HTTP 都不发（部署常见状态）")
    void noApiKeyNeverTouchesHttp() throws Exception {
        aiProperties.setAuditEnabled(true);
        aiProperties.setReplyEnabled(true);
        aiProperties.setApiKey("");

        String token = register();
        createPost(token, "无key", "anxious");
        Thread.sleep(400);

        verify(deepSeekChatApi, never()).chat(anyString(), anyInt(), anyDouble(), anyInt(), anyBoolean());

        System.out.println("[degrade] ✅ 无 key：零 HTTP 调用");
    }

    // ==================================================================================
    //  ④ 降级是"静默"的：用户侧完全无感知
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 降级对用户完全无感知：响应码为 0，不含任何 AI 相关错误")
    void degradeIsInvisibleToUsers() throws Exception {
        aiProperties.setAuditEnabled(true);
        aiProperties.setReplyEnabled(true);
        aiProperties.setApiKey("test-key");
        when(deepSeekChatApi.chat(anyString(), anyInt(), anyDouble(), anyInt(), anyBoolean()))
                .thenThrow(new RuntimeException("模拟 AI 服务 500"));

        String token = register();
        JsonNode created = createPost(token, "无感知", "sad");

        assertEquals(0, created.path("code").asInt(),
                "⭐⭐⭐ 用户侧响应码必须是 0（成功）—— "
                        + "降级是**设计的一部分**，不该以任何形式暴露给用户。"
                        + "若这里返回 500 或某个错误码，那 AI 就成了「会拖垮主链路的依赖」");
        assertNotNull(created.path("data").path("postId").asText(null), "应正常返回 postId");
        assertEquals("published", created.path("data").path("status").asText());

        // ⭐ 响应体里不该出现任何 AI 相关字段/错误提示
        String raw = created.toString();
        assertTrue(!raw.contains("AI") && !raw.contains("ai"),
                "⭐⭐ 响应体不该含 AI 相关字段 —— 用户不需要知道「后台 AI 挂了」。实际：" + raw);

        System.out.println("[degrade] ✅ 降级对用户无感知：code=0，响应无 AI 痕迹");
    }
}
