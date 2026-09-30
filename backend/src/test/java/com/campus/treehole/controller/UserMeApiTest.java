package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostMapper;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 当前用户信息端到端验证 —— {@code GET /user/me}（《接口文档.md》3.1.4）。
 *
 * <p><b>⭐ 本测试的重点是"三类计数的口径是否正确"</b>，而不是"接口返回 200"。
 * 计数口径写错不会报错，只会让数字与列表条目数对不上 —— 这是最容易被用户发现、
 * 又最难在开发期自查的一类问题。因此测试直接造数（帖子/评论/收藏各 N 条）再断言精确值。
 *
 * <p><b>重点覆盖的三个口径陷阱</b>：
 * <ol>
 *   <li><b>手机号脱敏</b> —— 即使是本人信息也必须脱敏（NFR-S-009）</li>
 *   <li><b>日抛身份不得被算进"我的树洞"</b> —— 它 {@code post_id} 为 NULL，未绑定任何帖子</li>
 *   <li><b>逻辑删除的内容不计入</b> —— 软删除的帖子/评论不应出现在计数里</li>
 * </ol>
 *
 * <p><b>隔离策略</b>：测试账号用 {@code 139} 前缀；并在前后清理该用户产生的
 * 身份/帖子/评论/收藏（否则计数会跨用例累积）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserMeApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private CacheUtil cacheUtil;

    private static final String P = "139";
    private static final String PHONE = "13933330001";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // 先清依赖数据，再清账号（逻辑上无外键，但保持顺序清晰）
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            List<AnonymousIdentity> ids = identityMapper.selectList(
                    new LambdaQueryWrapper<AnonymousIdentity>().eq(AnonymousIdentity::getUserId, u.getId()));
            for (AnonymousIdentity ai : ids) {
                postMapper.delete(new LambdaQueryWrapper<Post>().eq(Post::getAnonymousIdentityId, ai.getId()));
                commentMapper.delete(new LambdaQueryWrapper<Comment>().eq(Comment::getAnonymousIdentityId, ai.getId()));
            }
            identityMapper.delete(new LambdaQueryWrapper<AnonymousIdentity>()
                    .eq(AnonymousIdentity::getUserId, u.getId()));
            likeRecordMapper.delete(new LambdaQueryWrapper<LikeRecord>().eq(LikeRecord::getUserId, u.getId()));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /** 注册测试账号，返回 [token, userId] */
    private Object[] createAccount() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", PHONE, "password", PASSWORD, "school", SCHOOL, "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return new Object[]{r.path("data").path("token").asText(), r.path("data").path("userId").asLong()};
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode getMe(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * 造一条"贴抛"身份，返回其 ID。
     *
     * @param postId 帖子 ID；传 null 则为**日抛身份**（未绑定帖子，用于验证不被计数）
     */
    private Long newIdentity(Long userId, Long postId, String displayName) {
        AnonymousIdentity ai = new AnonymousIdentity();
        ai.setUserId(userId);
        ai.setPostId(postId);
        ai.setDisplayName(displayName);
        ai.setAvatarSeed("seed-" + displayName);
        ai.setScope(postId == null ? IdentityScope.DAILY.getCode() : IdentityScope.POST.getCode());
        if (postId == null) {
            ai.setExpireAt(LocalDateTime.now().withHour(23).withMinute(59).withSecond(59));
        }
        assertEquals(1, identityMapper.insert(ai));
        return ai.getId();
    }

    /** 造一条帖子，返回其 ID */
    private Long newPost(Long identityId) {
        Post p = new Post();
        p.setSchool(SCHOOL);
        p.setAnonymousIdentityId(identityId);
        p.setContent("计数口径验证帖");
        p.setEmotionTag("none");
        p.setStatus(PostStatus.PUBLISHED.getCode());
        p.setLikeCount(0); p.setCommentCount(0); p.setFavoriteCount(0); p.setReportCount(0);
        assertEquals(1, postMapper.insert(p));
        return p.getId();
    }

    /** 造一条评论，返回其 ID */
    private Long newComment(Long postId, Long identityId) {
        Comment c = new Comment();
        c.setPostId(postId);
        c.setAnonymousIdentityId(identityId);
        c.setContent("计数口径验证评论");
        c.setStatus(PostStatus.PUBLISHED.getCode());
        assertEquals(1, commentMapper.insert(c));
        return c.getId();
    }

    /** 造一条收藏记录 */
    private void newFavorite(Long userId, Long postId) {
        LikeRecord lr = new LikeRecord();
        lr.setUserId(userId);
        lr.setTargetType("post");
        lr.setTargetId(postId);
        lr.setType("favorite");
        assertEquals(1, likeRecordMapper.insert(lr));
    }

    // ==================================================================================
    //  一、基本资料与脱敏
    // ==================================================================================

    @Test
    @DisplayName("⭐ 手机号必须脱敏（即使是本人的信息）")
    void phoneMustBeMasked() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];

        JsonNode res = getMe(token);
        assertEquals(0, res.path("code").asInt(), "应返回成功：" + res);

        String phone = res.path("data").path("phone").asText();
        assertEquals(MaskUtil.maskPhone(PHONE), phone, "手机号应为脱敏值");
        assertEquals("139****0001", phone, "脱敏格式应为 前3位****后4位");

        // ⭐ 响应体绝不能出现手机号原文，也不能出现密码哈希
        String raw = res.toString();
        assertTrue(!raw.contains(PHONE), "⭐ 响应体不得包含手机号原文");
        assertTrue(!raw.contains("passwordHash") && !raw.contains("$2a$"),
                "⭐ 响应体不得包含密码哈希");

        System.out.println("[me] ✅ 手机号已脱敏：" + PHONE + " → " + phone + "（响应体无原文、无密码哈希）");
    }

    @Test
    @DisplayName("基本资料字段完整（userId/school/role/status/banUntil/banReason）")
    void basicFieldsPresent() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        JsonNode data = getMe(token).path("data");
        assertEquals(userId, data.path("userId").asLong());
        assertEquals(SCHOOL, data.path("school").asText());
        assertEquals("user", data.path("role").asText());
        assertEquals("normal", data.path("status").asText());
        // 未受限时 banUntil / banReason 应为 null（Jackson 配置 non_null，可能整个字段不返回）
        assertTrue(data.path("banUntil").isMissingNode() || data.path("banUntil").isNull(),
                "未受限时 banUntil 应为 null");
        assertTrue(data.path("banReason").isMissingNode() || data.path("banReason").isNull(),
                "未受限时 banReason 应为 null");

        System.out.println("[me] ✅ 基本资料完整：userId=" + userId + " school=" + SCHOOL
                + " role=user status=normal banUntil=null");
    }

    @Test
    @DisplayName("新账号三类计数均为 0")
    void newAccountHasZeroCounts() throws Exception {
        String token = (String) createAccount()[0];
        JsonNode data = getMe(token).path("data");
        assertEquals(0L, data.path("postCount").asLong(), "新账号 postCount 应为 0");
        assertEquals(0L, data.path("commentCount").asLong(), "新账号 commentCount 应为 0");
        assertEquals(0L, data.path("favoriteCount").asLong(), "新账号 favoriteCount 应为 0");
        System.out.println("[me] ✅ 新账号三类计数均为 0");
    }

    // ==================================================================================
    //  二、⭐ 三类计数的精确口径
    // ==================================================================================

    @Test
    @DisplayName("⭐ 三类计数精确匹配（造 2 帖 + 3 评论 + 1 收藏）")
    void countsAreAccurate() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        // 造 2 个帖子（各自一个贴抛身份）
        Long id1 = newIdentity(userId, 900001L, "计数猫一号");
        Long id2 = newIdentity(userId, 900002L, "计数猫二号");
        Long post1 = newPost(id1);
        newPost(id2);

        // 造 3 条评论（复用已有身份即可，评论口径只看身份）
        newComment(post1, id1);
        newComment(post1, id2);
        newComment(post1, id1);

        // 造 1 条收藏
        newFavorite(userId, post1);

        JsonNode data = getMe(token).path("data");
        assertEquals(2L, data.path("postCount").asLong(), "postCount 应为 2");
        assertEquals(3L, data.path("commentCount").asLong(), "commentCount 应为 3");
        assertEquals(1L, data.path("favoriteCount").asLong(), "favoriteCount 应为 1");

        System.out.println("[me] ✅ 计数精确：postCount=2 commentCount=3 favoriteCount=1");
    }

    @Test
    @DisplayName("⭐ 日抛身份（post_id 为 NULL）不得被算进 postCount")
    void dailyIdentityNotCounted() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        // 1 个真实帖子
        Long postIdentity = newIdentity(userId, 900003L, "真帖子身份");
        newPost(postIdentity);

        // 2 个日抛身份（post_id 为 NULL，尚未绑定任何帖子）
        newIdentity(userId, null, "日抛身份甲");
        newIdentity(userId, null, "日抛身份乙");

        JsonNode data = getMe(token).path("data");
        assertEquals(1L, data.path("postCount").asLong(),
                "⭐ 日抛身份未绑定帖子，不得计入 postCount —— 否则用户会看到计数 3 但列表只有 1 条");

        System.out.println("[me] ✅ 日抛身份未被计入：3 个身份（1 贴抛 + 2 日抛）→ postCount=1");
    }

    @Test
    @DisplayName("⭐ 逻辑删除的帖子与评论不计入")
    void softDeletedNotCounted() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long identityId = newIdentity(userId, 900004L, "软删验证身份");
        Long post1 = newPost(identityId);
        Long post2 = newPost(identityId);
        newComment(post1, identityId);
        Long c2 = newComment(post1, identityId);

        // 删掉一个帖子与一条评论（走 @TableLogic 软删除）
        postMapper.deleteById(post2);
        commentMapper.deleteById(c2);

        JsonNode data = getMe(token).path("data");
        assertEquals(1L, data.path("postCount").asLong(),
                "⭐ 软删除的帖子不应计入（@TableLogic 应自动追加 deleted_at IS NULL）");
        assertEquals(1L, data.path("commentCount").asLong(),
                "⭐ 软删除的评论不应计入");

        System.out.println("[me] ✅ 逻辑删除生效：2 帖删 1 → postCount=1；2 评论删 1 → commentCount=1");
    }

    @Test
    @DisplayName("只计 favorite，不计 like（同表两种 type）")
    void onlyFavoritesCounted() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        // 2 条收藏 + 3 条点赞（同一张 like_record 表，仅 type 不同）
        newFavorite(userId, 900005L);
        newFavorite(userId, 900006L);
        for (long i = 1; i <= 3; i++) {
            LikeRecord like = new LikeRecord();
            like.setUserId(userId);
            like.setTargetType("post");
            like.setTargetId(900005L + i);
            like.setType("like");
            likeRecordMapper.insert(like);
        }

        JsonNode data = getMe(token).path("data");
        assertEquals(2L, data.path("favoriteCount").asLong(),
                "⭐ favoriteCount 只应统计 type='favorite'，不含点赞");

        System.out.println("[me] ✅ 收藏与点赞分离：2 收藏 + 3 点赞 → favoriteCount=2");
    }

    @Test
    @DisplayName("计数不串号：另一个用户的帖子不计入我的")
    void countsAreIsolatedBetweenUsers() throws Exception {
        Object[] accA = createAccount();
        String tokenA = (String) accA[0];
        Long userIdA = (Long) accA[1];

        // 用另一个（seed 里的）用户造数据
        Long seedUserId = 3L;
        Long otherIdentity = newIdentity(seedUserId, 900007L, "别人的身份");
        newPost(otherIdentity);

        try {
            JsonNode data = getMe(tokenA).path("data");
            assertEquals(0L, data.path("postCount").asLong(),
                    "⭐ 别人的帖子绝不能计入我的计数（身份归属判断有误时会在此暴露）");
            System.out.println("[me] ✅ 计数按身份归属隔离：用户 A 的 postCount=0（另一用户的帖子未串入）");
        } finally {
            // 清掉为 seed 用户造的数据
            postMapper.delete(new LambdaQueryWrapper<Post>().eq(Post::getAnonymousIdentityId, otherIdentity));
            identityMapper.deleteById(otherIdentity);
        }
    }

    // ==================================================================================
    //  三、鉴权与边界
    // ==================================================================================

    @Test
    @DisplayName("未登录返回 10002（类级 @RequireLogin 生效）")
    void requiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(get("/user/me"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[me] ✅ 未登录访问返回 10002");
    }

    @Test
    @DisplayName("已作废 token 访问返回 10002（与退出登录联动）")
    void revokedTokenRejected() throws Exception {
        String token = (String) createAccount()[0];
        assertEquals(0, getMe(token).path("code").asInt(), "退出前应可访问");

        // 退出登录
        parse(mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());

        assertEquals(10002, getMe(token).path("code").asInt(),
                "⭐ 退出后访问 /user/me 应返回 10002");
        System.out.println("[me] ✅ 与退出登录联动：退出后访问 /user/me 返回 10002");
    }

    @Test
    @DisplayName("seed 三个账号都能取到自己的信息（角色不同）")
    void seedAccountsWork() throws Exception {
        record Case(String phone, String pwd, String role) {}
        List<Case> cases = List.of(
                new Case("13800000001", "admin123", "admin"),
                new Case("13800000002", "admin123", "auditor"),
                new Case("13800000003", "test1234", "user"));

        for (Case c : cases) {
            String token = postJson("/auth/login", objectMapper.writeValueAsString(
                    java.util.Map.of("phone", c.phone(), "password", c.pwd())))
                    .path("data").path("token").asText();
            assertNotNull(token, c.phone() + " 应能登录");

            JsonNode data = getMe(token).path("data");
            assertEquals(c.role(), data.path("role").asText(), c.phone() + " 角色应为 " + c.role());
            // ⭐ 管理员的手机号同样脱敏（管理端也不返回明文）
            assertEquals(MaskUtil.maskPhone(c.phone()), data.path("phone").asText(),
                    c.phone() + " 手机号也应脱敏");

            // 顺手验证 seed 数据下计数非负（不硬编码具体值，避免与 seed 变更耦合）
            assertTrue(data.path("postCount").asLong() >= 0, "postCount 应 ≥ 0");
            assertTrue(data.path("commentCount").asLong() >= 0, "commentCount 应 ≥ 0");
            assertTrue(data.path("favoriteCount").asLong() >= 0, "favoriteCount 应 ≥ 0");

            System.out.println("[me] ✅ " + c.phone() + " role=" + c.role()
                    + " phone=" + data.path("phone").asText()
                    + " counts=[" + data.path("postCount").asLong() + ","
                    + data.path("commentCount").asLong() + ","
                    + data.path("favoriteCount").asLong() + "]");
        }
    }
}
