package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.AuditTaskMapper;
import com.campus.treehole.mapper.PostImageMapper;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 发布树洞端到端验证 —— {@code POST /posts}（《接口文档.md》3.4.1）。
 *
 * <p><b>本类的重点是"四档检测结果的语义"</b>（BR-010 / BR-016）——
 * 这是本项目内容治理的核心约定，且其中一条<b>反直觉</b>：
 *
 * <table border="1">
 *   <caption>四档结果</caption>
 *   <tr><th>动作</th><th>code</th><th>状态</th><th>是否落库</th></tr>
 *   <tr><td>{@code log}</td><td>0</td><td>published</td><td>是</td></tr>
 *   <tr><td>{@code replace}</td><td>0</td><td>published</td><td>是（正文已打码）</td></tr>
 *   <tr><td>{@code intercept}</td><td><b>0</b></td><td><b>pending</b></td><td>是（+审核任务）</td></tr>
 *   <tr><td>{@code reject}</td><td>10001</td><td>—</td><td><b>否</b></td></tr>
 * </table>
 *
 * <p><b>⭐ 为什么要专门测"数据库里有没有落库"</b>：
 * {@code reject} 档要求<b>不落库</b>。若实现成"先落库再拒绝"，
 * 接口返回是对的、用户看到的也是对的，<b>但数据库里已经留下了一条违规内容</b>——
 * 它不进任何列表（状态不对），却真实存在于库中。
 * 这类问题只有查库才能发现。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private PostImageMapper postImageMapper;
    @Autowired private AuditTaskMapper auditTaskMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private UploadRecordMapper uploadRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE = "13990000001";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    /** 本类建出来的测试账号 ID（清理用） */
    private Long testUserId;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // 清测试账号产生的帖子、身份、图片、审核任务、上传记录
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            List<Post> posts = postMapper.selectList(new LambdaQueryWrapper<Post>()
                    .inSql(Post::getAnonymousIdentityId,
                            "SELECT id FROM anonymous_identity WHERE user_id = " + u.getId()));
            for (Post p : posts) {
                jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", p.getId());
                jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", p.getId());
                jdbcTemplate.update("DELETE FROM post WHERE id = ?", p.getId());
            }
            List<AnonymousIdentity> ids = identityMapper.selectList(
                    new LambdaQueryWrapper<AnonymousIdentity>().eq(AnonymousIdentity::getUserId, u.getId()));
            for (AnonymousIdentity ai : ids) {
                jdbcTemplate.update("DELETE FROM anonymous_identity WHERE id = ?", ai.getId());
            }
            // 上传记录：本测试可能造了假的记录
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            // 限流计数（本测试会故意打满）
            cacheUtil.delete(CacheKeys.ratePost(u.getId()));
            cacheUtil.delete(CacheKeys.ratePostDay(u.getId()));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        testUserId = null;
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String newToken() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(Map.of(
                "phone", PHONE, "password", PASSWORD, "school", SCHOOL, "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        testUserId = r.path("data").path("userId").asLong();
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    /** 发帖（可指定 ttl / 图片 / 情绪标签） */
    private JsonNode createPost(String token, String content, Integer ttl,
                                List<String> images, String emotionTag) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        if (ttl != null) body.put("ttl", ttl);
        if (images != null) body.put("images", images);
        if (emotionTag != null) body.put("emotionTag", emotionTag);
        return parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode createPost(String token, String content) throws Exception {
        return createPost(token, content, null, null, null);
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 造一条"当前用户已上传"的图片记录（模拟上传接口写过 upload_record） */
    private String fakeUploadRecord(Long userId, String url) {
        UploadRecord r = new UploadRecord();
        r.setUserId(userId);
        r.setUrl(url);
        r.setThumbUrl(url.replace(".jpg", "_thumb.jpg"));
        r.setSizeBytes(12345L);
        r.setMimeType("image/jpeg");
        r.setExifStripped(1);
        r.setReferenced(0);
        uploadRecordMapper.insert(r);
        return url;
    }

    /** 查某个帖子在库中的真实状态 */
    private Post dbPost(Long postId) {
        return postMapper.selectById(postId);
    }

    // ==================================================================================
    //  ⭐⭐ 四档检测结果语义（本类核心）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 四档之一 log：正常发布，code=0 且 status=published")
    void levelLogPublished() throws Exception {
        String token = newToken();

        // 「傻子」是 log 档（仅记录，不干预）
        JsonNode res = createPost(token, "我今天被骂了傻子，心情有点差");

        assertEquals(0, res.path("code").asInt(), "log 档应正常发布：" + res);
        assertEquals(PostStatus.PUBLISHED.getCode(), res.path("data").path("status").asText(),
                "log 档状态应为 published");
        assertFalse(res.path("data").path("needsAudit").asBoolean(), "log 档不应转待审");

        Post post = dbPost(res.path("data").path("postId").asLong());
        assertNotNull(post, "应已落库");
        assertEquals(PostStatus.PUBLISHED.getCode(), post.getStatus());
        // ⭐ log 档不改写正文
        assertEquals("我今天被骂了傻子，心情有点差", post.getContent(),
                "log 档不应改写正文");

        System.out.println("[post] ✅ log 档：published，正文未被改写");
    }

    @Test
    @DisplayName("⭐⭐ 四档之二 replace：发布成功但正文命中处已替换为 *")
    void levelReplaceScrubsText() throws Exception {
        String token = newToken();

        // 「加微信」是 replace 档
        JsonNode res = createPost(token, "有问题可以加微信联系我哦");

        assertEquals(0, res.path("code").asInt(), "replace 档应发布成功：" + res);
        assertEquals(PostStatus.PUBLISHED.getCode(), res.path("data").path("status").asText());

        Post post = dbPost(res.path("data").path("postId").asLong());
        assertNotNull(post);
        assertFalse(post.getContent().contains("加微信"),
                "⭐ replace 档的命中处必须已替换 —— 若库里仍是原文，说明"
                        + "实现用了 request.getContent() 而不是检测处置后的文本。实际：" + post.getContent());
        assertTrue(post.getContent().contains("****") || post.getContent().contains("***"),
                "命中处应被替换为等长 *，实际：" + post.getContent());
        // 其余文字保持完整（不能把整段都打码）
        assertTrue(post.getContent().contains("有问题可以"),
                "未命中的部分应保持原样，实际：" + post.getContent());

        System.out.println("[post] ✅ replace 档：正文已打码 →「" + post.getContent() + "」");
    }

    @Test
    @DisplayName("⭐⭐ 四档之三 intercept：**返回 code=0** 但 status=pending + 建审核任务")
    void levelInterceptPendingWithAuditTask() throws Exception {
        String token = newToken();

        // 「废物」是 intercept 档
        JsonNode res = createPost(token, "你这个人真是个废物");

        // ⭐⭐ 最关键的一条：intercept 必须返回成功码
        assertEquals(0, res.path("code").asInt(),
                "⭐⭐ intercept 档**必须返回 code=0**（受理成功、等待审核），"
                        + "而不是错误码 —— 否则用户会以为发帖失败而反复重试，"
                        + "产生大量重复待审内容。实际：" + res.path("code").asInt());

        JsonNode data = res.path("data");
        assertEquals(PostStatus.PENDING.getCode(), data.path("status").asText(),
                "intercept 档状态应为 pending");
        assertTrue(data.path("needsAudit").asBoolean(), "needsAudit 应为 true");
        assertNotNull(data.path("postId").asLong(), "帖子应已落库（待审也需要 ID 供审核员查看）");

        // 库中确实以待审状态存在
        Post post = dbPost(data.path("postId").asLong());
        assertNotNull(post, "intercept 档的帖子**应该落库**（与 reject 不同）");
        assertEquals(PostStatus.PENDING.getCode(), post.getStatus());

        // ⭐ intercept 档不改写正文 —— 审核员需要看原文才能判断
        assertTrue(post.getContent().contains("废物"),
                "⭐ intercept 档不应改写正文（审核员要看原文），实际：" + post.getContent());

        // ⭐ 必须建审核任务
        List<AuditTask> tasks = auditTaskMapper.selectList(new LambdaQueryWrapper<AuditTask>()
                .eq(AuditTask::getTargetType, "post")
                .eq(AuditTask::getTargetId, post.getId()));
        assertEquals(1, tasks.size(),
                "⭐ intercept 档必须创建审核任务，否则内容永远不会被审核（实际 " + tasks.size() + " 条）");
        assertEquals("word", tasks.get(0).getSource(), "来源应为敏感词命中");
        assertEquals("pending", tasks.get(0).getStatus());

        System.out.println("[post] ✅ intercept 档：code=0 + status=pending + 审核任务已建"
                + "（priority=" + tasks.get(0).getPriority() + "）");
    }

    @Test
    @DisplayName("⭐⭐ 四档之四 reject：返回 10001 且**数据库里什么都没留下**")
    void levelRejectNothingPersisted() throws Exception {
        String token = newToken();

        long postsBefore = postMapper.selectCount(null);
        long identitiesBefore = identityMapper.selectCount(null);
        long tasksBefore = auditTaskMapper.selectCount(null);

        // 「约炮」是 reject 档
        JsonNode res = createPost(token, "这里可以约炮吗");

        assertEquals(10001, res.path("code").asInt(),
                "reject 档应返回 10001，实际：" + res.path("code").asInt());
        assertTrue(res.path("message").asText().contains("违规"),
                "提示应说明含违规信息，实际：" + res.path("message").asText());

        // ⭐⭐ 最关键：查库确认什么都没留下
        assertEquals(postsBefore, (long) postMapper.selectCount(null),
                "⭐⭐ reject 档**不得落库** —— 若库里多了一条，说明实现是"
                        + "'先落库再拒绝'：接口返回正确，但违规内容已真实存在于数据库中，"
                        + "且不会被任何列表查到、也不会被审核");
        assertEquals(identitiesBefore, (long) identityMapper.selectCount(null),
                "⭐ reject 档也不应留下孤儿匿名身份（事务应整体回滚）");
        assertEquals(tasksBefore, (long) auditTaskMapper.selectCount(null),
                "reject 档不应创建审核任务");

        System.out.println("[post] ✅ reject 档：code=10001，库中帖子/身份/审核任务数量全部未变");
    }

    @Test
    @DisplayName("⭐ reject 优先于 intercept：同时命中时按最严重的处置")
    void rejectTakesPrecedenceOverIntercept() throws Exception {
        String token = newToken();

        // 「废物」(intercept) 与「约炮」(reject) 同时出现
        JsonNode res = createPost(token, "你这个废物，要不要约炮");

        assertEquals(10001, res.path("code").asInt(),
                "⭐ 同时命中 intercept 与 reject 时应按**最严重**处置（reject → 10001）。"
                        + "若按'第一个命中'处置，用户只要把严重词放到后面就能降级。实际："
                        + res.path("code").asInt());

        System.out.println("[post] ✅ reject 优先于 intercept（取最严重动作）");
    }

    // ==================================================================================
    //  身份与 TTL
    // ==================================================================================

    @Test
    @DisplayName("⭐ 发帖自动创建匿名身份，并**回填 post_id**（否则'我的树洞'查不到）")
    void identityCreatedAndPostIdBackfilled() throws Exception {
        String token = newToken();

        String displayName = createPost(token, "一条完全正常的树洞内容")
                .path("data").path("displayName").asText();
        assertNotNull(displayName, "应返回使用的匿名昵称");

        // 找到这条帖子的身份
        List<Post> posts = postMapper.selectList(new LambdaQueryWrapper<Post>()
                .eq(Post::getSchool, SCHOOL)
                .inSql(Post::getAnonymousIdentityId,
                        "SELECT id FROM anonymous_identity WHERE user_id = " + testUserId));
        assertEquals(1, posts.size(), "应恰好有 1 条本测试账号的帖子");

        AnonymousIdentity identity = identityMapper.selectById(posts.get(0).getAnonymousIdentityId());
        assertNotNull(identity, "身份应存在");
        assertEquals(testUserId, identity.getUserId(), "身份应属于当前用户");
        assertEquals(displayName, identity.getDisplayName(), "返回的昵称应与落库一致");

        // ⭐⭐ 关键：post_id 必须已回填
        assertEquals(posts.get(0).getId(), identity.getPostId(),
                "⭐⭐ anonymous_identity.post_id 必须回填为帖子 ID —— 否则："
                        + "① 该帖在'我的树洞'里查不到（那里按 post_id IS NOT NULL 过滤身份）；"
                        + "② 同一用户再次发帖会重复建身份");

        System.out.println("[post] ✅ 身份已创建并回填 postId=" + identity.getPostId()
                + "，昵称=" + displayName);
    }

    @Test
    @DisplayName("⭐ 回填生效：发帖后能在 /user/posts 里查到（端到端闭环）")
    void postAppearsInMyPosts() throws Exception {
        String token = newToken();
        Long postId = createPost(token, "这条帖子应该出现在我的树洞里").path("data").path("postId").asLong();

        JsonNode mine = parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/user/posts").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());

        assertEquals(1, mine.path("data").path("list").size(),
                "⭐ 发帖后应能在'我的树洞'里查到 —— 这条端到端链路验证了 post_id 回填正确。"
                        + "若为 0 条，说明身份没回填 post_id。实际：" + mine.path("data").path("list"));
        assertEquals(postId, mine.path("data").path("list").get(0).path("postId").asLong());

        System.out.println("[post] ✅ 端到端闭环：发帖 → /user/posts 能查到（post_id 回填正确）");
    }

    @Test
    @DisplayName("⭐ TTL：合法档位生效，destroyAt = now + ttl；ttl=0 时 destroyAt 为 null")
    void ttlIsApplied() throws Exception {
        String token = newToken();

        // 1 小时
        JsonNode r1 = createPost(token, "一小时后销毁的内容", 3600, null, null);
        Post p1 = dbPost(r1.path("data").path("postId").asLong());
        assertEquals(3600, p1.getTtlSeconds());
        assertNotNull(p1.getDestroyAt(), "应设置销毁时间");
        assertTrue(p1.getDestroyAt().isAfter(java.time.LocalDateTime.now().plusMinutes(58)),
                "销毁时间应约为 1 小时后，实际：" + p1.getDestroyAt());

        // 永久
        JsonNode r2 = createPost(token, "永久保留的内容", 0, null, null);
        Post p2 = dbPost(r2.path("data").path("postId").asLong());
        assertEquals(0, p2.getTtlSeconds());
        assertNull(p2.getDestroyAt(), "⭐ ttl=0（永久）时 destroyAt 应为 null，实际：" + p2.getDestroyAt());
        assertNull(r2.path("data").path("destroyAt").asText(null) == null ? null : "",
                "永久内容的响应里 destroyAt 应为 null");

        System.out.println("[post] ✅ TTL：3600s → destroyAt 已设；0（永久）→ destroyAt 为 null");
    }

    @Test
    @DisplayName("⭐ 非法 TTL 被拒（不允许任意秒数 —— 防止 ttl=1 让内容秒消失）")
    void invalidTtlRejected() throws Exception {
        String token = newToken();

        for (int bad : new int[]{1, 60, 7200, 999999}) {
            JsonNode res = createPost(token, "测试非法 TTL", bad, null, null);
            assertEquals(10001, res.path("code").asInt(),
                    "⭐ ttl=" + bad + " 不是允许的档位，应被拒（实际 " + res.path("code").asInt() + "）。"
                            + "若允许任意秒数，用户可传 ttl=1 让内容入库即销毁，"
                            + "但审核队列里还留着它的任务");
        }

        System.out.println("[post] ✅ 非法 TTL 被拒：1 / 60 / 7200 / 999999");
    }

    // ==================================================================================
    //  图片归属校验（20005）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 图片归属校验：不能引用他人上传的图片（防盗用）")
    void cannotUseOthersImage() throws Exception {
        String token = newToken();

        // 造一条"属于别人"（userId=1，seed 管理员）的上传记录
        String othersUrl = "/uploads/2026/10/others0000000001.jpg";
        UploadRecord others = new UploadRecord();
        others.setUserId(1L);
        others.setUrl(othersUrl);
        others.setMimeType("image/jpeg");
        others.setExifStripped(1);
        others.setReferenced(0);
        uploadRecordMapper.insert(others);

        try {
            JsonNode res = createPost(token, "配图内容", null, List.of(othersUrl), null);

            assertEquals(20005, res.path("code").asInt(),
                    "⭐⭐ 引用他人上传的图片必须被拒（20005）—— 否则任何人都能用别人上传的图片路径发帖，"
                            + "不仅能盗用图片，还可能把他人无意上传的私密照片挂到公开帖子里。实际："
                            + res.path("code").asInt());
            assertTrue(res.path("message").asText().contains("不属于当前账号"),
                    "提示应明确说明原因，实际：" + res.path("message").asText());
        } finally {
            jdbcTemplate.update("DELETE FROM upload_record WHERE url = ?", othersUrl);
        }

        System.out.println("[post] ✅ 图片归属校验：引用他人图片 → 20005");
    }

    @Test
    @DisplayName("⭐ 引用未上传过的图片路径 → 20005")
    void unknownImageRejected() throws Exception {
        String token = newToken();

        JsonNode res = createPost(token, "配图内容", null,
                List.of("/uploads/2026/10/neveruploaded01.jpg"), null);

        assertEquals(20005, res.path("code").asInt(),
                "引用不存在的图片路径应返回 20005，实际：" + res.path("code").asInt());

        System.out.println("[post] ✅ 未上传的图片路径 → 20005");
    }

    @Test
    @DisplayName("⭐ 图片校验失败时**帖子与身份一起回滚**（不留中间态）")
    void imageFailureRollsBackPostAndIdentity() throws Exception {
        String token = newToken();

        long postsBefore = postMapper.selectCount(null);
        long identitiesBefore = identityMapper.selectCount(null);

        JsonNode res = createPost(token, "配图内容", null,
                List.of("/uploads/2026/10/neveruploaded02.jpg"), null);
        assertEquals(20005, res.path("code").asInt());

        assertEquals(postsBefore, (long) postMapper.selectCount(null),
                "⭐ 图片校验失败时帖子应回滚 —— 否则会留下'有帖子没图'的中间态");
        assertEquals(identitiesBefore, (long) identityMapper.selectCount(null),
                "⭐ 身份也应一起回滚 —— 否则会留下「有身份没帖子」的孤儿身份，"
                        + "该用户下次发帖可能复用到它");

        System.out.println("[post] ✅ 图片失败整体回滚：帖子与身份数量均未变");
    }

    @Test
    @DisplayName("⭐ 合法图片：元数据从 upload_record 补全（thumb_url / size / mime）")
    void validImageMetadataCompleted() throws Exception {
        String token = newToken();
        String url = fakeUploadRecord(testUserId, "/uploads/2026/10/mine000000000001.jpg");

        JsonNode res = createPost(token, "带图的内容", null, List.of(url), null);
        assertEquals(0, res.path("code").asInt(), "合法图片应发布成功：" + res);

        Long postId = res.path("data").path("postId").asLong();
        List<PostImage> images = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>().eq(PostImage::getPostId, postId));

        assertEquals(1, images.size(), "应有 1 张图");
        PostImage img = images.get(0);
        assertEquals(url, img.getUrl());
        // ⭐ 这三个字段在 3.4.1 的请求里传不过来（只有 url），必须从 upload_record 取
        assertNotNull(img.getThumbUrl(), "⭐ thumbUrl 应从 upload_record 补全");
        assertEquals(12345, img.getSizeBytes(), "⭐ sizeBytes 应从 upload_record 补全");
        assertEquals("image/jpeg", img.getMimeType(), "⭐ mimeType 应从 upload_record 补全");
        assertTrue(img.getExifStripped(), "exifStripped 应为 true");
        assertEquals(0, img.getSortOrder(), "排序从 0 开始");

        // ⭐ referenced 应已回写（孤儿清理依据）
        UploadRecord record = uploadRecordMapper.selectOne(
                new LambdaQueryWrapper<UploadRecord>().eq(UploadRecord::getUrl, url));
        assertEquals(1, record.getReferenced(), "⭐ upload_record.referenced 应回写为 1");

        System.out.println("[post] ✅ 图片元数据补全：thumb/size/mime 均来自 upload_record，referenced=1");
    }

    // ==================================================================================
    //  频率限制与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐ 发帖频率限制：超过 10 帖/小时返回 20001")
    void rateLimited() throws Exception {
        String token = newToken();

        for (int i = 1; i <= 10; i++) {
            JsonNode res = createPost(token, "第 " + i + " 条测试内容");
            assertEquals(0, res.path("code").asInt(),
                    "第 " + i + " 条应成功，实际 " + res.path("code").asInt());
        }

        JsonNode over = createPost(token, "第 11 条应该被限流");
        assertEquals(20001, over.path("code").asInt(),
                "⭐ 第 11 条应返回 20001（10 帖/小时），实际 " + over.path("code").asInt()
                        + "：" + over.path("message").asText());

        System.out.println("[post] ✅ 发帖限流：前 10 条成功，第 11 条 → 20001");
    }

    @Test
    @DisplayName("未登录发帖返回 10002")
    void requiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(post("/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"未登录不该能发帖\"}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[post] ✅ 未登录发帖 → 10002");
    }

    @Test
    @DisplayName("⭐ 被禁言账号发帖返回 10007（且提示带解禁时间）")
    void mutedUserCannotPost() throws Exception {
        String token = newToken();

        // 手动禁言
        User upd = new User();
        upd.setId(testUserId);
        upd.setStatus("muted");
        upd.setBanUntil(java.time.LocalDateTime.now().plusDays(7));
        upd.setBanReason("测试禁言");
        userMapper.updateById(upd);

        JsonNode res = createPost(token, "被禁言了还想发帖");
        assertEquals(10007, res.path("code").asInt(),
                "被禁言账号应返回 10007，实际 " + res.path("code").asInt());
        assertTrue(res.path("message").asText().contains("禁言"),
                "提示应说明被禁言，实际：" + res.path("message").asText());
        // ⭐ 提示应带解禁时间（只给原因不给期限，用户会反复回来试）
        assertTrue(res.path("message").asText().contains("解除"),
                "⭐ 禁言提示应带解禁时间，实际：" + res.path("message").asText());

        System.out.println("[post] ✅ 禁言账号发帖 → 10007（" + res.path("message").asText() + "）");
    }

    @Test
    @DisplayName("内容为空 / 超 2000 字被拒")
    void contentValidation() throws Exception {
        String token = newToken();

        assertEquals(10001, createPost(token, "").path("code").asInt(), "空内容应被拒");
        assertEquals(10001, createPost(token, "x".repeat(2001)).path("code").asInt(),
                "超 2000 字应被拒");
        // 边界：恰好 2000 字应通过
        assertEquals(0, createPost(token, "好".repeat(2000)).path("code").asInt(),
                "恰好 2000 字应通过");

        System.out.println("[post] ✅ 内容校验：空 / 2001 字被拒，2000 字通过");
    }

    @Test
    @DisplayName("⭐ 学校取自用户账号，不从前端传（防跨校投递）")
    void schoolComesFromAccount() throws Exception {
        String token = newToken();
        JsonNode r = createPost(token, "正常内容");
        Post post = dbPost(r.path("data").path("postId").asLong());

        assertEquals(SCHOOL, post.getSchool(),
                "⭐ 帖子学校应取自用户账号，而不是前端传参 —— "
                        + "否则用户可传别的学校把内容投进他人的树洞。实际：" + post.getSchool());

        System.out.println("[post] ✅ 学校取自账号：" + post.getSchool());
    }

    @Test
    @DisplayName("⭐ 非法 emotionTag 静默回落为 none（不为可选字段让发帖失败）")
    void invalidEmotionTagFallsBack() throws Exception {
        String token = newToken();
        JsonNode r = createPost(token, "情绪标签测试", null, null, "不存在的标签");

        assertEquals(0, r.path("code").asInt(),
                "⭐ 非法情绪标签不应让发帖失败（它是可选辅助信息）");
        Post post = dbPost(r.path("data").path("postId").asLong());
        assertEquals("none", post.getEmotionTag(),
                "非法标签应回落为 none，实际：" + post.getEmotionTag());

        System.out.println("[post] ✅ 非法 emotionTag 回落为 none（发帖仍成功）");
    }
}
