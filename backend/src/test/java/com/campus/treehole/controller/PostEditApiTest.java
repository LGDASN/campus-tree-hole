package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 编辑树洞端到端验证 —— {@code PUT /posts/{id}}（《接口文档.md》3.4.2）。
 *
 * <p><b>本类的核心是三条硬约束</b>：
 * <ol>
 *   <li><b>⭐⭐ 编辑后必须重跑敏感词检测</b> ——
 *       防"先发正常内容、过审后再改成违规内容"。这是内容治理的常识性漏洞，
 *       <b>很多学生项目会漏</b>。本类专门构造"发正常内容 → 改成违规"的完整绕过路径来验证它被堵住</li>
 *   <li><b>{@code pending} 不可编辑</b>（`20003`）</li>
 *   <li><b>{@code ttl} 不可编辑</b></li>
 * </ol>
 *
 * <p><b>⭐ 为什么"重跑检测"要用"完整绕过路径"来测</b>：
 * 单测"编辑违规内容返回 20001"是不够的 —— 那只证明了"这一次检测生效"。
 * 真正要证明的是<b>整条攻击链走不通</b>：
 * 先发一条能过检的内容（确实发布了）→ 再改成违规内容 →
 * <b>库里必须仍是原来那条正常内容</b>。
 * 只有这样才排除了"检测跑了但没生效"或"检测结果没拦住写入"的可能。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostEditApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private PostImageMapper postImageMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private UploadRecordMapper uploadRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000011";
    private static final String PHONE_B = "13990000012";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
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
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            List<AnonymousIdentity> ids = identityMapper.selectList(
                    new LambdaQueryWrapper<AnonymousIdentity>().eq(AnonymousIdentity::getUserId, u.getId()));
            for (AnonymousIdentity ai : ids) {
                jdbcTemplate.update("DELETE FROM anonymous_identity WHERE id = ?", ai.getId());
            }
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
        JsonNode me = parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        return me.path("data").path("userId").asLong();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode createPost(String token, String content) throws Exception {
        return parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", content))))
                .andExpect(status().isOk()).andReturn());
    }

    /** 编辑（可指定任意字段；{@code images} 用特殊标记区分"不传"与"传空数组"） */
    private JsonNode edit(String token, Long postId, Map<String, Object> body) throws Exception {
        return parse(mockMvc.perform(put("/posts/" + postId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode editContent(String token, Long postId, String content) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        return edit(token, postId, body);
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Post dbPost(Long postId) {
        return postMapper.selectById(postId);
    }

    private String fakeUploadRecord(Long userId, String url) {
        UploadRecord r = new UploadRecord();
        r.setUserId(userId);
        r.setUrl(url);
        r.setThumbUrl(url.replace(".jpg", "_thumb.jpg"));
        r.setSizeBytes(999L);
        r.setMimeType("image/jpeg");
        r.setExifStripped(1);
        r.setReferenced(0);
        uploadRecordMapper.insert(r);
        return url;
    }

    // ==================================================================================
    //  ⭐⭐ 核心：编辑后必须重跑检测（完整绕过路径）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 堵住绕过路径：先发正常内容 → 再改成 reject 级 → 库里仍是原内容")
    void cannotBypassByEditingToRejectContent() throws Exception {
        String token = register(PHONE_A);

        // 第一步：发一条完全正常的内容（应当发布成功）
        JsonNode created = createPost(token, "今天天气不错，心情很好");
        assertEquals(0, created.path("code").asInt(), "正常内容应发布成功");
        Long postId = created.path("data").path("postId").asLong();
        assertEquals(PostStatus.PUBLISHED.getCode(), created.path("data").path("status").asText());

        // 第二步：★ 绕过尝试 —— 改成 reject 级内容（「约炮」）
        JsonNode edited = editContent(token, postId, "这里可以约炮吗");

        // 第三步：验证修改未生效
        assertEquals(0, edited.path("code").asInt(),
                "编辑被拒时应返回 code=0（业务上没生效，而非调用出错）：" + edited);
        assertFalse(edited.path("data").path("applied").asBoolean(),
                "⭐ applied 应为 false —— 修改未生效");
        assertNotNull(edited.path("data").path("rejectReason").asText(null),
                "应给出拒因供前端展示");

        // ⭐⭐ 最关键：库里必须仍是原来那条正常内容
        Post post = dbPost(postId);
        assertEquals("今天天气不错，心情很好", post.getContent(),
                "⭐⭐ 编辑后重跑检测的核心断言：库里必须仍是**原内容**。"
                        + "若变成了违规内容，说明存在'先发正常内容、过审后改违规'的绕过路径 —— "
                        + "而这是很多学生项目会漏的常识性漏洞。实际：" + post.getContent());
        assertEquals(PostStatus.PUBLISHED.getCode(), post.getStatus(),
                "状态应保持 published（不能因为一次失败的编辑就把已发布的帖子撤下）");

        // 响应里也要回传库中的真实内容（供前端恢复编辑框）
        assertEquals("今天天气不错，心情很好", edited.path("data").path("currentContent").asText(),
                "⭐ 响应应回传库中的**真实内容**，而不是用户提交的内容 —— "
                        + "否则用户会以为改成功了，刷新后才发现没有（界面与数据不一致）");

        System.out.println("[edit] ✅ 绕过路径已堵住：改成 reject 级内容后，库中仍是原内容");
    }

    @Test
    @DisplayName("⭐⭐ 改成 intercept 级同样不生效（且原状态保持 published）")
    void interceptEditIsRejectedToo() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "正常的一条树洞内容").path("data").path("postId").asLong();

        // 「废物」是 intercept 级
        JsonNode edited = editContent(token, postId, "你这个人真是个废物");

        assertEquals(0, edited.path("code").asInt(), "应返回 code=0：" + edited);
        assertFalse(edited.path("data").path("applied").asBoolean(),
                "⭐ intercept 级编辑应被拒（见接口文档：帖子已对外可见，"
                        + "不应因为一次编辑就把基于'原内容'通过审核的帖子撤下来）");

        Post post = dbPost(postId);
        assertEquals("正常的一条树洞内容", post.getContent(), "库中应仍是原内容");
        assertEquals(PostStatus.PUBLISHED.getCode(), post.getStatus(),
                "⭐⭐ 状态必须**保持 published** —— 不能变成 pending。"
                        + "若变成 pending，这条已发布的帖子会从所有人的列表里消失，"
                        + "而它此前是基于'原内容'通过检测才发布的。实际：" + post.getStatus());

        System.out.println("[edit] ✅ intercept 级编辑被拒且状态保持 published（未撤下已发布内容）");
    }

    @Test
    @DisplayName("⭐⭐ 反向验证：若跳过重跑检测，上面两条用例就会失败（证明测试有效）")
    void detectionActuallyRunsOnEdit() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "先发正常内容").path("data").path("postId").asLong();

        // 这条编辑**应当**被拒
        JsonNode rejected = editContent(token, postId, "约炮");
        assertFalse(rejected.path("data").path("applied").asBoolean(), "违规内容应被拒");

        // 而这条**应当**成功 —— 证明"不是所有编辑都被拒"，
        // 即上面的拒绝确实来自检测，而不是"编辑功能坏了"
        JsonNode ok = editContent(token, postId, "改成另一条正常内容");
        assertTrue(ok.path("data").path("applied").asBoolean(),
                "正常内容的编辑应当成功 —— 若这条也失败，说明编辑功能本身有问题，"
                        + "上面关于'检测拦截'的结论就不成立");
        assertEquals("改成另一条正常内容", dbPost(postId).getContent());

        System.out.println("[edit] ✅ 反向验证通过：违规被拒 / 正常成功（证明拒绝确实来自检测）");
    }

    @Test
    @DisplayName("⭐ replace 档：编辑生效但正文已打码，且响应回传打码后的内容")
    void replaceScrubsOnEdit() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "正常内容一条").path("data").path("postId").asLong();

        // 「加微信」是 replace 级
        JsonNode edited = editContent(token, postId, "有问题加微信联系我");

        assertEquals(0, edited.path("code").asInt());
        assertTrue(edited.path("data").path("applied").asBoolean(), "replace 档应生效");

        Post post = dbPost(postId);
        assertFalse(post.getContent().contains("加微信"),
                "replace 档命中处必须打码，实际：" + post.getContent());

        // ⭐ 响应应回传**打码后**的内容，供前端覆盖输入框
        assertEquals(post.getContent(), edited.path("data").path("currentContent").asText(),
                "⭐ 响应应回传打码后的内容 —— 否则用户看到的还是自己输入的原文，"
                        + "刷新后才发现被改过");

        System.out.println("[edit] ✅ replace 档：正文打码 →「" + post.getContent() + "」，响应同步回传");
    }

    // ==================================================================================
    //  ⭐ pending 不可编辑
    // ==================================================================================

    @Test
    @DisplayName("⭐ pending 不可编辑 → 20003（避免'边审边改'）")
    void pendingCannotBeEdited() throws Exception {
        String token = register(PHONE_A);

        // 发一条 intercept 级内容 → 转待审
        Long postId = createPost(token, "你这个人真是个废物").path("data").path("postId").asLong();
        assertEquals(PostStatus.PENDING.getCode(), dbPost(postId).getStatus(), "应处于待审");

        JsonNode edited = editContent(token, postId, "改成一个正常的内容");

        assertEquals(20003, edited.path("code").asInt(),
                "⭐ 待审状态不可编辑（20003）—— 否则审核员看到的与最终内容不一致，导致误判。实际："
                        + edited.path("code").asInt());
        assertEquals("你这个人真是个废物", dbPost(postId).getContent(),
                "被拒后内容不应改变");

        System.out.println("[edit] ✅ pending 不可编辑 → 20003（" + edited.path("message").asText() + "）");
    }

    @Test
    @DisplayName("⭐ 即使 pending 的内容本身正常，也不可编辑（状态优先于内容）")
    void pendingBlocksEvenNormalEdit() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "你这个人真是个废物").path("data").path("postId").asLong();

        // 提交完全正常的新内容 —— 仍然应该被 20003 拦住
        JsonNode edited = editContent(token, postId, "完全正常的新内容");
        assertEquals(20003, edited.path("code").asInt(),
                "⭐ 状态校验在内容校验之前 —— 审核中的帖子不允许任何编辑。实际："
                        + edited.path("code").asInt());

        System.out.println("[edit] ✅ pending 优先级高于内容合法性（正常内容也不能改）");
    }

    // ==================================================================================
    //  ⭐ 归属校验（横向越权）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 横向越权：不能编辑别人的帖子 → 10003，且内容未变")
    void cannotEditOthersPost() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);

        Long postIdOfA = createPost(tokenA, "这是 A 的树洞内容").path("data").path("postId").asLong();

        // B 尝试编辑 A 的帖子
        JsonNode edited = editContent(tokenB, postIdOfA, "B 想篡改 A 的内容");

        assertEquals(10003, edited.path("code").asInt(),
                "⭐⭐ 非楼主编辑必须返回 10003（横向越权防护，NFR-S-004）。实际："
                        + edited.path("code").asInt());
        assertEquals("这是 A 的树洞内容", dbPost(postIdOfA).getContent(),
                "⭐ 越权尝试后内容必须未变");

        System.out.println("[edit] ✅ 横向越权被拒：B 改 A 的帖子 → 10003，内容未变");
    }

    @Test
    @DisplayName("⭐ 不存在的帖子 → 20002（而不是误报 10003 无权限）")
    void nonexistentPostGives20002() throws Exception {
        String token = register(PHONE_A);

        JsonNode edited = editContent(token, 999999999L, "尝试编辑不存在的帖子");

        assertEquals(20002, edited.path("code").asInt(),
                "⭐ 不存在的帖子应返回 20002（内容状态非法）而不是 10003（无权限）—— "
                        + "先判存在性再判归属，否则用户会以为是自己账号的问题。实际："
                        + edited.path("code").asInt());

        System.out.println("[edit] ✅ 不存在的帖子 → 20002（存在性判断在归属判断之前）");
    }

    // ==================================================================================
    //  ⭐ ttl 不可编辑
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ ttl 不可编辑：即使请求里传了 ttl 也不生效")
    void ttlCannotBeEdited() throws Exception {
        String token = register(PHONE_A);

        // 发一条 1 小时的内容
        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("content", "一小时后销毁的内容", "ttl", 3600))))
                .andExpect(status().isOk()).andReturn());
        Long postId = created.path("data").path("postId").asLong();

        Post before = dbPost(postId);
        assertEquals(3600, before.getTtlSeconds());
        java.time.LocalDateTime destroyAtBefore = before.getDestroyAt();

        // ⭐ 尝试通过编辑延长到 7 天（"临到期前延长"的规避行为）
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", "改一下正文");
        body.put("ttl", 604800);          // ← 恶意/误传的字段
        JsonNode edited = edit(body, token, postId);

        Post after = dbPost(postId);
        assertEquals(3600, after.getTtlSeconds(),
                "⭐⭐ ttl 不可编辑 —— 请求里的 ttl 必须被忽略，实际变成了 " + after.getTtlSeconds()
                        + "。若生效，用户就能'临到期前延长'来规避'内容会消失'的预期。");
        assertEquals(destroyAtBefore, after.getDestroyAt(),
                "⭐ 销毁时间也不应改变");
        // 正文仍然改了（ttl 被忽略，但其它字段正常生效）
        assertEquals("改一下正文", after.getContent(), "正文应正常修改");

        System.out.println("[edit] ✅ ttl 不可编辑：请求传 604800 被忽略，仍为 3600s，销毁时间未变");
    }

    private JsonNode edit(Map<String, Object> body, String token, Long postId) throws Exception {
        return parse(mockMvc.perform(put("/posts/" + postId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    // ==================================================================================
    //  部分更新语义
    // ==================================================================================

    @Test
    @DisplayName("⭐ 部分更新：只改情绪标签时正文与图片不受影响")
    void partialUpdateKeepsOtherFields() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        String url = fakeUploadRecord(uid, "/uploads/2026/10/edit0001.jpg");

        // 发一条带图和情绪的帖子
        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "原始正文内容",
                                "images", List.of(url),
                                "emotionTag", "happy"))))
                .andExpect(status().isOk()).andReturn());
        Long postId = created.path("data").path("postId").asLong();

        // 只改情绪标签
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("emotionTag", "sad");
        JsonNode edited = edit(token, postId, body);

        assertTrue(edited.path("data").path("applied").asBoolean(), "应生效");
        Post post = dbPost(postId);
        assertEquals("原始正文内容", post.getContent(),
                "⭐ 只改情绪标签时正文不应变化（部分更新语义：不传=不改）");
        assertEquals("sad", post.getEmotionTag());
        assertEquals(1, postImageMapper.selectCount(new LambdaQueryWrapper<PostImage>()
                        .eq(PostImage::getPostId, postId)),
                "⭐ 不传 images 时图片不应被清空 —— 这是本 DTO 用 imagesPresent 标记的原因。"
                        + "若按'null 就是清空'处理，用户只想改个标签就会把图全丢了");

        System.out.println("[edit] ✅ 部分更新：只改情绪标签，正文与图片均未受影响");
    }

    @Test
    @DisplayName("⭐⭐ 传空数组清空图片（与'不传'语义相反）")
    void emptyArrayClearsImages() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        String url = fakeUploadRecord(uid, "/uploads/2026/10/edit0002.jpg");

        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "带图的内容", "images", List.of(url)))))
                .andExpect(status().isOk()).andReturn());
        Long postId = created.path("data").path("postId").asLong();
        assertEquals(1, postImageMapper.selectCount(new LambdaQueryWrapper<PostImage>()
                .eq(PostImage::getPostId, postId)), "发帖后应有 1 张图");

        // ⭐ 传空数组 → 清空
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("images", List.of());
        JsonNode edited = edit(token, postId, body);

        assertTrue(edited.path("data").path("applied").asBoolean());
        assertEquals(0, postImageMapper.selectCount(new LambdaQueryWrapper<PostImage>()
                        .eq(PostImage::getPostId, postId)),
                "⭐⭐ 传空数组应清空图片（文档明确要求）—— "
                        + "这与'不传 images'（不动图片）是两种不同语义");
        assertEquals(0, edited.path("data").path("currentImages").size(), "响应里图片应为空");

        // ⭐ 被移除的图片，其 upload_record.referenced 应释放回 0，否则孤儿清理永远不回收它
        UploadRecord record = uploadRecordMapper.selectOne(
                new LambdaQueryWrapper<UploadRecord>().eq(UploadRecord::getUrl, url));
        assertEquals(0, record.getReferenced(),
                "⭐⭐ 图片被移除后必须把 upload_record.referenced 改回 0 —— "
                        + "否则孤儿清理永远认为它还在用，文件永远不被回收（磁盘只增不减，且不报错）");

        System.out.println("[edit] ✅ 传空数组清空图片，且 upload_record.referenced 已释放回 0");
    }

    @Test
    @DisplayName("⭐ 换图：新图 referenced=1，旧图 referenced=0")
    void replacingImageSwapsReferencedFlags() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        String oldUrl = fakeUploadRecord(uid, "/uploads/2026/10/old00001.jpg");
        String newUrl = fakeUploadRecord(uid, "/uploads/2026/10/new00001.jpg");

        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "换图测试", "images", List.of(oldUrl)))))
                .andExpect(status().isOk()).andReturn());
        Long postId = created.path("data").path("postId").asLong();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("images", List.of(newUrl));
        edit(token, postId, body);

        List<PostImage> images = postImageMapper.selectList(
                new LambdaQueryWrapper<PostImage>().eq(PostImage::getPostId, postId));
        assertEquals(1, images.size(), "应只剩 1 张图");
        assertEquals(newUrl, images.get(0).getUrl(), "应是新图");

        assertEquals(1, uploadRecordMapper.selectOne(new LambdaQueryWrapper<UploadRecord>()
                .eq(UploadRecord::getUrl, newUrl)).getReferenced(), "新图 referenced 应为 1");
        assertEquals(0, uploadRecordMapper.selectOne(new LambdaQueryWrapper<UploadRecord>()
                .eq(UploadRecord::getUrl, oldUrl)).getReferenced(), "旧图 referenced 应释放为 0");

        System.out.println("[edit] ✅ 换图：新图 referenced=1，旧图归 0（双向都维护）");
    }

    @Test
    @DisplayName("⭐ 空请求体被拒（什么都没改就不该写库）")
    void emptyRequestRejected() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "原内容").path("data").path("postId").asLong();

        JsonNode edited = edit(token, postId, Map.of());
        assertEquals(10001, edited.path("code").asInt(),
                "空请求应被拒（否则会无意义地刷新 updated_at）。实际：" + edited.path("code").asInt());

        System.out.println("[edit] ✅ 空请求被拒：10001");
    }

    // ==================================================================================
    //  参数与权限
    // ==================================================================================

    @Test
    @DisplayName("⭐ 正文超 2000 字 / 空串被拒")
    void contentValidation() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "原内容").path("data").path("postId").asLong();

        assertEquals(10001, editContent(token, postId, "x".repeat(2001)).path("code").asInt(),
                "超 2000 字应被拒");
        assertEquals(10001, editContent(token, postId, "").path("code").asInt(),
                "⭐ 空串应被拒 —— 正文是必填的，清空正文应当用删除帖子而不是编辑");
        assertEquals("原内容", dbPost(postId).getContent(), "被拒后内容不变");

        System.out.println("[edit] ✅ 正文校验：2001 字与空串均被拒");
    }

    @Test
    @DisplayName("未登录编辑返回 10002")
    void requiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(put("/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"未登录不该能编辑\"}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[edit] ✅ 未登录编辑 → 10002");
    }

    @Test
    @DisplayName("⭐ 被禁言账号不能编辑")
    void mutedUserCannotEdit() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "原内容").path("data").path("postId").asLong();

        User upd = new User();
        upd.setId(userIdOf(token));
        upd.setStatus("muted");
        upd.setBanUntil(java.time.LocalDateTime.now().plusDays(3));
        upd.setBanReason("测试禁言");
        userMapper.updateById(upd);

        JsonNode edited = editContent(token, postId, "被禁言了还想改内容");
        assertEquals(10007, edited.path("code").asInt(),
                "被禁言账号不应能编辑（禁言是'暂时不能发言'，改内容也是发言）。实际："
                        + edited.path("code").asInt());
        assertEquals("原内容", dbPost(postId).getContent(), "内容不应改变");

        System.out.println("[edit] ✅ 禁言账号不能编辑 → 10007");
    }

    @Test
    @DisplayName("⭐ 引用他人图片编辑 → 20005，且原图片未被破坏")
    void cannotUseOthersImageOnEdit() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        String myUrl = fakeUploadRecord(uid, "/uploads/2026/10/mine0001.jpg");

        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "原本带自己的图", "images", List.of(myUrl)))))
                .andExpect(status().isOk()).andReturn());
        Long postId = created.path("data").path("postId").asLong();

        // 造一张属于别人的图
        String othersUrl = "/uploads/2026/10/others9999.jpg";
        UploadRecord others = new UploadRecord();
        others.setUserId(1L);
        others.setUrl(othersUrl);
        others.setMimeType("image/jpeg");
        others.setExifStripped(1);
        others.setReferenced(0);
        uploadRecordMapper.insert(others);

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("images", List.of(othersUrl));
            JsonNode edited = edit(token, postId, body);

            assertEquals(20005, edited.path("code").asInt(),
                    "⭐ 编辑时同样要校验图片归属，实际：" + edited.path("code").asInt());

            // ⭐⭐ 事务回滚：原有图片必须还在（不能被"先清空再校验"毁掉）
            List<PostImage> images = postImageMapper.selectList(
                    new LambdaQueryWrapper<PostImage>().eq(PostImage::getPostId, postId));
            assertEquals(1, images.size(),
                    "⭐⭐ 图片校验失败必须整体回滚 —— 若实现是'先删旧图、再插新图'，"
                            + "校验失败后旧图就丢了（用户改一次图，图全没了）。实际剩 "
                            + images.size() + " 张");
            assertEquals(myUrl, images.get(0).getUrl(), "应仍是原来那张图");
        } finally {
            jdbcTemplate.update("DELETE FROM upload_record WHERE url = ?", othersUrl);
        }

        System.out.println("[edit] ✅ 编辑引用他人图片 → 20005，且原图片因事务回滚而完好");
    }
}
