package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AiReplyMapper;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UploadRecordMapper;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 帖子详情端到端验证 —— {@code GET /posts/{id}}（《接口文档.md》3.4.5）。
 *
 * <p><b>本类覆盖三块，每块都对应文档里一条明确要求</b>：
 * <ol>
 *   <li><b>⭐⭐ 已销毁返回 {@code 20002} 而非 404</b>（BR-062）——
 *       语义正确性：用户需要知道"内容是按预期消失了"，而不是"链接坏了"</li>
 *   <li><b>⭐⭐ AI 回复的标识字段不可为空</b>（FR-AI-005，法定义务）——
 *       这是本项目唯一涉及**法律义务**的接口字段</li>
 *   <li><b>⭐ {@code isAuthor} 与可见性矩阵</b> ——
 *       作者能看到自己的待审/屏蔽内容（含状态），别人看不到</li>
 * </ol>
 *
 * <p><b>⭐ 用专用隔离学校</b>（与 {@code FeedApiTest} 一致）：
 * 避免受演示数据干扰，也让清理逻辑简单可靠。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostDetailApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private AiReplyMapper aiReplyMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private UploadRecordMapper uploadRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000041";
    private static final String PHONE_B = "13990000042";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // ⭐⭐ 防御性保证：本类依赖"隔离学校处于启用状态"才能注册测试账号。
        //     而 SchoolAdminApiTest 会**停用其它学校**来测试
        //     "不允许停用最后一所学校"的规则 —— 它现在会恢复所有学校，
        //     但这里再加一道保险：**测试不应依赖别的测试类的清理是否正确**。
        //     实测教训：学校被停用后，本类所有用例都因"暂不支持该学校"失败，
        //     而失败原因与本类逻辑毫无关系（典型的测试间隐式耦合）。
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE school = ?", Long.class, SCHOOL);
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            cacheUtil.delete(CacheKeys.ratePost(u.getId()));
            cacheUtil.delete(CacheKeys.ratePostDay(u.getId()));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String register(String phone) throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(Map.of(
                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    private Long createPost(String token, String content) throws Exception {
        return createPost(token, content, null);
    }

    private Long createPost(String token, String content, List<String> images) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        if (images != null) {
            body.put("images", images);
        }
        JsonNode r = postJson2("/posts", token, body);
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private JsonNode postJson2(String path, String token, Map<String, Object> body) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    /** 取详情（token 可为 null = 游客） */
    private JsonNode detail(String token, Long postId) throws Exception {
        var req = get("/posts/" + postId);
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * 直接插一条指定状态的帖子（挂在 ownerToken 账号的身份下）。
     *
     * <p><b>⚠️ 调用前该账号必须已经发过至少一条帖</b> ——
     * 匿名身份是**发帖时才创建**的（`AuthService.createIdentityForNewPost`），
     * 全新注册的账号名下没有任何身份。
     * 本项目实测踩过这个坑：直接插库时报
     * {@code Column 'anonymous_identity_id' cannot be null}。
     * 因此这里显式断言，把"必须先发帖"这个前置条件写清楚，
     * 而不是让它以一条难以理解的 SQL 异常暴露出来。
     */
    private Long insertPostWithStatus(String ownerToken, String content, String status) throws Exception {
        Long uid = userIdOf(ownerToken);
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, uid);
        assertNotNull(identityId,
                "⭐ 该账号名下还没有匿名身份 —— 调用本方法前必须先发一条帖（发帖时才会创建身份）");
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, destroyed_at, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, ?, 'none', ?, 86400, ?, 0, 0, 0, 0)",
                SCHOOL, identityId, content, status,
                "destroyed".equals(status) ? java.sql.Timestamp.valueOf(java.time.LocalDateTime.now()) : null);
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ? AND content = ?", Long.class, SCHOOL, content);
    }

    /** 直接插一条 AI 回复（指定过审状态） */
    private Long insertAiReply(Long postId, String content, String reviewStatus) {
        AiReply r = new AiReply();
        r.setPostId(postId);
        r.setContent(content);
        r.setProvider("deepseek-flash");
        r.setIsAiGenerated(true);
        r.setAiDisclosureText("本回复由 AI 生成");
        r.setReviewStatus(reviewStatus);
        aiReplyMapper.insert(r);
        return r.getId();
    }

    // ==================================================================================
    //  ⭐⭐ 已销毁返回 20002 而非 404（BR-062）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 已销毁帖子返回 20002 且提示「内容已销毁」（不是 10004 / 404）")
    void destroyedPostReturns20002() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子将被 TTL 销毁");

        // 模拟 TTL 销毁（DestroyScanTask 是后续任务）
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW() WHERE id = ?", postId);

        JsonNode res = detail(token, postId);

        assertEquals(20002, res.path("code").asInt(),
                "⭐⭐ 已销毁必须返回 20002 而不是 10004 —— 这是刻意的（BR-062）："
                        + "404 会让用户以为'链接坏了/被删了'，而'内容已销毁'是产品的**预期行为**"
                        + "（用户自己设的 TTL）。给出正确的语义，用户才不会觉得平台在偷偷删东西。实际："
                        + res.path("code").asInt());
        assertEquals("内容已销毁", res.path("message").asText(),
                "⭐ 文案必须明确说「已销毁」而不是「不存在」，实际：" + res.path("message").asText());

        System.out.println("[detail] ✅ 已销毁 → 20002「" + res.path("message").asText() + "」");
    }

    @Test
    @DisplayName("⭐⭐ 已销毁对**作者本人**也返回 20002（作者也不能看已销毁内容）")
    void destroyedIsHiddenEvenFromAuthor() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "作者也不能看已销毁的");
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW() WHERE id = ?", postId);

        JsonNode res = detail(token, postId);
        assertEquals(20002, res.path("code").asInt(),
                "⭐⭐ 已销毁对作者也返回 20002 —— 与 blocked/pending 不同："
                        + "后两者是'暂时不可见'（作者需要知道状态），"
                        + "而销毁是**终局**（内容已按用户设定消失，不再有'我的内容'这回事）。实际："
                        + res.path("code").asInt());

        System.out.println("[detail] ✅ 已销毁对作者亦不可见 → 20002");
    }

    @Test
    @DisplayName("⭐⭐ 不存在的帖子 → 10004（与已销毁的 20002 区分开）")
    void nonexistentPostReturns10004() throws Exception {
        String token = register(PHONE_A);

        JsonNode res = detail(token, 999999999L);
        assertEquals(10004, res.path("code").asInt(),
                "⭐⭐ 从未存在的帖子应返回 10004 —— 与'已销毁'（20002）**刻意区分**："
                        + "前者是'链接错了'，后者是'内容按预期消失了'。"
                        + "若两者都返回同一个码，用户就分不清'我记错链接了'还是'内容到期了'。实际："
                        + res.path("code").asInt());

        System.out.println("[detail] ✅ 不存在 → 10004（与 20002 区分）");
    }

    @Test
    @DisplayName("⭐⭐ 已软删除 → 20002「内容已删除」")
    void softDeletedReturns20002() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条会被删除");

        mockMvc.perform(delete("/posts/" + postId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        JsonNode res = detail(token, postId);
        assertEquals(20002, res.path("code").asInt(),
                "已软删除应返回 20002，实际：" + res.path("code").asInt());
        assertEquals("内容已删除", res.path("message").asText(),
                "文案应说「已删除」（与「已销毁」区分），实际：" + res.path("message").asText());

        System.out.println("[detail] ✅ 已软删除 → 20002「" + res.path("message").asText() + "」");
    }

    // ==================================================================================
    //  ⭐⭐ AI 回复的标识字段（法定义务）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ AI 回复必带标识字段（isAiGenerated + aiDisclosureText 均非空）")
    void aiReplyCarriesMandatoryDisclosure() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "期末周好累，有点撑不住了");
        insertAiReply(postId, "看到你的分享了，期末确实很累，记得给自己留点休息时间。", "passed");

        JsonNode res = detail(token, postId);
        JsonNode aiReply = res.path("data").path("aiReply");

        assertFalse(aiReply.isMissingNode() || aiReply.isNull(),
                "⭐ 已过审的 AI 回复应内嵌返回");

        // ⭐⭐⭐ 这两个断言是本项目**唯一涉及法律义务**的字段
        assertTrue(aiReply.path("isAiGenerated").asBoolean(),
                "⭐⭐⭐ isAiGenerated 必须为 true —— 这是《互联网信息服务深度合成管理规定》"
                        + "第 17 条要求的显著标识，是**法定义务**，不是产品选择");
        assertFalse(aiReply.path("aiDisclosureText").asText("").isBlank(),
                "⭐⭐⭐ aiDisclosureText 必须非空 —— 前端要直接渲染这句文案。"
                        + "若为 null/空串，前端只能自己写死文案，那样"
                        + "**漏标只会在用户看到界面时才被发现**（而不是在接口层被测试发现）");
        assertEquals("本回复由 AI 生成", aiReply.path("aiDisclosureText").asText(),
                "标识文案应与库中一致");

        assertNotNull(aiReply.path("replyId").asLong(), "应返回回复 ID（供'有帮助吗'反馈用）");
        assertFalse(aiReply.path("content").asText("").isBlank(), "应返回回复正文");

        System.out.println("[detail] ✅ AI 回复标识齐全：isAiGenerated=true, "
                + "aiDisclosureText=\"" + aiReply.path("aiDisclosureText").asText() + "\"");
    }

    @Test
    @DisplayName("⭐⭐ 未过审（pending）的 AI 回复**绝不返回**")
    void pendingAiReplyIsNotReturned() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子有一条待审的 AI 回复");
        insertAiReply(postId, "这条 AI 回复还没过审，不该被看到", "pending");

        JsonNode res = detail(token, postId);
        JsonNode aiReply = res.path("data").path("aiReply");

        assertTrue(aiReply.isMissingNode() || aiReply.isNull(),
                "⭐⭐ 未过审的 AI 回复**绝不能返回** —— 与用户的帖子一样，"
                        + "AI 生成的内容本身也须过审。若不过滤，意味着"
                        + "**AI 可能在没有任何人工确认的情况下把内容公开发布**。实际："
                        + aiReply);

        System.out.println("[detail] ✅ 待审 AI 回复未返回（aiReply 为 null）");
    }

    @Test
    @DisplayName("⭐⭐ 被拒绝（rejected）的 AI 回复也不返回")
    void rejectedAiReplyIsNotReturned() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子的 AI 回复被拒了");
        insertAiReply(postId, "这条被审核拒绝了", "rejected");

        JsonNode res = detail(token, postId);
        assertTrue(res.path("data").path("aiReply").isMissingNode()
                        || res.path("data").path("aiReply").isNull(),
                "被拒绝的 AI 回复同样不该返回");

        System.out.println("[detail] ✅ 被拒 AI 回复未返回");
    }

    @Test
    @DisplayName("⭐ 没有 AI 回复时 aiReply 为 null（不是空对象）")
    void noAiReplyIsNull() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子没有 AI 回复");

        JsonNode aiReply = detail(token, postId).path("data").path("aiReply");
        assertTrue(aiReply.isNull() || aiReply.isMissingNode(),
                "⭐ 无 AI 回复时应为 null —— 前端据此决定不渲染那一块。"
                        + "返回空对象会让前端需要额外判断'对象存在但字段都空'。实际：" + aiReply);

        System.out.println("[detail] ✅ 无 AI 回复 → aiReply 为 null");
    }

    @Test
    @DisplayName("⭐⭐ 兜底：库里标识文案为空串时也要返回标准文案（绝不漏标）")
    void blankDisclosureTextIsBackfilled() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "测试标识文案兜底");
        Long replyId = insertAiReply(postId, "回复内容", "passed");
        // 直接把库里的标识文案改成空串（模拟历史数据/异常写入）
        jdbcTemplate.update("UPDATE ai_reply SET ai_disclosure_text = '' WHERE id = ?", replyId);

        JsonNode aiReply = detail(token, postId).path("data").path("aiReply");
        assertFalse(aiReply.path("aiDisclosureText").asText("").isBlank(),
                "⭐⭐ 即使库里标识文案为空，接口也必须兜底返回标准文案 —— "
                        + "**宁可文案重复，也不能漏标**（法定义务）。实际："
                        + aiReply.path("aiDisclosureText"));
        assertEquals("本回复由 AI 生成", aiReply.path("aiDisclosureText").asText(),
                "应兜底为标准文案");

        System.out.println("[detail] ✅ 标识文案为空时已兜底：「" + aiReply.path("aiDisclosureText").asText() + "」");
    }

    @Test
    @DisplayName("⭐⭐ AI 回复出参不含 provider / reviewStatus（运维与审核内部信息）")
    void aiReplyDoesNotExposeInternalFields() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "检查 AI 回复出参字段");
        insertAiReply(postId, "回复内容", "passed");

        JsonNode aiReply = detail(token, postId).path("data").path("aiReply");
        List<String> fields = new ArrayList<>();
        aiReply.fieldNames().forEachRemaining(fields::add);

        assertFalse(fields.contains("provider"),
                "⭐ 不应返回 provider（服务商与版本）—— 它是**运维信息**，"
                        + "暴露'我们用的是哪家 AI'对用户没有价值，却给攻击者提供了线索。实际：" + fields);
        assertFalse(fields.contains("reviewStatus"),
                "⭐ 不应返回 reviewStatus —— 它是**审核内部状态**，"
                        + "而且未过审的回复根本不会出现在这个 DTO 里。实际：" + fields);
        assertFalse(fields.contains("postId"),
                "⭐ 不应返回 postId —— 它内嵌在帖子详情里，外层已提供，重复只是冗余。实际：" + fields);

        System.out.println("[detail] ✅ AI 回复出参字段精简：" + fields);
    }

    // ==================================================================================
    //  ⭐ isAuthor 与可见性矩阵
    // ==================================================================================

    @Test
    @DisplayName("⭐ isAuthor：作者看到 true，他人与游客看到 false")
    void isAuthorReflectsViewer() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "A 发的帖子");

        assertTrue(detail(tokenA, postId).path("data").path("isAuthor").asBoolean(),
                "⭐ 作者本人访问应返回 isAuthor=true（前端据此显示编辑/删除入口）");
        assertFalse(detail(tokenB, postId).path("data").path("isAuthor").asBoolean(),
                "⭐ 他人访问应返回 isAuthor=false");
        assertFalse(detail(null, postId).path("data").path("isAuthor").asBoolean(),
                "⭐ 游客访问应返回 isAuthor=false");

        System.out.println("[detail] ✅ isAuthor：作者 true / 他人 false / 游客 false");
    }

    @Test
    @DisplayName("⭐⭐ 作者能看到自己的 pending（待审），他人看不到")
    void authorSeesOwnPendingContent() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        // intercept 级内容 → pending
        Long postId = createPost(tokenA, "你这个人真是个废物");
        assertEquals(PostStatus.PENDING.getCode(), postMapper.selectById(postId).getStatus(),
                "该帖应处于待审");

        // 作者：能看到 + 拿到 status
        JsonNode mine = detail(tokenA, postId);
        assertEquals(0, mine.path("code").asInt(),
                "⭐⭐ 作者应能看到自己的待审内容 —— 这是**刻意的**："
                        + "'已屏蔽的帖子作者仍可见'是文档明确要求（3.4.5 设计思路），"
                        + "**不返回 404 是必要的：用户需要知道'我的东西去哪了、为什么'**。实际："
                        + mine.path("code").asInt());
        assertEquals(PostStatus.PENDING.getCode(), mine.path("data").path("status").asText(),
                "⭐ 必须返回 status 字段，前端据此展示'内容审核中'");
        assertTrue(mine.path("data").path("isAuthor").asBoolean(), "作者本人 isAuthor 应为 true");

        // 他人：看不到
        JsonNode others = detail(tokenB, postId);
        assertEquals(20002, others.path("code").asInt(),
                "⭐⭐ 他人看不到待审内容。⚠️ 注意返回的是 20002（内容不可见）"
                        + "而**不是 10003（无权限）** —— 返回'无权限'等于承认'这条内容存在'，"
                        + "而待审内容的存在本身就不该被外人知道。实际：" + others.path("code").asInt());

        System.out.println("[detail] ✅ pending：作者可见（含 status）/ 他人 20002");
    }

    @Test
    @DisplayName("⭐⭐ 作者能看到自己的 blocked（已屏蔽），他人看不到")
    void authorSeesOwnBlockedContent() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        // ⚠️ 先发一条帖：匿名身份是发帖时才创建的，之后才能直接插库造状态
        createPost(tokenA, "占位帖（用于创建匿名身份）");
        Long postId = insertPostWithStatus(tokenA, "这条被屏蔽了", "blocked");

        JsonNode mine = detail(tokenA, postId);
        assertEquals(0, mine.path("code").asInt(),
                "⭐⭐ 作者应能看到自己的 blocked 内容 —— 文档明确要求（3.4.5 设计思路）："
                        + "'已屏蔽的帖子作者仍可见……用户需要知道我的东西去哪了、为什么'。实际："
                        + mine.path("code").asInt());
        assertEquals(PostStatus.BLOCKED.getCode(), mine.path("data").path("status").asText(),
                "⭐ 必须返回 status，前端展示'该内容因 XX 已被限制展示'");
        assertFalse(mine.path("data").path("content").asText("").isBlank(),
                "作者应能看到正文（否则无法知道是哪条内容被限制了）");

        JsonNode others = detail(tokenB, postId);
        assertEquals(20002, others.path("code").asInt(),
                "他人看不到已屏蔽内容，实际：" + others.path("code").asInt());

        System.out.println("[detail] ✅ blocked：作者可见（含 status + 正文）/ 他人 20002");
    }

    @Test
    @DisplayName("⭐⭐ self_only（仅自己可见）：作者可见，他人与游客不可见")
    void selfOnlyVisibility() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        // ⚠️ 先发一条帖：匿名身份是发帖时才创建的
        createPost(tokenA, "占位帖（用于创建匿名身份）");
        Long postId = insertPostWithStatus(tokenA, "仅自己可见的内容", "self_only");

        assertEquals(0, detail(tokenA, postId).path("code").asInt(),
                "作者应能看到自己的 self_only 内容");
        assertEquals(PostStatus.SELF_ONLY.getCode(),
                detail(tokenA, postId).path("data").path("status").asText(),
                "应返回 self_only 状态");

        assertEquals(20002, detail(tokenB, postId).path("code").asInt(),
                "⭐⭐ 他人看不到 self_only");
        assertEquals(20002, detail(null, postId).path("code").asInt(),
                "⭐⭐⭐ 游客看不到 self_only —— "
                        + "没有'自己'就不成立。若漏掉，游客能看到别人的私密内容，"
                        + "这是最严重的一类泄露。");

        System.out.println("[detail] ✅ self_only：作者可见 / 他人与游客 20002");
    }

    @Test
    @DisplayName("⭐ published：所有人可见（游客也能看）")
    void publishedVisibleToAll() throws Exception {
        String tokenA = register(PHONE_A);
        Long postId = createPost(tokenA, "公开内容");

        assertEquals(0, detail(null, postId).path("code").asInt(), "游客应能看到公开内容");
        assertEquals(0, detail(tokenA, postId).path("code").asInt(), "作者应能看到");

        System.out.println("[detail] ✅ published：游客与作者均可见");
    }

    // ==================================================================================
    //  ⭐ 详情内容与互动状态
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 详情出参字段齐全，且不含任何身份标识")
    void responseFieldsAreCompleteAndSafe() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        String url = fakeUploadRecord(uid, "/uploads/2026/10/detail001.jpg");
        Long postId = createPost(token, "带图的详情内容", List.of(url));

        JsonNode data = detail(token, postId).path("data");

        for (String field : List.of("postId", "displayName", "avatarSeed", "content", "images",
                "emotionTag", "status", "likeCount", "commentCount", "favoriteCount",
                "liked", "favorited", "isAuthor", "createdAt")) {
            assertTrue(data.has(field),
                    "⭐ 详情应含字段 " + field + "，实际：" + fieldNames(data));
        }
        assertEquals(1, data.path("images").size(), "应带 1 张图");
        assertEquals(url, data.path("images").get(0).asText(), "图片 URL 应正确");
        assertNotNull(data.path("displayName").asText(null), "应返回匿名昵称");
        assertNotNull(data.path("avatarSeed").asText(null), "应返回头像种子");

        // ⭐⭐⭐ 安全：绝不能出现身份字段
        for (String forbidden : List.of("userId", "anonymousIdentityId", "phone", "ip")) {
            assertFalse(data.has(forbidden),
                    "⭐⭐⭐ 详情出参绝不能含 " + forbidden + " —— "
                            + "anonymousIdentityId 尤其危险：它是稳定主键，"
                            + "可按它把同一身份的内容串起来。实际：" + fieldNames(data));
        }

        System.out.println("[detail] ✅ 出参字段齐全且无身份标识（" + fieldNames(data).size() + " 个字段）");
    }

    @Test
    @DisplayName("⭐ liked / favorited 反映真实状态；游客恒 false")
    void likedAndFavoritedReflectReality() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "互动状态测试");

        assertFalse(detail(token, postId).path("data").path("liked").asBoolean(),
                "未点赞时应为 false");

        insertLikeRecord(uid, postId, "like");
        insertLikeRecord(uid, postId, "favorite");

        JsonNode mine = detail(token, postId).path("data");
        assertTrue(mine.path("liked").asBoolean(), "已点赞应为 true");
        assertTrue(mine.path("favorited").asBoolean(), "已收藏应为 true");

        JsonNode guest = detail(null, postId).path("data");
        assertFalse(guest.path("liked").asBoolean(),
                "⭐ 游客的 liked 必须恒为 false —— 返回 true 意味着"
                        + "把'某个用户的点赞状态'泄露给了匿名访问者");
        assertFalse(guest.path("favorited").asBoolean(), "游客的 favorited 同理");

        System.out.println("[detail] ✅ liked/favorited 正确（登录反映真实 / 游客恒 false）");
    }

    @Test
    @DisplayName("⭐ destroyAt 正确返回（TTL 体验补偿：用户要知道什么时候消失）")
    void destroyAtIsReturned() throws Exception {
        String token = register(PHONE_A);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", "一小时后消失");
        body.put("ttl", 3600);
        Long postId = postJson2("/posts", token, body).path("data").path("postId").asLong();
        assertNotNull(detail(token, postId).path("data").path("destroyAt").asText(null),
                "⭐ 有限 TTL 的帖子应返回 destroyAt —— 用户应当明确知道"
                        + "'这条内容什么时候会消失'，这是 TTL 机制的体验补偿");

        Map<String, Object> forever = new LinkedHashMap<>();
        forever.put("content", "永久保留");
        forever.put("ttl", 0);
        Long foreverId = postJson2("/posts", token, forever).path("data").path("postId").asLong();
        JsonNode foreverDestroyAt = detail(token, foreverId).path("data").path("destroyAt");
        // ⚠️ Jackson 默认不序列化 null 字段（NON_NULL），因此"没有这个字段"与
        //    "字段为 null"都要接受 —— 只断言 isNull() 会误判为失败。
        assertTrue(foreverDestroyAt.isNull() || foreverDestroyAt.isMissingNode(),
                "永久帖子的 destroyAt 应为 null（或字段不出现），实际：" + foreverDestroyAt);

        System.out.println("[detail] ✅ destroyAt：有限 TTL 有值 / 永久为 null");
    }

    private List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private void insertLikeRecord(Long userId, Long postId, String type) {
        LikeRecord r = new LikeRecord();
        r.setUserId(userId);
        r.setTargetType("post");
        r.setTargetId(postId);
        r.setType(type);
        likeRecordMapper.insert(r);
    }

    private String fakeUploadRecord(Long userId, String url) {
        UploadRecord r = new UploadRecord();
        r.setUserId(userId);
        r.setUrl(url);
        r.setThumbUrl(url.replace(".jpg", "_thumb.jpg"));
        r.setSizeBytes(777L);
        r.setMimeType("image/jpeg");
        r.setExifStripped(1);
        r.setReferenced(0);
        uploadRecordMapper.insert(r);
        return url;
    }
}
