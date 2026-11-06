package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 评论列表端到端验证 —— {@code GET /posts/{id}/comments}（《接口文档.md》3.5.2）。
 *
 * <p><b>本类覆盖四条文档明确要求</b>：
 * <ol>
 *   <li><b>⭐⭐ 二级回复内嵌，且每个父评论最多 3 条</b> ——
 *       造 5 条回复验证只返回 3 条（且是<b>正序的前 3 条</b>）</li>
 *   <li><b>⭐ 时间正序</b>（评论区是对话，与首页倒序相反）</li>
 *   <li><b>⭐⭐ {@code isAuthor} 标记楼主</b>（BR-042）——
 *       且要验证"楼主不会因为评论就变成另一个人"</li>
 *   <li><b>⭐⭐ 可见性：待审评论只对作者可见</b> ——
 *       否则作者看不到自己刚发的评论，会以为发丢了、反复重发</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class CommentListApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000081";
    private static final String PHONE_B = "13990000082";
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

    private Long comment(String token, Long postId, String content, Long parentId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        if (parentId != null) {
            body.put("parentId", parentId);
        }
        JsonNode r = parse(mockMvc.perform(post("/posts/" + postId + "/comments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "评论失败：" + r);
        return r.path("data").path("commentId").asLong();
    }

    /** 取评论列表（token 可为 null = 游客） */
    private JsonNode list(String token, Long postId, Long cursor, Integer size) throws Exception {
        var req = get("/posts/" + postId + "/comments");
        if (cursor != null) {
            req = req.param("cursor", String.valueOf(cursor));
        }
        if (size != null) {
            req = req.param("size", String.valueOf(size));
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<Long> topIdsOf(JsonNode res) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : res.path("data").path("list")) {
            ids.add(item.path("commentId").asLong());
        }
        return ids;
    }

    private JsonNode topItemOf(JsonNode res, Long commentId) {
        for (JsonNode item : res.path("data").path("list")) {
            if (item.path("commentId").asLong() == commentId) {
                return item;
            }
        }
        return null;
    }

    // ==================================================================================
    //  ⭐⭐ 二级回复内嵌 + 最多 3 条
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 回复内嵌在父评论里（最多 3 条，取正序前 3 条）")
    void repliesAreEmbeddedAndCappedAtThree() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "回复内嵌测试帖");

        Long parent = comment(tokenB, postId, "一级评论", null);
        // 造 5 条回复
        List<Long> replyIds = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            replyIds.add(comment(tokenA, postId, "回复 " + i, parent));
        }

        JsonNode res = list(tokenB, postId, null, null);
        JsonNode item = topItemOf(res, parent);
        assertNotNull(item, "应能找到一级评论");

        JsonNode replies = item.path("replies");
        assertEquals(3, replies.size(),
                "⭐⭐ 每个一级评论最多内嵌 3 条回复（文档规定）—— 内嵌的代价是单页数据量偏大，"
                        + "一页 10 条评论若各带 50 条回复，响应就有 500 条。"
                        + "限制 3 条让响应体大小可预期。实际：" + replies.size() + " 条");

        // ⭐ 应该是"正序的前 3 条"（回复 1/2/3），而不是"最后 3 条"（回复 3/4/5）
        assertEquals("回复 1", replies.get(0).path("content").asText(),
                "⭐⭐ 取的应是按创建时间**正序的前 3 条**（最早的 3 条）—— "
                        + "这样用户看到的是'这条评论下对话的开头'，读起来连贯；"
                        + "若取时间上最后 3 条，会看到一段没有前文的对话。实际首条："
                        + replies.get(0).path("content").asText());
        assertEquals("回复 3", replies.get(2).path("content").asText(),
                "第 3 条应是「回复 3」，实际：" + replies.get(2).path("content").asText());

        System.out.println("[clist] ✅ 回复内嵌且限 3 条（正序前 3 条：回复 1/2/3）");
    }

    @Test
    @DisplayName("⭐ 无回复时 replies 是空数组（不是 null）")
    void repliesIsEmptyArrayWhenNoReplies() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "无回复测试帖");
        Long c = comment(token, postId, "一条没有回复的评论", null);

        JsonNode replies = topItemOf(list(token, postId, null, null), c).path("replies");
        assertTrue(replies.isArray(), "replies 应是数组（前端可直接 v-for，不用判空）");
        assertEquals(0, replies.size(), "无回复时应是空数组");

        System.out.println("[clist] ✅ 无回复 → replies = []");
    }

    @Test
    @DisplayName("⭐⭐ 回复里带 replyToName（@ 的对象，匿名昵称）")
    void repliesCarryReplyToName() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "replyToName 测试帖");

        Long parent = comment(tokenB, postId, "B 的一级评论", null);
        comment(tokenA, postId, "A 的回复", parent);

        JsonNode res = list(tokenA, postId, null, null);
        JsonNode item = topItemOf(res, parent);
        String parentName = item.path("displayName").asText();
        JsonNode reply = item.path("replies").get(0);

        assertEquals(parentName, reply.path("replyToName").asText(),
                "⭐⭐ replyToName 应是被回复者（父评论作者）的昵称 —— "
                        + "它是**匿名昵称**（BR-071），绝不是真实姓名。实际："
                        + reply.path("replyToName").asText() + " vs 父评论昵称 " + parentName);

        // ⚠️ 正文里**不含** @ 前缀 —— 那是前端拼接的
        assertEquals("A 的回复", reply.path("content").asText(),
                "⭐ 服务端只返回正文与 replyToName，**不含 @ 前缀** —— "
                        + "展示形式（@名字 / 回复 名字：）留给前端。"
                        + "把展示形式放服务端会导致改文案要动接口、多端各自不一致。实际："
                        + reply.path("content").asText());

        System.out.println("[clist] ✅ replyToName =「" + parentName + "」，正文不含 @ 前缀");
    }

    // ==================================================================================
    //  ⭐ 正序与分页
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 一级评论按时间**正序**（与首页信息流倒序相反）")
    void topCommentsAreAscending() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "正序测试帖");

        List<Long> expected = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            expected.add(comment(token, postId, "第 " + i + " 条评论", null));
        }

        List<Long> actual = topIdsOf(list(token, postId, null, null));

        assertEquals(expected, actual,
                "⭐⭐ 一级评论必须按**时间正序**（ID 升序）—— 评论区是对话，正序才读得通；"
                        + "这与首页信息流的倒序相反。期望 " + expected + "，实际 " + actual);

        System.out.println("[clist] ✅ 一级评论正序：" + actual);
    }

    @Test
    @DisplayName("⭐ 游标分页：多页取完不重不漏")
    void paginationWorks() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "评论分页测试帖");
        Set<Long> expected = new HashSet<>();
        for (int i = 1; i <= 7; i++) {
            expected.add(comment(token, postId, "分页评论 " + i, null));
        }

        Set<Long> collected = new HashSet<>();
        List<Long> order = new ArrayList<>();
        Long cursor = null;
        int pages = 0;
        while (pages < 15) {
            JsonNode res = list(token, postId, cursor, 3);
            List<Long> ids = topIdsOf(res);
            collected.addAll(ids);
            order.addAll(ids);
            pages++;
            if (!res.path("data").path("hasMore").asBoolean()) {
                break;
            }
            cursor = res.path("data").path("nextCursor").asLong();
        }

        assertEquals(expected, collected, "⭐ 分页应取到全部 7 条，期望 " + expected + "，实际 " + collected);
        assertEquals(order.size(), new HashSet<>(order).size(), "不应有重复");
        // ⭐ 跨页也应保持正序
        List<Long> sorted = new ArrayList<>(order);
        sorted.sort(Long::compareTo);
        assertEquals(sorted, order, "⭐ 跨页的顺序也必须是正序");

        System.out.println("[clist] ✅ 游标分页：" + pages + " 页取到全部 7 条，不重不漏且跨页正序");
    }

    @Test
    @DisplayName("⭐ 空评论列表：返回空数组且 hasMore=false")
    void emptyList() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "无评论的帖子");

        JsonNode res = list(token, postId, null, null);
        assertEquals(0, res.path("code").asInt());
        assertEquals(0, res.path("data").path("list").size(), "应返回空数组");
        assertFalse(res.path("data").path("hasMore").asBoolean(), "hasMore 应为 false");

        System.out.println("[clist] ✅ 无评论 → list=[] / hasMore=false");
    }

    // ==================================================================================
    //  ⭐⭐ isAuthor 标记楼主（BR-042）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ isAuthor：楼主的评论标 true，他人的标 false")
    void isAuthorMarksPostOwner() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "楼主标记测试帖");

        Long commentOfA = comment(tokenA, postId, "楼主自己的评论", null);
        Long commentOfB = comment(tokenB, postId, "他人的评论", null);

        JsonNode res = list(tokenB, postId, null, null);

        assertTrue(topItemOf(res, commentOfA).path("isAuthor").asBoolean(),
                "⭐⭐ 楼主发的评论应标记 isAuthor=true（BR-042：评论区给楼主打标签）。"
                        + "判定依据是'评论的身份是否就是帖子的身份'，不做任何 userId 反查。");
        assertFalse(topItemOf(res, commentOfB).path("isAuthor").asBoolean(),
                "他人的评论应标记 isAuthor=false");

        System.out.println("[clist] ✅ isAuthor：楼主 true / 他人 false");
    }

    @Test
    @DisplayName("⭐⭐ 楼主用同一身份评论（不会因为评论而变成另一个人）")
    void authorKeepsSameIdentityInComments() throws Exception {
        String tokenA = register(PHONE_A);
        Long postId = createPost(tokenA, "楼主身份一致性测试");

        // 帖子的昵称
        String postName = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk()).andReturn()).path("data").path("displayName").asText();

        // 楼主评论两次
        Long c1 = comment(tokenA, postId, "楼主评论 1", null);
        Long c2 = comment(tokenA, postId, "楼主评论 2", null);

        JsonNode res = list(tokenA, postId, null, null);
        assertEquals(postName, topItemOf(res, c1).path("displayName").asText(),
                "⭐⭐ 楼主评论时的昵称应与**发帖时相同** —— 否则读者会看到楼主在评论区"
                        + "自称另一个名字，身份体系就乱了。发帖昵称=" + postName);
        assertEquals(postName, topItemOf(res, c2).path("displayName").asText(),
                "楼主第二次评论也应相同");

        System.out.println("[clist] ✅ 楼主身份一致：发帖与评论昵称均为「" + postName + "」");
    }

    // ==================================================================================
    //  ⭐⭐ 可见性
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 待审评论：作者可见（否则会以为发丢了），他人不可见")
    void pendingCommentVisibility() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "待审评论可见性测试");

        // A 发一条 intercept 级评论 → pending
        Long pendingId = comment(tokenA, postId, "你这个人真是个废物", null);
        assertEquals("pending", commentMapper.selectById(pendingId).getStatus(), "该评论应为待审");

        // ⭐⭐ 作者本人能看到
        List<Long> mine = topIdsOf(list(tokenA, postId, null, null));
        assertTrue(mine.contains(pendingId),
                "⭐⭐⭐ 作者必须能看到自己刚发的待审评论 —— "
                        + "否则用户会以为评论发丢了，**反复重发**（产生更多待审内容）。"
                        + "his own pending comment。实际：" + mine);

        // 他人看不到
        List<Long> others = topIdsOf(list(tokenB, postId, null, null));
        assertFalse(others.contains(pendingId),
                "⭐⭐ 他人不该看到待审评论 —— 与待审帖子同理：待审内容提前曝光是治理事故。"
                        + "实际：" + others);

        // 游客也看不到
        List<Long> guest = topIdsOf(list(null, postId, null, null));
        assertFalse(guest.contains(pendingId), "游客同样不该看到待审评论，实际：" + guest);

        System.out.println("[clist] ✅ 待审评论：作者可见 / 他人与游客不可见");
    }

    @Test
    @DisplayName("⭐⭐ 待审的**回复**同样只对作者可见")
    void pendingReplyVisibility() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "待审回复可见性测试");

        Long parent = comment(tokenB, postId, "一级评论", null);
        // A 发一条待审回复
        Long pendingReply = comment(tokenA, postId, "你这个人真是个废物", parent);
        assertEquals("pending", commentMapper.selectById(pendingReply).getStatus());

        // B（一级评论作者）看不到 A 的待审回复
        JsonNode forB = list(tokenB, postId, null, null);
        JsonNode itemForB = topItemOf(forB, parent);
        assertEquals(0, itemForB.path("replies").size(),
                "⭐ 他人不该看到待审回复。实际回复数：" + itemForB.path("replies").size());

        // A（回复作者）能看到
        JsonNode forA = list(tokenA, postId, null, null);
        JsonNode itemForA = topItemOf(forA, parent);
        assertEquals(1, itemForA.path("replies").size(),
                "⭐⭐ 回复的作者应能看到自己的待审回复。实际：" + itemForA.path("replies").size());

        System.out.println("[clist] ✅ 待审回复：作者可见（1 条）/ 他人不可见（0 条）");
    }

    @Test
    @DisplayName("⭐⭐ 已删除的评论不出现（逻辑删除生效）")
    void deletedCommentIsHidden() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "已删除评论测试");

        Long keep = comment(token, postId, "保留的评论", null);
        Long removed = comment(token, postId, "将被删除的评论", null);

        // 直接软删除（删除接口是 3.5.3，后续任务）
        jdbcTemplate.update("UPDATE comment SET status='deleted', deleted_at=NOW() WHERE id = ?", removed);

        List<Long> ids = topIdsOf(list(token, postId, null, null));
        assertTrue(ids.contains(keep), "保留的评论应出现");
        assertFalse(ids.contains(removed),
                "⭐⭐ 已删除的评论不该出现在列表里（@TableLogic 自动过滤）。实际：" + ids);

        System.out.println("[clist] ✅ 已删除评论不出现（保留的仍在）");
    }

    @Test
    @DisplayName("⭐⭐ 删掉一条回复，同一条评论下的其它回复照常显示（不整段消失）")
    void deletingOneReplyDoesNotHideSiblings() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "回复独立性测试");

        Long parent = comment(token, postId, "一级评论", null);
        Long r1 = comment(token, postId, "回复一", parent);
        Long r2 = comment(token, postId, "回复二", parent);
        Long r3 = comment(token, postId, "回复三", parent);

        // 删掉中间的 r2
        jdbcTemplate.update("UPDATE comment SET status='deleted', deleted_at=NOW() WHERE id = ?", r2);

        JsonNode replies = topItemOf(list(token, postId, null, null), parent).path("replies");
        assertEquals(2, replies.size(),
                "⭐⭐ 删掉一条回复后，其余回复应照常显示（2 条）—— "
                        + "若整段消失，用户会觉得'我的讨论被删了'。实际：" + replies.size() + " 条");
        assertEquals("回复一", replies.get(0).path("content").asText());
        assertEquals("回复三", replies.get(1).path("content").asText());

        System.out.println("[clist] ✅ 删一条回复不影响同组其它回复（仍有 2 条）");
    }

    @Test
    @DisplayName("⭐⭐ 楼主身份不会被评论数量改变（isAuthor 只认身份，不认先后）")
    void isAuthorIsIdentityBasedNotOrderBased() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenB, "B 是楼主");

        // B（楼主）先评论，A（他人）后评论
        Long bComment = comment(tokenB, postId, "楼主先说话", null);
        Long aComment = comment(tokenA, postId, "他人后说话", null);

        JsonNode res = list(tokenA, postId, null, null);
        assertTrue(topItemOf(res, bComment).path("isAuthor").asBoolean(),
                "⭐ 楼主先发的评论应标 isAuthor=true");
        assertFalse(topItemOf(res, aComment).path("isAuthor").asBoolean(),
                "⭐ 他人后发的评论应标 isAuthor=false（与发言先后无关，只看身份）");

        System.out.println("[clist] ✅ isAuthor 基于身份而非发言顺序");
    }

    // ==================================================================================
    //  ⭐ 数据正确性
    // ==================================================================================

    @Test
    @DisplayName("⭐ likeCount 正确（含一级评论与回复各自的计数）")
    void likeCountIsCorrect() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "点赞数测试帖");

        Long parent = comment(tokenB, postId, "一级评论", null);
        Long reply = comment(tokenA, postId, "回复", parent);

        // 手工插点赞记录（点赞评论是后续任务）
        insertCommentLike(userIdOf(tokenA), parent);
        insertCommentLike(userIdOf(tokenB), parent);
        insertCommentLike(userIdOf(tokenA), reply);

        JsonNode item = topItemOf(list(tokenA, postId, null, null), parent);
        assertEquals(2, item.path("likeCount").asInt(),
                "⭐ 一级评论点赞数应为 2，实际：" + item.path("likeCount").asInt());
        assertEquals(1, item.path("replies").get(0).path("likeCount").asInt(),
                "⭐ 回复的点赞数应独立计数（1），实际："
                        + item.path("replies").get(0).path("likeCount").asInt());

        System.out.println("[clist] ✅ likeCount 正确：一级评论 2 / 回复 1");
    }

    @Test
    @DisplayName("⭐⭐ 出参字段齐全，且不含任何身份标识")
    void responseFieldsAreCompleteAndSafe() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "出参字段测试帖");

        Long parent = comment(tokenB, postId, "一级评论", null);
        comment(tokenA, postId, "回复", parent);

        JsonNode item = topItemOf(list(tokenA, postId, null, null), parent);

        for (String field : List.of("commentId", "displayName", "avatarSeed", "content",
                "isAuthor", "likeCount", "createdAt", "replies")) {
            assertTrue(item.has(field),
                    "⭐ 一级评论出参应含 " + field + "，实际：" + fieldNames(item));
        }
        JsonNode reply = item.path("replies").get(0);
        for (String field : List.of("commentId", "displayName", "avatarSeed", "content",
                "replyToName", "likeCount", "createdAt")) {
            assertTrue(reply.has(field),
                    "⭐ 回复出参应含 " + field + "，实际：" + fieldNames(reply));
        }
        // ⭐⭐⭐ 安全：绝不能出现身份字段
        for (String forbidden : List.of("userId", "anonymousIdentityId", "phone", "ip")) {
            assertFalse(item.has(forbidden),
                    "⭐⭐⭐ 评论出参绝不能含 " + forbidden + " —— anonymousIdentityId 尤其危险："
                            + "按它分组可把同一人的所有评论串成时间线。实际：" + fieldNames(item));
            assertFalse(reply.has(forbidden),
                    "⭐⭐⭐ 回复出参也绝不能含 " + forbidden + "，实际：" + fieldNames(reply));
        }
        // ⭐ 回复**不应**有 replies 字段（类型上就不可能三层）
        assertFalse(reply.has("replies"),
                "⭐⭐ 回复不应有 replies 字段 —— 3.5.1 在写入侧拦住了第三层，"
                        + "出参结构再从类型上排除它的可能（写侧与读侧各一道保险）。"
                        + "实际：" + fieldNames(reply));

        System.out.println("[clist] ✅ 出参字段齐全且无身份标识；回复无 replies 字段（类型上排除三层）");
    }

    @Test
    @DisplayName("⭐ 匿名昵称映射正确（批量查询不串号）")
    void displayNamesAreCorrectlyMapped() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "昵称映射测试帖");

        Long cA = comment(tokenA, postId, "A 的评论", null);
        Long cB = comment(tokenB, postId, "B 的评论", null);

        JsonNode res = list(tokenA, postId, null, null);
        String nameA = topItemOf(res, cA).path("displayName").asText();
        String nameB = topItemOf(res, cB).path("displayName").asText();

        assertNotNull(nameA, "A 的评论应有昵称");
        assertNotNull(nameB, "B 的评论应有昵称");
        assertFalse(nameA.equals(nameB),
                "⭐⭐ 不同用户的昵称应不同（本次：A=" + nameA + "，B=" + nameB + "）—— "
                        + "若相同，说明批量查询的身份映射串号了");
        // ⭐ 楼主（A）的评论昵称应与帖子昵称一致
        String postName = parse(mockMvc.perform(get("/posts/" + postId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk()).andReturn()).path("data").path("displayName").asText();
        assertEquals(postName, nameA, "⭐ 楼主的评论昵称应与帖子昵称一致");

        System.out.println("[clist] ✅ 昵称映射正确：楼主「" + nameA + "」/ 他人「" + nameB + "」");
    }

    private List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private void insertCommentLike(Long userId, Long commentId) {
        LikeRecord r = new LikeRecord();
        r.setUserId(userId);
        r.setTargetType("comment");
        r.setTargetId(commentId);
        r.setType("like");
        likeRecordMapper.insert(r);
    }

    // ==================================================================================
    //  ⭐ 权限与参数
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 帖子不可见时，评论列表也不可访问（防侧门）")
    void cannotListCommentsOfInvisiblePost() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        createPost(tokenA, "占位帖（创建身份）");

        // 造一条 self_only 的帖子
        Long uidA = userIdOf(tokenA);
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, uidA);
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, '仅自己可见的帖子', 'none', 'self_only', 86400, 0, 0, 0, 0)",
                SCHOOL, identityId);
        Long selfOnlyId = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ? AND content = '仅自己可见的帖子'",
                Long.class, SCHOOL);

        // 已销毁的帖子
        Long destroyedId = createPost(tokenA, "将被销毁的帖子");
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW() WHERE id = ?", destroyedId);

        try {
            assertEquals(20002, list(tokenB, selfOnlyId, null, null).path("code").asInt(),
                    "⭐⭐ 他人不该能翻到 self_only 帖子的评论 —— 否则等于用一个'侧门'"
                            + "绕过了详情页的可见性控制：帖子看不到，但评论能看到");
            assertEquals(20002, list(tokenA, destroyedId, null, null).path("code").asInt(),
                    "已销毁帖子的评论也不可访问");
            assertEquals(10004, list(tokenA, 999999999L, null, null).path("code").asInt(),
                    "不存在的帖子 → 10004");
            // 作者本人可以看自己的 self_only 帖子评论
            assertEquals(0, list(tokenA, selfOnlyId, null, null).path("code").asInt(),
                    "⭐ 作者本人可以看到自己的 self_only 帖子的评论");
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", selfOnlyId);
        }

        System.out.println("[clist] ✅ 帖子不可见时评论列表同样不可访问（防侧门）");
    }

    @Test
    @DisplayName("⭐ size / cursor 校验")
    void sizeAndCursorValidation() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "参数校验测试帖");

        assertEquals(10001, list(token, postId, null, 21).path("code").asInt(), "size=21 应被拒");
        assertEquals(10001, list(token, postId, null, 0).path("code").asInt(), "size=0 应被拒");
        assertEquals(10001, list(token, postId, 0L, null).path("code").asInt(), "cursor=0 应被拒");
        assertEquals(0, list(token, postId, null, 20).path("code").asInt(), "size=20 应通过");
        assertEquals(0, list(token, postId, null, null).path("code").asInt(), "不传 size 用默认值");

        System.out.println("[clist] ✅ size/cursor 校验：21/0/cursor=0 被拒，20 通过");
    }

    @Test
    @DisplayName("未登录也能看评论（公开接口）")
    void guestCanReadComments() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "游客可读测试帖");
        Long c = comment(token, postId, "一条公开评论", null);

        JsonNode res = list(null, postId, null, null);
        assertEquals(0, res.path("code").asInt(), "游客应能读评论列表");
        assertTrue(topIdsOf(res).contains(c), "游客应能看到公开评论");

        System.out.println("[clist] ✅ 游客可读评论（公开接口）");
    }
}
