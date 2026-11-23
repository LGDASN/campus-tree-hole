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
 * ⭐⭐ 我的评论（3.1.7）与我的收藏（3.1.8）的验证。
 *
 * <h2>本类守的五条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 我的评论必须带帖子摘要</b>（否则前端 N+1）</li>
 *   <li><b>⭐⭐⭐ 收藏游标是"收藏记录 ID"</b>（否则翻页重复/漏项）</li>
 *   <li><b>⭐⭐ 收藏过滤不可见帖子</b>（销毁/屏蔽/待审）</li>
 *   <li><b>⭐⭐ 只看得到自己的</b></li>
 *   <li><b>⭐ 帖子被删除时 post 为 null</b>（不伪造空对象）</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserCenterApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000311";
    private static final String PHONE_B = "13990000312";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String POST_PREFIX = "用户中心测试帖-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE content LIKE ?", Long.class, POST_PREFIX + "%");
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM like_record WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM ai_label WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM notification WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM comment WHERE anonymous_identity_id IN "
                    + "(SELECT id FROM anonymous_identity WHERE user_id = ?)", u.getId());
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String register(String phone) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
    }

    private Long createPost(String token, String suffix) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", POST_PREFIX + suffix + "：这是一段用于测试的帖子正文，"
                                        + "内容比较长以便验证摘要截断行为是否符合预期"))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private Long addComment(String token, Long postId, String content) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts/" + postId + "/comments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", content))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "评论失败：" + r);
        return r.path("data").path("commentId").asLong();
    }

    private void favorite(String token, Long postId) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts/" + postId + "/favorite")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "收藏失败：" + r);
    }

    private JsonNode myComments(String token, String... kv) throws Exception {
        var req = get("/user/comments");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode myFavorites(String token, String... kv) throws Exception {
        var req = get("/user/favorites");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode findComment(JsonNode res, Long commentId) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("commentId").asLong() == commentId) {
                return n;
            }
        }
        return null;
    }

    private JsonNode findPost(JsonNode res, Long postId) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("postId").asLong() == postId) {
                return n;
            }
        }
        return null;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 我的评论：必须带帖子摘要
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 我的评论带帖子摘要（30 字截断）+ 昵称 + parentId")
    void myCommentsCarryPostBrief() throws Exception {
        String a = register(PHONE_A);
        Long postId = createPost(a, "评论摘要");
        Long commentId = addComment(a, postId, "抱抱，期末周大家都这样，撑过去就好了");

        JsonNode res = myComments(a, "size", "10");
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        JsonNode item = findComment(res, commentId);
        assertNotNull(item, "应能查到我的评论：" + res);

        assertEquals("抱抱，期末周大家都这样，撑过去就好了", item.path("content").asText(),
                "⭐ 内容原文（自己的评论要能看清自己写了什么）");
        assertNotNull(item.path("displayName").asText(null), "⭐ 应带该帖内的匿名昵称");
        assertFalse(item.has("anonymousIdentityId"),
                "⭐⭐ 不能暴露 identityId —— 那是反查表的主键，拿到它就能跨帖关联同一个人");

        // ⭐⭐⭐ 帖子摘要
        JsonNode post = item.path("post");
        assertFalse(post.isNull() || post.isMissingNode(),
                "⭐⭐⭐ 必须带帖子摘要 —— 评论脱离上下文没有意义："
                        + "用户看到「抱抱，期末周大家都这样」想不起在回哪个帖。"
                        + "若只返回 postId，前端要为每条评论再发一次请求（典型 N+1）");
        assertEquals(postId, post.path("postId").asLong());
        String snippet = post.path("contentSnippet").asText();
        assertTrue(snippet.length() <= 31,
                "⭐⭐ 摘要应截断到 30 字（含省略号最多 31），实际长度：" + snippet.length());
        assertTrue(post.path("contentSnippet").asText().startsWith("用户中心测试帖-"),
                "⭐ 摘要应是帖子正文开头，实际：" + snippet);
        assertEquals("published", post.path("status").asText(),
                "⭐ **必须返回 post.status**：若原帖已销毁/屏蔽，前端要置灰且不可点击跳转，"
                        + "否则会跳到「内容已销毁」页面");

        System.out.println("[user-center] ✅ 我的评论：含摘要（" + snippet.length() + " 字）、"
                + "昵称、无 identityId");
    }

    @Test
    @DisplayName("⭐⭐ 原帖被屏蔽后，「我的评论」不再下发正文摘要（否则成了取被屏蔽内容的侧门）")
    void blockedPostSnippetIsMasked() throws Exception {
        String a = register(PHONE_A);
        Long postId = createPost(a, "随后会被屏蔽");
        Long commentId = addComment(a, postId, "这条评论属于一个随后被屏蔽的帖子");

        // 模拟审核处置：帖子被置为 blocked，并按 3.8.3 暂停 TTL
        jdbcTemplate.update("UPDATE post SET status='blocked', destroy_at=NULL WHERE id=?", postId);

        JsonNode res = myComments(a, "size", "10");
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        JsonNode item = findComment(res, commentId);
        assertNotNull(item, "评论仍要出现在「我的评论」里（用户得知道自己评论过），只是内容不可见");

        JsonNode post = item.path("post");
        assertEquals("blocked", post.path("status").asText(),
                "⭐ 必须把原帖状态给前端 —— 前端据此置灰且禁止跳转");
        assertTrue(post.path("contentSnippet").isNull() || post.path("contentSnippet").isMissingNode(),
                "⭐⭐ 被屏蔽帖的正文摘要不得下发 —— 摘要就是正文（截断 30 字），"
                        + "否则所有评论过它的人仍能读到开头，等于绕开可见性控制：" + post);

        // 用例内自洽：恢复为公开（cleanUp 也会按内容前缀清理）
        jdbcTemplate.update("UPDATE post SET status='published' WHERE id=?", postId);

        System.out.println("[user-center] ✅ 屏蔽帖的评论摘要已脱敏（status=blocked，snippet=null）");
    }

    @Test
    @DisplayName("⭐⭐ 删帖会连带隐藏评论 → 该评论不再出现在「我的评论」")
    void commentsHiddenWhenPostDeleted() throws Exception {
        String a = register(PHONE_A);
        Long postId = createPost(a, "删帖");
        Long commentId = addComment(a, postId, "这条评论的帖子会被删掉");

        // ⭐ 删除帖子（逻辑删除）
        JsonNode del = parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/posts/" + postId)
                                .header("Authorization", "Bearer " + a))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, del.path("code").asInt(), "删帖应成功：" + del);

        // ⭐⭐ 真实行为：deletePost 会级联 commentMapper.softDeleteByPostId(postId)，
        //    评论被**软删除**（保留记录供审核追溯），因此不再出现在「我的评论」里。
        //    ⚠️ 本类第一版断言"评论仍应出现"，那是**我的臆想**，不是本项目的行为。
        assertNull(findComment(myComments(a, "size", "10"), commentId),
                "⭐⭐ 删帖后评论应一并从「我的评论」消失 —— "
                        + "否则用户点进去会看到一个不存在的帖子，"
                        + "而且他明明已经删掉了整个帖子");

        // ⭐ 但记录仍在库里（供审核追溯），只是 deleted_at 有值
        Integer stillInDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM comment WHERE id = ? AND deleted_at IS NOT NULL",
                Integer.class, commentId);
        assertEquals(1, stillInDb,
                "⭐⭐ 评论是**软删除**：记录保留（审核追溯需要），只是列表不再展示");

        System.out.println("[user-center] ✅ 删帖级联：评论从列表消失，但库中保留（软删除）");
    }

    @Test
    @DisplayName("⭐⭐ 评论悬空（帖子行被硬删）时 post 为 null，不伪造空对象")
    void orphanCommentHasNullPostBrief() throws Exception {
        String a = register(PHONE_A);
        Long postId = createPost(a, "悬空");
        Long commentId = addComment(a, postId, "帖子行被硬删后，这条评论就悬空了");

        // ⭐ 用 SQL 直接硬删帖子行（模拟数据修复/异常场景），评论保留
        jdbcTemplate.update("DELETE FROM post WHERE id = ?", postId);

        JsonNode item = findComment(myComments(a, "size", "10"), commentId);
        assertNotNull(item, "⭐ 评论行还在（deleted_at 为 NULL）→ 应出现在列表");
        JsonNode post = item.path("post");
        assertTrue(post.isNull() || post.isMissingNode(),
                "⭐⭐ post 应为 null —— **不要为了「数据完整」伪造空帖子对象**："
                        + "那会让前端无法区分「帖子还在但内容为空」与「帖子没了」。"
                        + "实际：" + post);

        System.out.println("[user-center] ✅ 悬空评论：post=null（防御分支生效）");
    }

    // ==================================================================================
    //  ⭐⭐ 我的收藏
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 我的收藏返回帖子卡片（含 liked/favorited）")
    void myFavoritesReturnsCards() throws Exception {
        String a = register(PHONE_A);
        Long b1 = createPost(a, "收藏1");
        Long b2 = createPost(a, "收藏2");
        String b = register(PHONE_B);
        favorite(b, b1);
        favorite(b, b2);

        JsonNode res = myFavorites(b, "size", "10");
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);
        assertEquals(2, res.path("data").path("list").size(),
                "⭐⭐ 应返回收藏过的 2 条帖子。实际：" + res.path("data").path("list").size());

        JsonNode item = findPost(res, b1);
        assertNotNull(item);
        assertEquals(Boolean.TRUE, item.path("favorited").asBoolean(),
                "⭐ favorited 恒为 true（能出现在这里就说明已收藏）—— "
                        + "返回它是为了与首页卡片结构一致，前端可复用同一个 PostCard 组件");
        assertEquals(Boolean.FALSE, item.path("liked").asBoolean(),
                "⭐⭐ liked 应如实反映：这里只收藏没点赞 → false"
                        + "（「收藏了但没点赞」是很常见的情况，不能一律返回 true）");
        assertNotNull(item.path("displayName").asText(null), "⭐ 应带匿名昵称");

        System.out.println("[user-center] ✅ 我的收藏：2 条卡片，liked=false / favorited=true");
    }

    @Test
    @DisplayName("⭐⭐⭐ 收藏游标是「收藏记录 ID」：最近的排前面，翻页不重不漏")
    void favoriteCursorUsesRecordId() throws Exception {
        String author = register(PHONE_A);
        List<Long> posts = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            posts.add(createPost(author, "游标" + i));
        }
        String b = register(PHONE_B);
        // ⭐ 依次收藏 1、2、3
        for (Long pid : posts) {
            favorite(b, pid);
        }

        JsonNode page1 = myFavorites(b, "size", "2");
        JsonNode list1 = page1.path("data").path("list");
        assertEquals(2, list1.size(), "第一页 2 条");
        // ⭐⭐⭐ 最近收藏的排前面 → 第三帖在最前
        assertEquals(posts.get(2), list1.get(0).path("postId").asLong(),
                "⭐⭐⭐ **最近收藏的排前面** —— 用户的心理预期不是「最新的帖子排前面」，"
                        + "而是「我刚收藏的那条排前面」。实际第一条：" + list1.get(0).path("postId").asLong()
                        + "，期望：" + posts.get(2));

        long cursor = page1.path("data").path("nextCursor").asLong();
        assertTrue(cursor > 0, "应返回 nextCursor");
        assertTrue(page1.path("data").path("hasMore").asBoolean(), "应有更多");

        JsonNode page2 = myFavorites(b, "size", "2", "cursor", String.valueOf(cursor));
        JsonNode list2 = page2.path("data").path("list");
        assertEquals(1, list2.size(), "第二页 1 条");

        // ⭐ 不重不漏
        List<Long> ids = new ArrayList<>();
        list1.forEach(n -> ids.add(n.path("postId").asLong()));
        list2.forEach(n -> ids.add(n.path("postId").asLong()));
        assertEquals(3, ids.stream().distinct().count(),
                "⭐⭐ 翻页必须不重不漏（若用 post.id 作游标，「收藏时间顺序」与"
                        + "「游标顺序」不一致，会出现重复或漏项 —— 而这种 bug 只在翻页时出现）"
                        + "。实际：" + ids);

        System.out.println("[user-center] ✅ 游标：按收藏倒序，两页共 " + ids + "（不重不漏）");
    }

    @Test
    @DisplayName("⭐⭐ 收藏过滤不可见帖子（销毁 / 屏蔽）")
    void favoritesFilterInvisiblePosts() throws Exception {
        String author = register(PHONE_A);
        Long normal = createPost(author, "正常");
        Long destroyed = createPost(author, "已销毁");
        Long blocked = createPost(author, "已屏蔽");

        String b = register(PHONE_B);
        favorite(b, normal);
        favorite(b, destroyed);
        favorite(b, blocked);

        // ⭐ 直接改状态，模拟"收藏后帖子被销毁/屏蔽"
        jdbcTemplate.update("UPDATE post SET status = 'destroyed' WHERE id = ?", destroyed);
        jdbcTemplate.update("UPDATE post SET status = 'blocked' WHERE id = ?", blocked);

        JsonNode res = myFavorites(b, "size", "10");
        assertNotNull(findPost(res, normal), "⭐ 正常的应保留");
        assertNull(findPost(res, destroyed),
                "⭐⭐ 已销毁的帖子**不该出现在收藏列表** —— 否则用户点进去看到空白页。"
                        + "文档建议「实现为过滤掉，前端无需特殊处理」");
        assertNull(findPost(res, blocked), "⭐⭐ 已屏蔽的帖子同样应过滤");

        System.out.println("[user-center] ✅ 收藏过滤：销毁/屏蔽被剔除，正常保留");
    }

    // ==================================================================================
    //  ⭐⭐ 只看得到自己的
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只看得到自己的评论与收藏（横向隔离）")
    void onlySeesOwnData() throws Exception {
        String a = register(PHONE_A);
        String b = register(PHONE_B);
        Long postId = createPost(a, "隔离");
        Long commentA = addComment(a, postId, "这是 A 的评论");
        favorite(a, postId);

        // ⭐ B 的列表里不该有 A 的评论
        JsonNode bComments = myComments(b, "size", "10");
        assertNull(findComment(bComments, commentA),
                "⭐⭐ B 看不到 A 的评论 —— 身份来自登录态，接口不存在「查别人」的可能");
        assertNull(findPost(myFavorites(b, "size", "10"), postId),
                "⭐⭐ B 没收藏过，列表应为空");

        // ⭐ A 自己能查到
        assertNotNull(findComment(myComments(a, "size", "10"), commentA));
        assertNotNull(findPost(myFavorites(a, "size", "10"), postId));

        System.out.println("[user-center] ✅ 隔离：B 看不到 A 的评论与收藏");
    }

    @Test
    @DisplayName("⭐⭐ 未登录 → 10002")
    void requiresLogin() throws Exception {
        assertEquals(10002, myComments(null).path("code").asInt(), "我的评论必须登录");
        assertEquals(10002, myFavorites(null).path("code").asInt(), "我的收藏必须登录");
        System.out.println("[user-center] ✅ 未登录 10002（两个接口）");
    }

    @Test
    @DisplayName("⭐ 空数据返回空游标结构（不是报错）")
    void emptyData() throws Exception {
        String a = register(PHONE_A);

        JsonNode c = myComments(a);
        assertEquals(0, c.path("code").asInt(), "我的评论应成功：" + c);
        assertEquals(0, c.path("data").path("list").size(), "新用户没有评论 → 空列表");
        assertFalse(c.path("data").path("hasMore").asBoolean(), "空列表 hasMore 应为 false");

        JsonNode f = myFavorites(a);
        assertEquals(0, f.path("code").asInt());
        assertEquals(0, f.path("data").path("list").size());

        System.out.println("[user-center] ✅ 空数据：两个接口均返回空列表（非报错）");
    }
}
