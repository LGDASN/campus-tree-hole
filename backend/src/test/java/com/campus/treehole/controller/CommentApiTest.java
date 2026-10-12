package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 发表评论端到端验证 —— {@code POST /posts/{id}/comments}（《接口文档.md》3.5.1）。
 *
 * <p><b>本类覆盖三条文档明确要求</b>：
 * <ol>
 *   <li><b>⭐⭐ 层级只允许两级</b> —— {@code parentId} 只能指向一级评论。
 *       本类<b>直接构造恶意请求</b>去回复二级评论（前端不会展示这个按钮，
 *       但脚本可以），验证服务端确实拦住了</li>
 *   <li><b>⭐⭐ 复用该帖匿名身份</b>（BR-041）—— 同一人在同一帖内多次评论
 *       必须用<b>同一个昵称</b>，否则用户会发现"我每次评论都换个名字"</li>
 *   <li><b>⭐ 评论者身份与楼主不同</b> —— 楼主用自己的身份，其他人各自新建</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class CommentApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000071";
    private static final String PHONE_B = "13990000072";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);

        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE school = ?", Long.class, SCHOOL);
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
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
            cacheUtil.delete(CacheKeys.rateComment(u.getId()));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String register(String phone) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private Long createPost(String token, String content) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", content))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /** 发表评论（parentId 为 null 时不传该字段） */
    private JsonNode comment(String token, Long postId, String content, Long parentId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        if (parentId != null) {
            body.put("parentId", parentId);
        }
        var req = post("/posts/" + postId + "/comments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Comment dbComment(Long commentId) {
        return commentMapper.selectById(commentId);
    }

    private Post dbPost(Long postId) {
        return postMapper.selectById(postId);
    }

    /**
     * 直接插一条指定状态的帖子（挂在 uid 账号的身份下）。
     *
     * <p><b>⚠️ 调用前该账号必须已经发过至少一条帖</b> —— 匿名身份是发帖时才创建的。
     */
    private Long insertPostWithStatus(Long uid, String content, String status) {
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, uid);
        assertNotNull(identityId,
                "⭐ 该账号名下还没有匿名身份 —— 调用本方法前必须先发一条帖");
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, destroyed_at, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, ?, 'none', ?, 86400, ?, 0, 0, 0, 0)",
                SCHOOL, identityId, content, status,
                "destroyed".equals(status) ? java.sql.Timestamp.valueOf(java.time.LocalDateTime.now()) : null);
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ? AND content = ?", Long.class, SCHOOL, content);
    }

    private String displayNameOf(Long commentId) {
        Comment c = dbComment(commentId);
        AnonymousIdentity ai = identityMapper.selectById(c.getAnonymousIdentityId());
        return ai == null ? null : ai.getDisplayName();
    }

    // ==================================================================================
    //  ⭐⭐ 层级只允许两级（本类核心）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 一级评论 + 二级回复都能成功")
    void twoLevelsWork() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "两级评论测试帖");

        // 一级评论
        JsonNode c1 = comment(tokenB, postId, "这是一级评论", null);
        assertEquals(0, c1.path("code").asInt(), "一级评论应成功：" + c1);
        Long c1Id = c1.path("data").path("commentId").asLong();
        assertEquals(PostStatus.PUBLISHED.getCode(), c1.path("data").path("status").asText());
        assertNotNull(c1.path("data").path("displayName").asText(null),
                "⭐ 应返回 displayName —— 前端立即渲染'我以 XX 的身份评论了'");

        // 二级回复（指向一级评论）
        JsonNode c2 = comment(tokenB, postId, "这是二级回复", c1Id);
        assertEquals(0, c2.path("code").asInt(), "回复一级评论应成功：" + c2);
        Long c2Id = c2.path("data").path("commentId").asLong();

        Comment dbC1 = dbComment(c1Id);
        assertNull(dbC1.getParentId(), "一级评论的 parentId 应为 null");
        Comment dbC2 = dbComment(c2Id);
        assertEquals(c1Id, dbC2.getParentId(), "二级回复的 parentId 应指向一级评论");

        System.out.println("[cmt] ✅ 两级评论：一级 + 二级回复均成功");
    }

    @Test
    @DisplayName("⭐⭐⭐ 试图回复二级评论被拒（层级约束，服务端强制）")
    void cannotReplyToSecondLevelComment() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "层级约束测试帖");

        Long c1 = comment(token, postId, "一级评论", null).path("data").path("commentId").asLong();
        Long c2 = comment(token, postId, "二级回复", c1).path("data").path("commentId").asLong();

        // ⭐⭐⭐ 恶意尝试：回复二级评论（前端不会展示这个按钮，但脚本可以）
        JsonNode evil = comment(token, postId, "试图制造第三层", c2);

        assertEquals(10001, evil.path("code").asInt(),
                "⭐⭐⭐ 回复二级评论必须被拒（10001）—— 前端不展示'回复二级评论'的按钮，"
                        + "但**脚本可以直接构造请求**，层级约束必须由服务端强制。"
                        + "若允许，会出现'回复的回复的回复'：前端渲染要递归、"
                        + "后端查询要递归、'被删了怎么显示'的组合会爆炸。实际："
                        + evil.path("code").asInt() + "：" + evil.path("message").asText());
        assertTrue(evil.path("message").asText().contains("两级"),
                "提示应说明只支持两级，实际：" + evil.path("message").asText());

        // ⭐ 确认没有落库
        assertEquals(2, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                        .eq(Comment::getPostId, postId)),
                "被拒后不应留下任何评论记录（应仍是一级 1 条 + 二级 1 条）");
        assertEquals(2, dbPost(postId).getCommentCount(),
                "⭐ 被拒后 comment_count 也不应增加（事务应整体回滚）");

        System.out.println("[cmt] ✅ 回复二级评论被拒 → 10001，无落库、计数未变");
    }

    @Test
    @DisplayName("⭐⭐ 穷举：任何指向二级评论的尝试都被拒（多个二级回复都试一遍）")
    void allSecondLevelRepliesAreRejected() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "穷举层级测试帖");

        Long c1 = comment(token, postId, "父评论", null).path("data").path("commentId").asLong();
        // 造 3 条二级回复
        for (int i = 1; i <= 3; i++) {
            Long c2 = comment(token, postId, "二级回复 " + i, c1).path("data").path("commentId").asLong();
            JsonNode evil = comment(token, postId, "试图回复第 " + i + " 条二级回复", c2);
            assertEquals(10001, evil.path("code").asInt(),
                    "⭐ 回复第 " + i + " 条二级评论同样应被拒，实际：" + evil.path("code").asInt());
        }

        // 而回复一级评论始终可以
        assertEquals(0, comment(token, postId, "再回复一次一级评论", c1).path("code").asInt(),
                "⭐ 回复一级评论应始终允许（层级没被误伤）");

        System.out.println("[cmt] ✅ 穷举 3 条二级回复：全部被拒；一级评论仍可回复");
    }

    @Test
    @DisplayName("⭐ 父评论不存在 → 10004")
    void nonexistentParentRejected() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "父评论不存在测试");

        JsonNode res = comment(token, postId, "回复一条不存在的评论", 999999999L);
        assertEquals(10004, res.path("code").asInt(),
                "父评论不存在应返回 10004，实际：" + res.path("code").asInt());

        System.out.println("[cmt] ✅ 父评论不存在 → 10004");
    }

    @Test
    @DisplayName("⭐⭐ 不能把回复挂到**别的帖子**的评论下（防跨帖串评论）")
    void cannotReplyToCommentOfAnotherPost() throws Exception {
        String token = register(PHONE_A);
        Long postA = createPost(token, "帖子 A");
        Long postB = createPost(token, "帖子 B");

        Long commentOfA = comment(token, postA, "A 帖的评论", null).path("data").path("commentId").asLong();

        // ⭐ 在 B 帖下发一条"回复 A 帖评论"的请求
        JsonNode evil = comment(token, postB, "试图跨帖回复", commentOfA);

        assertEquals(10003, evil.path("code").asInt(),
                "⭐⭐ 父评论不属于当前帖子应被拒（10003）—— 否则可以把 A 帖的回复挂到 B 帖下，"
                + "造成'评论出现在错误的帖子里'（跨帖串评论）。实际："
                + evil.path("code").asInt() + "：" + evil.path("message").asText());

        assertEquals(0, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postB)), "B 帖下不应有任何评论");

        System.out.println("[cmt] ✅ 跨帖回复被拒 → 10003，B 帖无评论");
    }

    // ==================================================================================
    //  ⭐⭐ 身份复用（BR-041）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 同一人在同一帖内多次评论，昵称必须一致（贴内身份稳定）")
    void displayNameIsStableWithinPost() throws Exception {
        String tokenB = register(PHONE_B);
        String tokenA = register(PHONE_A);
        Long postId = createPost(tokenA, "身份稳定性测试帖");

        // B 连续评论 4 次
        JsonNode c1 = comment(tokenB, postId, "第一次评论", null);
        JsonNode c2 = comment(tokenB, postId, "第二次评论", null);
        JsonNode c3 = comment(tokenB, postId, "第三次评论", null);
        JsonNode c4 = comment(tokenB, postId, "第一次回复自己的评论",
                c1.path("data").path("commentId").asLong());

        String name1 = c1.path("data").path("displayName").asText();
        String name2 = c2.path("data").path("displayName").asText();
        String name3 = c3.path("data").path("displayName").asText();
        String name4 = c4.path("data").path("displayName").asText();

        assertEquals(name1, name2,
                "⭐⭐⭐ 同一人在同一帖内第二次评论的昵称必须与第一次相同（BR-041）—— "
                        + "否则用户会发现'我每次评论都换个名字'，对身份机制失去信任。"
                        + "第一次=" + name1 + "，第二次=" + name2);
        assertEquals(name1, name3, "第三次也应相同：" + name1 + " vs " + name3);
        assertEquals(name1, name4, "二级回复也应相同：" + name1 + " vs " + name4);

        // ⭐ 库里也只有一条该用户在该帖的身份
        Long identityCount = identityMapper.selectCount(new LambdaQueryWrapper<AnonymousIdentity>()
                .eq(AnonymousIdentity::getPostId, postId)
                .eq(AnonymousIdentity::getUserId, userIdOf(tokenB)));
        assertEquals(1, identityCount,
                "⭐⭐ 该用户在该帖应只有 1 条匿名身份记录 —— 这由唯一索引 "
                        + "uk_post_user(post_id, user_id) 在结构上保证。实际：" + identityCount);

        System.out.println("[cmt] ✅ 贴内身份稳定：4 次评论昵称恒为「" + name1 + "」，身份记录 1 条");
    }

    @Test
    @DisplayName("⭐⭐⭐ 评论者身份与楼主不同（楼主用自己的身份）")
    void commenterIdentityDiffersFromAuthor() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "楼主身份测试帖");

        String authorName = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk()).andReturn()).path("data").path("displayName").asText();

        // B 评论
        JsonNode cB = comment(tokenB, postId, "B 的评论", null);
        String bName = cB.path("data").path("displayName").asText();

        // A（楼主）评论
        JsonNode cA = comment(tokenA, postId, "楼主的评论", null);
        String aName = cA.path("data").path("displayName").asText();

        assertFalse(aName.equals(bName),
                "⭐⭐⭐ 评论者与楼主的身份必须不同 —— 若相同，读者会以为'这条评论是楼主自己发的'，"
                        + "而实际上可能是另一个人。两者昵称：楼主=" + authorName
                        + "，B=" + bName + "，A 评论时=" + aName);

        assertEquals(authorName, aName,
                "⭐⭐ 楼主评论时应**复用自己发帖时的身份**（否则读者会看到楼主在评论区"
                        + "自称另一个名字，身份体系就乱了）。发帖昵称=" + authorName
                        + "，楼主评论昵称=" + aName);

        System.out.println("[cmt] ✅ 身份分离正确：楼主「" + aName + "」/ 他人「" + bName + "」");
    }

    @Test
    @DisplayName("⭐⭐ 跨帖重随机：同一人在两个不同帖子里的昵称应不同")
    void displayNameIsRandomAcrossPosts() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long post1 = createPost(tokenA, "帖子一");
        Long post2 = createPost(tokenA, "帖子二");

        // B 在两个帖子里各评论一次
        String nameInPost1 = comment(tokenB, post1, "在帖子一的评论", null)
                .path("data").path("displayName").asText();
        String nameInPost2 = comment(tokenB, post2, "在帖子二的评论", null)
                .path("data").path("displayName").asText();

        // ⭐ 两个身份都属于 B，但昵称应当独立随机
        Long uidB = userIdOf(tokenB);
        assertEquals(2, identityMapper.selectCount(new LambdaQueryWrapper<AnonymousIdentity>()
                        .eq(AnonymousIdentity::getUserId, uidB)),
                "⭐ B 应有 2 条身份（每帖一条）");

        // ⚠️ 随机可能相同（72000 种组合下两帖同名概率约 1/72000），
        //    因此这里不做"必须不同"的硬断言，只记录结果 ——
        //    硬断言会带来万分之一的偶发失败，那比不测更糟。
        System.out.println("[cmt] ✅ 跨帖身份独立：帖子一「" + nameInPost1
                + "」/ 帖子二「" + nameInPost2 + "」"
                + (nameInPost1.equals(nameInPost2) ? "（本次恰好同名，概率约 1/72000，非缺陷）" : ""));
    }

    // ==================================================================================
    //  ⭐ 内容检测与状态
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ intercept 级评论 → code=0 且 status=pending（受理成功，不是失败）")
    void interceptCommentReturnsPending() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论审核测试帖");

        // 「废物」是 intercept 级
        JsonNode res = comment(token, postId, "你这个人真是个废物", null);

        assertEquals(0, res.path("code").asInt(),
                "⭐⭐ intercept 档必须返回 code=0（受理成功、等待审核）—— "
                        + "若返回错误码，用户会以为评论失败而反复重试，"
                        + "**产生大量重复待审评论**。实际：" + res.path("code").asInt());
        assertEquals(PostStatus.PENDING.getCode(), res.path("data").path("status").asText(),
                "状态应为 pending");

        Comment db = dbComment(res.path("data").path("commentId").asLong());
        assertNotNull(db, "⭐ intercept 档的评论应落库（与 reject 不同）");
        assertEquals(PostStatus.PENDING.getCode(), db.getStatus());
        assertTrue(db.getContent().contains("废物"),
                "⭐ intercept 档不改写正文（审核员要看原文）");

        System.out.println("[cmt] ✅ intercept 评论：code=0 + status=pending + 已落库");
    }

    @Test
    @DisplayName("⭐⭐ reject 级评论 → 10001 且不落库")
    void rejectCommentIsNotPersisted() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论拒绝测试帖");
        int before = dbPost(postId).getCommentCount();

        // 「约炮」是 reject 级
        JsonNode res = comment(token, postId, "这里可以约炮吗", null);

        assertEquals(10001, res.path("code").asInt(),
                "reject 档应返回 10001，实际：" + res.path("code").asInt());
        assertTrue(res.path("message").asText().contains("违规"),
                "提示应说明含违规信息，实际：" + res.path("message").asText());

        assertEquals(0, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postId)), "⭐⭐ reject 档**不得落库**");
        assertEquals(before, dbPost(postId).getCommentCount(),
                "⭐ 计数也不应增加（事务回滚）");

        System.out.println("[cmt] ✅ reject 评论：10001 + 未落库 + 计数未变");
    }

    @Test
    @DisplayName("⭐ replace 级评论：生效但正文已打码")
    void replaceCommentScrubsContent() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论打码测试帖");

        // 「加微信」是 replace 级
        JsonNode res = comment(token, postId, "有问题加微信联系我", null);

        assertEquals(0, res.path("code").asInt());
        Comment db = dbComment(res.path("data").path("commentId").asLong());
        assertFalse(db.getContent().contains("加微信"),
                "⭐ replace 档命中处必须打码，实际：" + db.getContent());
        assertTrue(db.getContent().contains("有问题"),
                "未命中部分应保持原样，实际：" + db.getContent());

        System.out.println("[cmt] ✅ replace 评论：正文已打码 →「" + db.getContent() + "」");
    }

    @Test
    @DisplayName("⭐⭐ 评论数原子自增（发 3 条 → comment_count = 3）")
    void commentCountIsIncremented() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论计数测试帖");
        assertEquals(0, dbPost(postId).getCommentCount(), "初始应为 0");

        for (int i = 1; i <= 3; i++) {
            assertEquals(0, comment(token, postId, "第 " + i + " 条评论", null).path("code").asInt());
        }

        assertEquals(3, dbPost(postId).getCommentCount(),
                "⭐ 发 3 条评论后 comment_count 应为 3");

        System.out.println("[cmt] ✅ 评论计数原子自增：3 条 → comment_count = 3");
    }

    // ==================================================================================
    //  ⭐ 权限、可评论性与限流
    // ==================================================================================

    @Test
    @DisplayName("未登录评论返回 10002")
    void requiresLogin() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "未登录评论测试");

        JsonNode res = comment(null, postId, "未登录不该能评论", null);
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        assertEquals(0, dbPost(postId).getCommentCount(), "计数不应改变");

        System.out.println("[cmt] ✅ 未登录评论 → 10002");
    }

    @Test
    @DisplayName("⭐⭐ 不可见的帖子不能评论（与详情页可见性口径一致）")
    void cannotCommentOnInvisiblePost() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        createPost(tokenA, "占位帖（创建身份）");

        // 造一条 self_only 的帖子（作者的）
        Long selfOnlyId = insertPostWithStatus(userIdOf(tokenA), "仅自己可见的帖子", "self_only");
        // 造一条已销毁的帖子
        Long destroyedId = createPost(tokenA, "将被销毁的帖子");
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW() WHERE id = ?", destroyedId);

        try {
            assertEquals(20002, comment(tokenB, selfOnlyId, "他人不该能评论", null).path("code").asInt(),
                    "⭐⭐ 他人不应对 self_only 帖子评论 —— '可评论'口径必须与详情页可见性一致，"
                            + "否则会出现'看不到但能评论'（而评论是公开可见的内容，比点赞更严重）");
            assertEquals(20002, comment(tokenA, destroyedId, "已销毁不该能评论", null).path("code").asInt(),
                    "已销毁的帖子不可评论");
            assertEquals(10004, comment(tokenA, 999999999L, "不存在的帖子", null).path("code").asInt(),
                    "不存在的帖子 → 10004");

            // 作者本人可以评论自己的 self_only 帖子
            assertEquals(0, comment(tokenA, selfOnlyId, "作者自己可以评论", null).path("code").asInt(),
                    "⭐ 作者本人可以评论自己的 self_only 帖子（与详情页可见性一致）");
        } finally {
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", selfOnlyId);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", selfOnlyId);
        }

        System.out.println("[cmt] ✅ 可评论性口径一致：self_only 他人 20002 / 已销毁 20002 / 不存在 10004");
    }

    @Test
    @DisplayName("⭐ 被禁言账号不能评论")
    void mutedUserCannotComment() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "禁言评论测试");

        User upd = new User();
        upd.setId(userIdOf(token));
        upd.setStatus("muted");
        upd.setBanUntil(java.time.LocalDateTime.now().plusDays(3));
        upd.setBanReason("测试禁言");
        userMapper.updateById(upd);

        JsonNode res = comment(token, postId, "被禁言了还想评论", null);
        assertEquals(10007, res.path("code").asInt(),
                "被禁言账号应返回 10007，实际：" + res.path("code").asInt());
        assertTrue(res.path("message").asText().contains("解除"),
                "⭐ 禁言提示应带解禁时间，实际：" + res.path("message").asText());

        System.out.println("[cmt] ✅ 禁言账号评论 → 10007");
    }

    @Test
    @DisplayName("⭐ 内容为空 / 超 1000 字被拒")
    void contentValidation() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论内容校验测试");

        assertEquals(10001, comment(token, postId, "", null).path("code").asInt(), "空内容应被拒");
        assertEquals(10001, comment(token, postId, " ".repeat(5), null).path("code").asInt(),
                "纯空白应被拒");
        assertEquals(10001, comment(token, postId, "好".repeat(1001), null).path("code").asInt(),
                "超 1000 字应被拒");
        // 边界：恰好 1000 字应通过
        assertEquals(0, comment(token, postId, "好".repeat(1000), null).path("code").asInt(),
                "恰好 1000 字应通过（边界）");

        System.out.println("[cmt] ✅ 内容校验：空/空白/1001 字被拒，1000 字通过");
    }

    @Test
    @DisplayName("⭐ 评论限流：超过 30 条/小时返回 20001")
    void commentRateLimit() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论限流测试");

        for (int i = 1; i <= 30; i++) {
            assertEquals(0, comment(token, postId, "限流测试第 " + i + " 条", null).path("code").asInt(),
                    "第 " + i + " 条应成功");
        }

        JsonNode over = comment(token, postId, "第 31 条应被限流", null);
        assertEquals(20001, over.path("code").asInt(),
                "⭐ 第 31 条应返回 20001（30 条/小时）—— 评论比发帖宽松（互动行为），"
                        + "但仍需限制以防脚本刷评论。实际：" + over.path("code").asInt()
                        + "：" + over.path("message").asText());

        System.out.println("[cmt] ✅ 评论限流：前 30 条成功，第 31 条 → 20001");
    }
}
