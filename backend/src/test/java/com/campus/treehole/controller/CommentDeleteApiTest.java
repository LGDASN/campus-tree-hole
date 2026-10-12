package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 删除评论端到端验证 —— {@code DELETE /comments/{id}}（《接口文档.md》3.5.3）。
 *
 * <p><b>本类覆盖四条要点</b>：
 * <ol>
 *   <li><b>⭐⭐ 路由正确</b> —— 契约是 {@code DELETE /comments/{id}}（<b>不带 {@code /posts}</b>）。
 *       本类显式验证这个路径可用，以及错误的 {@code /posts/comments/{id}} 不可用</li>
 *   <li><b>⭐⭐ 删一级评论级联软删二级回复</b>（本项目在契约未明确处的取舍）</li>
 *   <li><b>⭐⭐ {@code comment_count} 精确递减</b>（减 1 + 级联回复数）</li>
 *   <li><b>⭐⭐ 记入操作日志</b>（FR-INT-005 要求"软删除，保留操作日志"）——
 *       且快照<b>不含评论正文</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class CommentDeleteApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000091";
    private static final String PHONE_B = "13990000092";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    void flushRateLimit() {
        // ⚠️ 评论限流是 30 条/小时，而本类 15 个测试方法**共用同一个手机号** ——
        //    累计评论数会超过 30，后面的测试就会拿到 20001 而静默失败。
        //    这里在每个测试开始前清掉限流键（cleanUp 里的清理只在"用户已存在"时生效，
        //    而首次运行时用户还不存在）。
        jdbcTemplate.queryForList("SELECT id FROM user WHERE phone LIKE ?", Long.class, P + "%")
                .forEach(uid -> cacheUtil.delete(CacheKeys.rateComment(uid)));
    }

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
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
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
        // ⚠️ 必须断言：否则底层异常会静默传递，后续断言报出的是"500"这种无信息的数字。
        //    本项目已因此浪费过一轮排查（见测试记录）。
        assertEquals(0, r.path("code").asInt(),
                "评论失败（内容=" + content + "）：" + r.path("code").asInt()
                        + "：" + r.path("message").asText());
        return r.path("data").path("commentId").asLong();
    }

    /** 按契约路径删除：DELETE /comments/{id} */
    private JsonNode deleteComment(String token, Long commentId) throws Exception {
        var req = delete("/comments/" + commentId);
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    /** 按**错误**路径删除（用于验证路由） */
    private JsonNode deleteByWrongPath(String token, Long commentId) throws Exception {
        var req = delete("/posts/comments/" + commentId);
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andReturn());
    }

    private JsonNode list(String token, Long postId) throws Exception {
        var req = get("/posts/" + postId + "/comments");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Comment dbComment(Long commentId) {
        // ⚠️ selectById 会被 @TableLogic 过滤掉已删除的，因此这里用 SQL 直查
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, post_id, parent_id, status, deleted_at FROM comment WHERE id = ?", commentId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        Comment c = new Comment();
        c.setId(((Number) row.get("id")).longValue());
        c.setStatus((String) row.get("status"));
        return c;
    }

    private Object deletedAtOf(Long commentId) {
        return jdbcTemplate.queryForObject(
                "SELECT deleted_at FROM comment WHERE id = ?", Object.class, commentId);
    }

    // ==================================================================================
    //  ⭐⭐ 路由正确性
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 契约路径 DELETE /comments/{id} 可用（不带 /posts 前缀）")
    void contractPathWorks() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "路由测试帖");
        Long c = comment(token, postId, "将被删除的评论", null);

        JsonNode res = deleteComment(token, c);

        assertEquals(0, res.path("code").asInt(),
                "⭐⭐⭐ 契约路径 DELETE /comments/{id} 必须可用 —— "
                        + "本类刻意不写类级 @RequestMapping，因为 Spring 会强制拼前缀，"
                        + "若保留 @RequestMapping(\"/posts\")，这个接口会变成 /posts/comments/{id}，"
                        + "**前端按契约调用直接 404，且从代码上看不出任何问题**。实际："
                        + res.path("code").asInt() + "：" + res.path("message").asText());
        assertEquals(c, res.path("data").path("commentId").asLong(), "应返回被删评论 ID");
        assertNotNull(res.path("data").path("deletedAt").asText(null), "应返回删除时间");

        System.out.println("[cdel] ✅ 契约路径 DELETE /comments/{id} 可用");
    }

    @Test
    @DisplayName("⭐⭐ 错误路径 /posts/comments/{id} 不可用（证明前缀确实被去掉）")
    void wrongPrefixedPathDoesNotWork() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "错误路径测试帖");
        Long c = comment(token, postId, "不会被删掉的评论", null);

        JsonNode res = deleteByWrongPath(token, c);

        // ⚠️ 这个路径不存在 → Spring 返回 404 或 405（被全局异常处理器包成 code=500）
        int code = res.path("code").asInt(-1);
        assertFalse(code == 0,
                "⭐⭐ /posts/comments/{id} 不该存在 —— 若它也能删成功，"
                        + "说明类级前缀没被真正去掉，那契约路径与实现路径就同时存在两套，"
                        + "将来会有人改错其中一个。实际返回：" + res);
        assertNull(deletedAtOf(c), "⭐ 评论不应被删除（走的是不存在的路径）");

        // ⭐ 而契约路径能删成功
        assertEquals(0, deleteComment(token, c).path("code").asInt(),
                "⭐ 契约路径应能删成功（与上面形成对照）");

        System.out.println("[cdel] ✅ 错误路径 /posts/comments/{id} 不存在；契约路径正常");
    }

    // ==================================================================================
    //  ⭐⭐ 级联删除
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 删一级评论会级联软删它的二级回复（并报告条数）")
    void deletingTopCommentCascadesToReplies() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "级联删除测试帖");

        Long parent = comment(tokenB, postId, "B 的一级评论", null);
        Long r1 = comment(tokenA, postId, "A 的回复 1", parent);
        Long r2 = comment(tokenA, postId, "A 的回复 2", parent);
        Long other = comment(tokenA, postId, "另一条独立的评论", null);

        JsonNode res = deleteComment(tokenB, parent);

        assertEquals(0, res.path("code").asInt(), "删除应成功：" + res);
        assertEquals(2, res.path("data").path("deletedReplyCount").asInt(),
                "⭐⭐ 应报告连带删除了 2 条回复 —— 若不返回这个数字，"
                        + "用户会以为「只删了我那一条」，而实际上别人的回复也一起消失了。"
                        + "实际：" + res.path("data").path("deletedReplyCount").asInt());

        // ⭐ 数据库层面：父与两条回复都被软删
        assertEquals("deleted", dbComment(parent).getStatus(), "父评论应被软删");
        assertNotNull(deletedAtOf(parent), "父评论 deleted_at 应被置上");
        assertEquals("deleted", dbComment(r1).getStatus(), "回复 1 应被级联软删");
        assertEquals("deleted", dbComment(r2).getStatus(), "回复 2 应被级联软删");
        // ⭐ 不相关的评论不受影响
        assertNull(deletedAtOf(other), "⭐ 另一条独立评论不该被牵连");

        System.out.println("[cdel] ✅ 级联删除：父评论 + 2 条回复被软删；独立评论未受影响");
    }

    @Test
    @DisplayName("⭐⭐ 删二级回复不牵连父评论（只有一级才级联）")
    void deletingReplyDoesNotAffectParent() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "删回复测试帖");

        Long parent = comment(token, postId, "一级评论", null);
        Long reply = comment(token, postId, "二级回复", parent);

        JsonNode res = deleteComment(token, reply);

        assertEquals(0, res.path("code").asInt());
        assertEquals(0, res.path("data").path("deletedReplyCount").asInt(),
                "⭐ 删二级回复时 deletedReplyCount 应为 0");
        assertNull(deletedAtOf(parent), "⭐⭐ 父评论不该被牵连 —— 级联只对一级评论生效");
        assertEquals("deleted", dbComment(reply).getStatus(), "回复本身应被软删");

        System.out.println("[cdel] ✅ 删二级回复：父评论完好，deletedReplyCount=0");
    }

    // ==================================================================================
    //  ⭐⭐ comment_count 精确递减
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ comment_count 精确递减（减 1 + 级联回复数）")
    void commentCountIsDecremented() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "计数递减测试帖");

        Long parent = comment(tokenB, postId, "一级评论", null);
        comment(tokenA, postId, "回复 1", parent);
        comment(tokenA, postId, "回复 2", parent);
        comment(tokenA, postId, "另一条评论", null);

        assertEquals(4, postMapper.selectById(postId).getCommentCount(), "初始应有 4 条（1 父 + 2 回复 + 1 独立）");

        // 删父评论（连带 2 条回复）→ 应减 3
        assertEquals(0, deleteComment(tokenB, parent).path("code").asInt());

        assertEquals(1, postMapper.selectById(postId).getCommentCount(),
                "⭐⭐ 删掉 1 条一级评论 + 2 条级联回复后，comment_count 应从 4 减到 1 —— "
                        + "若不递减，页面上会显示「4 条评论」而实际只剩 1 条，"
                        + "用户会以为评论被吞了。实际：" + postMapper.selectById(postId).getCommentCount());

        System.out.println("[cdel] ✅ comment_count 精确递减：4 → 1（减 1 + 2 条回复）");
    }

    @Test
    @DisplayName("⭐⭐⭐ 计数为 0 时扣减不会报错（无符号列下溢的真实陷阱）")
    void decrementDoesNotOverflowUnsigned() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "无符号下溢测试帖");
        Long c = comment(token, postId, "评论", null);

        // ⭐ 人为把计数归零（模拟冗余计数与真实评论数不一致的任何情况）
        jdbcTemplate.update("UPDATE post SET comment_count = 0 WHERE id = ?", postId);

        JsonNode res = deleteComment(token, c);

        assertEquals(0, res.path("code").asInt(),
                "⭐⭐⭐ 计数为 0 时删除评论**不能报错** —— comment_count 是 INT UNSIGNED，"
                        + "MySQL 在无符号列上减到负数会**在计算阶段直接抛 1690**："
                        + "「BIGINT UNSIGNED value is out of range in '(`post`.`comment_count` - 1)'」。"
                        + "而 GREATEST(comment_count - 1, 0) **来不及兜底**（它之后才求值）——"
                        + "结果是「想防的负数没防住，反而把一个原本能完成的删除变成了 500」。"
                        + "必须用 CASE WHEN comment_count >= N THEN ... ELSE 0 END。实际："
                        + res.path("code").asInt() + "：" + res.path("message").asText());
        assertEquals(0, postMapper.selectById(postId).getCommentCount(), "计数应停在 0，不为负");

        System.out.println("[cdel] ✅ 计数为 0 时扣减不报错（CASE 兜底生效，计数停在 0）");
    }

    @Test
    @DisplayName("⭐⭐ 级联扣减超过当前计数时也不报错（CASE 覆盖 N>1）")
    void cascadeDecrementOverflowGuarded() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "级联下溢测试帖");

        Long parent = comment(tokenB, postId, "一级评论", null);
        comment(tokenA, postId, "回复一", parent);
        comment(tokenA, postId, "回复二", parent);

        // ⭐ 把计数压到 1，而实际要扣 3（1 + 2 条级联回复）
        jdbcTemplate.update("UPDATE post SET comment_count = 1 WHERE id = ?", postId);

        JsonNode res = deleteComment(tokenB, parent);

        assertEquals(0, res.path("code").asInt(),
                "⭐⭐ 要扣减的数（1+2=3）大于当前计数（1）时也不能报错 —— "
                        + "GREATEST 写法在 N>1 时同样会先触发无符号下溢。实际："
                        + res.path("code").asInt() + "：" + res.path("message").asText());
        assertEquals(0, postMapper.selectById(postId).getCommentCount(), "计数应被夹到 0");

        System.out.println("[cdel] ✅ 级联扣减大于计数时不报错（CASE 覆盖 N>1，夹到 0）");
    }

    @Test
    @DisplayName("⭐ 连续删除多条评论时计数逐条归零（不会为负）")
    void commentCountNeverGoesNegative() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "负数兜底测试帖");

        Long c1 = comment(token, postId, "评论一", null);
        Long c2 = comment(token, postId, "评论二", null);
        assertEquals(2, postMapper.selectById(postId).getCommentCount());

        assertEquals(0, deleteComment(token, c1).path("code").asInt());
        assertEquals(1, postMapper.selectById(postId).getCommentCount(), "删一条后应为 1");

        assertEquals(0, deleteComment(token, c2).path("code").asInt());
        assertEquals(0, postMapper.selectById(postId).getCommentCount(),
                "⭐ 两条都删完应为 0（而不是负数）—— 计数一旦变负，"
                        + "前端会展示「−1 条评论」这种明显故障。实际："
                        + postMapper.selectById(postId).getCommentCount());

        System.out.println("[cdel] ✅ 连续删除计数逐条归零：2 → 1 → 0");
    }

    // ==================================================================================
    //  ⭐⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 不能删除他人的评论")
    void cannotDeleteOthersComment() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "权限测试帖");

        Long commentOfA = comment(tokenA, postId, "A 的评论", null);

        JsonNode res = deleteComment(tokenB, commentOfA);

        assertEquals(10003, res.path("code").asInt(),
                "⭐⭐ 删除他人评论应返回 10003 —— 只有评论者本人能删（FR-INT-005）。"
                        + "楼主删除他人评论是 FR-INT-006（P1），需要单独接口 + 操作日志，"
                        + "本接口不做。实际：" + res.path("code").asInt()
                        + "：" + res.path("message").asText());
        assertNull(deletedAtOf(commentOfA), "⭐ 他人评论不该被删除");
        assertEquals(1, postMapper.selectById(postId).getCommentCount(), "⭐ 计数不该变");

        System.out.println("[cdel] ✅ 删他人评论 → 10003，评论与计数均未变");
    }

    @Test
    @DisplayName("⭐ 未登录删除返回 10002")
    void requiresLogin() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "未登录删除测试");
        Long c = comment(token, postId, "评论", null);

        JsonNode res = deleteComment(null, c);

        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002，实际：" + res.path("code").asInt());
        assertNull(deletedAtOf(c), "评论不该被删除");

        System.out.println("[cdel] ✅ 未登录删除 → 10002");
    }

    @Test
    @DisplayName("⭐ 评论不存在 / 已删除 → 10004")
    void nonexistentOrAlreadyDeleted() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "重复删除测试帖");
        Long c = comment(token, postId, "只删一次的评论", null);

        assertEquals(0, deleteComment(token, c).path("code").asInt(), "首次删除应成功");
        assertEquals(10004, deleteComment(token, c).path("code").asInt(),
                "⭐ 重复删除应返回 10004（已删除的评论查不到）—— 不报错也不重复扣减计数");
        assertEquals(10004, deleteComment(token, 999999999L).path("code").asInt(),
                "不存在的评论 → 10004");

        System.out.println("[cdel] ✅ 重复删除/不存在的评论 → 10004");
    }

    // ==================================================================================
    //  ⭐ 软删除语义
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 软删除：物理行保留，deleted_at 被置上（供审核追溯）")
    void softDeleteKeepsPhysicalRow() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "软删除语义测试帖");
        Long c = comment(token, postId, "被软删的评论", null);

        assertEquals(0, deleteComment(token, c).path("code").asInt());

        // ⚠️ 关键：物理行必须还在（用于审核追溯）
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM comment WHERE id = ?", Integer.class, c);
        assertEquals(1, rows,
                "⭐⭐ 评论必须**物理保留**（软删除）—— 《数据库设计.md》第二章第 1 节："
                        + "帖子/评论一律软删除，不物理删。审核追溯需要看到「这里原本有什么」。");

        Comment db = dbComment(c);
        assertEquals("deleted", db.getStatus(),
                "⭐ status 也应置为 deleted —— 只改 deleted_at 会让两个字段互相矛盾");
        assertNotNull(deletedAtOf(c), "deleted_at 应被置上");

        System.out.println("[cdel] ✅ 软删除：物理行保留 + status=deleted + deleted_at 已置");
    }

    @Test
    @DisplayName("⭐⭐ 删除后不再出现在评论列表里")
    void deletedCommentDisappearsFromList() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "列表消失测试帖");

        Long keep = comment(token, postId, "保留的评论", null);
        Long remove = comment(token, postId, "将删除的评论", null);

        assertEquals(0, deleteComment(token, remove).path("code").asInt());

        List<Long> ids = new ArrayList<>();
        for (JsonNode item : list(token, postId).path("data").path("list")) {
            ids.add(item.path("commentId").asLong());
        }
        assertTrue(ids.contains(keep), "保留的评论应仍出现");
        assertFalse(ids.contains(remove), "⭐⭐ 已删除的评论不该出现。实际：" + ids);

        System.out.println("[cdel] ✅ 删除后从列表消失（保留的仍在）");
    }

    @Test
    @DisplayName("⭐⭐ 删掉一级评论后，它的回复也不在列表里（级联对读侧也生效）")
    void cascadeAlsoAffectsList() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long postId = createPost(tokenA, "级联读侧测试帖");

        Long parent = comment(tokenB, postId, "一级评论", null);
        comment(tokenA, postId, "回复一", parent);
        comment(tokenA, postId, "回复二", parent);
        Long independent = comment(tokenA, postId, "独立评论", null);

        assertEquals(0, deleteComment(tokenB, parent).path("code").asInt());

        List<Long> ids = new ArrayList<>();
        for (JsonNode item : list(tokenA, postId).path("data").path("list")) {
            ids.add(item.path("commentId").asLong());
        }
        assertFalse(ids.contains(parent), "被删的一级评论不该出现");
        assertEquals(List.of(independent), ids,
                "⭐⭐ 级联删除在**读侧**也应生效：父评论与其回复都不该出现。"
                        + "若只删父不删回复，列表里会出现「回复悬空」。实际：" + ids);

        System.out.println("[cdel] ✅ 级联在读侧生效：父 + 回复均不出现，仅剩独立评论");
    }

    // ==================================================================================
    //  ⭐⭐ 操作日志（FR-INT-005）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 删除评论记入操作日志（FR-INT-005 明确要求）")
    void operationLogIsWritten() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "操作日志测试帖");
        Long c = comment(token, postId, "会被记入日志的评论", null);

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", uid);
        assertEquals(0, deleteComment(token, c).path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, target_type, target_id, reason, operator_role, "
                        + "before_snapshot, after_snapshot FROM operation_log "
                        + "WHERE operator_id = ? AND action = 'DELETE_COMMENT'", uid);

        assertEquals(1, logs.size(),
                "⭐⭐⭐ 删除评论必须记入操作日志 —— FR-INT-005 明确规定"
                        + "「删除自己的评论 | P0 | 软删除，保留操作日志」。"
                        + "且 operation_log 建表注释里已预定义 action='DELETE_COMMENT'、"
                        + "target_type='comment'，说明设计时本就打算记录。实际日志数：" + logs.size());

        Map<String, Object> log = logs.get(0);
        assertEquals("comment", log.get("target_type"), "target_type 应为 comment");
        assertEquals(c, ((Number) log.get("target_id")).longValue(),
                "⭐⭐ target_id 必须指向被删的评论 —— 本接口返回 CommentDeleteResponse"
                        + "而非 Void 正是为了这个（切面从返回值取 target_id），"
                        + "否则日志的 target_id 是 null，审计时查不到「这条日志说的是哪条评论」"
                        + "（不报错，只是悄悄失去追溯能力）");
        assertNotNull(log.get("reason"), "reason 不可为空（operation_log.reason 是 NOT NULL）");
        assertNotNull(log.get("operator_role"), "operator_role 不可为空");
        assertEquals("user", log.get("operator_role"),
                "⭐ 普通用户操作的 operator_role 应为 user");

        System.out.println("[cdel] ✅ 操作日志已写入：action=DELETE_COMMENT, target=comment(" + c
                + "), operator_role=" + log.get("operator_role"));
    }

    @Test
    @DisplayName("⭐⭐⭐ 操作日志快照不含评论正文（否则「已删除」的内容会永久可读）")
    void operationLogSnapshotHasNoContent() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long postId = createPost(token, "快照隐私测试帖");

        String secret = "这是一段不该出现在审计日志里的私密内容甲";
        Long c = comment(token, postId, secret, null);

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", uid);
        assertEquals(0, deleteComment(token, c).path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT before_snapshot, after_snapshot FROM operation_log "
                        + "WHERE operator_id = ? AND action = 'DELETE_COMMENT'", uid);
        assertEquals(1, logs.size(), "应有 1 条日志");

        String after = String.valueOf(logs.get(0).get("after_snapshot"));
        String before = String.valueOf(logs.get(0).get("before_snapshot"));

        assertFalse(after.contains(secret) || before.contains(secret),
                "⭐⭐⭐ 操作日志快照**绝不能含评论正文** —— operation_log 是长期留存的审计表，"
                        + "把用户内容复制进去等于让「已删除」的内容永久可读，"
                        + "**软删除的隐私承诺会因此失效**。实际 after_snapshot=" + after
                        + "，before_snapshot=" + before);
        assertTrue(after.contains("deleted"),
                "⭐ 快照应记录「变更成了什么」（status=deleted），实际：" + after);

        System.out.println("[cdel] ✅ 操作日志快照不含正文，仅含变更字段：" + after);
    }

    @Test
    @DisplayName("⭐⭐ 删除失败时不产生操作日志（权限不足的情况）")
    void failedDeleteWritesNoLog() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long uidB = userIdOf(tokenB);
        Long postId = createPost(tokenA, "失败不记日志测试帖");
        Long commentOfA = comment(tokenA, postId, "A 的评论", null);

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", uidB);
        assertEquals(10003, deleteComment(tokenB, commentOfA).path("code").asInt());

        Integer logs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE operator_id = ? AND action = 'DELETE_COMMENT'",
                Integer.class, uidB);

        assertEquals(0, logs,
                "⭐⭐ 失败的操作**不产生日志** —— 本项目约定（《项目结构文档.md》）："
                        + "审计日志记录的是「实际发生了什么」，"
                        + "若失败的尝试也记，日志会被无效记录淹没，且会误导审计"
                        + "（看起来像「有人删了评论」，实际没删）。实际：" + logs);

        System.out.println("[cdel] ✅ 删除失败（10003）不产生操作日志");
    }
}
