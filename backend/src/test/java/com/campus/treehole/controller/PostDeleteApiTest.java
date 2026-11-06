package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.CommentMapper;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 删除树洞端到端验证 —— {@code DELETE /posts/{id}}（《接口文档.md》3.4.3）。
 *
 * <p><b>本类的核心是"软删除"这件事必须真的是软的</b>：
 * 接口返回成功是容易的，难的是<b>数据库里真的留着记录、只是不再展示</b>。
 * 因此本类的断言大量直接查库（甚至用 {@code JdbcTemplate} 绕过
 * {@code @TableLogic} 的自动过滤去看"物理行还在不在"）。
 *
 * <p><b>⭐ 三个最容易做错的点</b>：
 * <ol>
 *   <li><b>把"软删除"做成了"物理删除"</b> —— 接口表现完全一样，
 *       但审核证据没了、旧链接变成 404。只有查库能发现</li>
 *   <li><b>只改 {@code deleted_at} 不改 {@code status}</b> ——
 *       同一行里 {@code status='published'} 与 {@code deleted_at=<时间>} 互相矛盾</li>
 *   <li><b>忘了释放图片</b> —— 帖子删了，图还挂在公网 {@code /uploads/**} 上，
 *       而且孤儿清理永远不回收它</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostDeleteApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private PostImageMapper postImageMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private UploadRecordMapper uploadRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000021";
    private static final String PHONE_B = "13990000022";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            // ⚠️ 必须用 JdbcTemplate 物理删除：post/comment 都有 @TableLogic，
            //    用 MyBatis-Plus 的 delete 只会软删除，测试数据会越积越多
            List<Long> postIds = jdbcTemplate.queryForList(
                    "SELECT p.id FROM post p JOIN anonymous_identity ai ON p.anonymous_identity_id = ai.id "
                            + "WHERE ai.user_id = ?", Long.class, u.getId());
            for (Long pid : postIds) {
                jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
                jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
                jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
                jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
            }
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
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", content))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private JsonNode deletePost(String token, Long postId) throws Exception {
        return parse(mockMvc.perform(delete("/posts/" + postId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String fakeUploadRecord(Long userId, String url) {
        UploadRecord r = new UploadRecord();
        r.setUserId(userId);
        r.setUrl(url);
        r.setThumbUrl(url.replace(".jpg", "_thumb.jpg"));
        r.setSizeBytes(555L);
        r.setMimeType("image/jpeg");
        r.setExifStripped(1);
        r.setReferenced(0);
        uploadRecordMapper.insert(r);
        return url;
    }

    /** 直接查库（绕过 @TableLogic），拿到帖子的物理行 */
    private Map<String, Object> rawPost(Long postId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, status, deleted_at, content FROM post WHERE id = ?", postId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 直接插一条评论（让"级联隐藏"有东西可隐藏） */
    private Long insertComment(Long postId, String content) {
        Post post = postMapper.selectById(postId);
        jdbcTemplate.update(
                "INSERT INTO comment (post_id, parent_id, anonymous_identity_id, content, status) "
                        + "VALUES (?, NULL, ?, ?, 'published')",
                postId, post.getAnonymousIdentityId(), content);
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM comment WHERE post_id = ?", Long.class, postId);
    }

    // ==================================================================================
    //  ⭐⭐ 核心：软删除必须真的是"软"的
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 软删除：接口成功，且**数据库里的物理行仍然存在**")
    void softDeleteKeepsPhysicalRow() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子即将被删除");

        assertNotNull(rawPost(postId), "删除前应有物理行");

        JsonNode res = deletePost(token, postId);
        assertEquals(0, res.path("code").asInt(), "删除应成功：" + res);
        assertTrue(res.path("data").isNull() || res.path("data").isMissingNode(),
                "删除成功时 data 应为 null（文档约定），实际：" + res.path("data"));

        // ⭐⭐ 最关键：物理行必须还在
        Map<String, Object> row = rawPost(postId);
        assertNotNull(row,
                "⭐⭐ 软删除**不能真的删掉那一行** —— 若物理行消失了，说明用了物理 DELETE。"
                        + "后果：① 审核证据没了（该帖可能正在被举报）；"
                        + "② 通知里指向该帖的链接会变成 404 而不是'内容已删除'");
        assertNotNull(row.get("deleted_at"),
                "⭐ deleted_at 必须被置上（这才是'软删除'的标记）");
        assertEquals("这条帖子即将被删除", row.get("content"),
                "⭐ 正文必须保留（软删除的语义是'不再展示'，不是'销毁'）");

        System.out.println("[del] ✅ 软删除：物理行保留，deleted_at 已置，正文完整");
    }

    @Test
    @DisplayName("⭐⭐ status 列必须同步改为 deleted（否则同一行两个字段互相矛盾）")
    void statusColumnIsAlsoUpdated() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "检查 status 列");

        assertEquals(PostStatus.PUBLISHED.getCode(), rawPost(postId).get("status"),
                "删除前 status 应为 published");

        deletePost(token, postId);

        Object rawStatus = rawPost(postId).get("status");
        assertEquals(PostStatus.DELETED.getCode(), String.valueOf(rawStatus),
                "⭐⭐ 删除后 status 列必须也是 'deleted' —— 若仍是 'published'，"
                        + "同一行里 status 说'已发布'、deleted_at 说'已删除'，**两个字段互相矛盾**。"
                        + "虽然 @TableLogic 能挡住查询，但任何直接读这张表的东西"
                        + "（DBA 排查、数据导出、忘了加过滤条件的统计 SQL）都会看到这条'已发布的帖子'。"
                        + "实际：" + rawStatus);

        System.out.println("[del] ✅ status 列同步改为 deleted（行自身自洽）");
    }

    @Test
    @DisplayName("⭐⭐ 删除后普通查询查不到（@TableLogic 生效）")
    void deletedPostIsInvisibleToNormalQuery() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "删除后不该再被查到");

        deletePost(token, postId);

        assertNull(postMapper.selectById(postId),
                "⭐ 删除后 selectById 必须返回 null（@TableLogic 自动追加 deleted_at IS NULL）—— "
                        + "这是'软删除'能生效的机制所在");
        assertEquals(0, postMapper.selectCount(new LambdaQueryWrapper<Post>().eq(Post::getId, postId)),
                "⭐ 计数查询同样要过滤掉已删除的帖子");

        System.out.println("[del] ✅ 删除后普通查询查不到（@TableLogic 生效）");
    }

    // ==================================================================================
    //  ⭐⭐ 级联隐藏评论
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 关联评论一并隐藏（软删除，记录保留）")
    void commentsAreSoftDeletedToo() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子有评论");

        Long c1 = insertComment(postId, "第一条评论");
        Long c2 = insertComment(postId, "第二条评论");
        assertEquals(2, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postId)), "应有 2 条可见评论");

        deletePost(token, postId);

        // ⭐ 评论必须"隐藏"
        assertEquals(0, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                        .eq(Comment::getPostId, postId)),
                "⭐⭐ 帖子删除后，它的评论必须一并隐藏 —— "
                        + "否则会形成'孤儿评论'（没有展示上下文）");

        // ⭐⭐ 但评论的**物理行必须保留**（供审核追溯）
        Integer physicalRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM comment WHERE post_id = ?", Integer.class, postId);
        assertEquals(2, physicalRows,
                "⭐⭐ 评论是**软删除**，物理行必须保留 2 条 —— 若为 0 说明做了物理删除，"
                        + "审核追溯时就没有证据了");

        // status 列也要同步
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM comment WHERE id = ?", String.class, c1);
        assertEquals("deleted", status,
                "⭐ 评论的 status 列也要同步改为 deleted（与帖子同理：行自身要自洽）");
        assertNotNull(jdbcTemplate.queryForObject(
                        "SELECT deleted_at FROM comment WHERE id = ?", Object.class, c2),
                "⭐ 两条评论的 deleted_at 都应被置上");

        System.out.println("[del] ✅ 级联隐藏评论：2 条均软删除（可见 0 条 / 物理 2 条 / status=deleted）");
    }

    @Test
    @DisplayName("⭐ 级联只影响本帖的评论（不误伤其它帖子）")
    void cascadeOnlyAffectsOwnComments() throws Exception {
        String token = register(PHONE_A);
        Long postA = createPost(token, "帖子 A");
        Long postB = createPost(token, "帖子 B");

        insertComment(postA, "A 的评论");
        Long commentOfB = insertComment(postB, "B 的评论");

        deletePost(token, postA);

        assertEquals(0, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postA)), "A 的评论应隐藏");
        assertEquals(1, commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                        .eq(Comment::getPostId, postB)),
                "⭐⭐ 级联删除的 WHERE 必须限定 post_id —— 否则删一个帖子会把**全站评论**都隐藏掉。"
                        + "这是本次实现最容易写错、后果最严重的地方。");
        assertNotNull(commentMapper.selectById(commentOfB), "B 的评论应仍可见");

        System.out.println("[del] ✅ 级联范围精确：只隐藏 A 的评论，B 的评论不受影响");
    }

    // ==================================================================================
    //  ⭐⭐ 图片释放
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 删帖释放图片：post_image 行删除 + upload_record.referenced 归零")
    void imagesAreReleased() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        String url = fakeUploadRecord(uid, "/uploads/2026/10/del0001.jpg");

        JsonNode created = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "带图的帖子", "images", List.of(url)))))
                .andExpect(status().isOk()).andReturn());
        Long postId = created.path("data").path("postId").asLong();

        assertEquals(1, uploadRecordMapper.selectOne(new LambdaQueryWrapper<UploadRecord>()
                .eq(UploadRecord::getUrl, url)).getReferenced(), "发帖后 referenced 应为 1");

        deletePost(token, postId);

        // ⭐ post_image 行应删除
        assertEquals(0, postImageMapper.selectCount(new LambdaQueryWrapper<PostImage>()
                        .eq(PostImage::getPostId, postId)),
                "⭐ 删帖后 post_image 关联行应删除 —— 留着它们会让孤儿清理任务"
                        + "永远认为图还在用");

        // ⭐⭐ referenced 必须归零
        assertEquals(0, uploadRecordMapper.selectOne(new LambdaQueryWrapper<UploadRecord>()
                        .eq(UploadRecord::getUrl, url)).getReferenced(),
                "⭐⭐ 删帖后必须把 upload_record.referenced 改回 0 —— 否则："
                        + "① 孤儿清理永远不回收这些文件（磁盘只增不减）；"
                        + "② 图片仍能通过 /uploads/** 静态路径被直接访问，"
                        + "**帖子删了图还挂在公网上**。而用户删帖的动机常常就是'不想让这张图继续存在'");

        System.out.println("[del] ✅ 图片已释放：post_image 行删除 + referenced 归零");
    }

    @Test
    @DisplayName("⭐ 无图帖子删除不报错")
    void deleteWithoutImagesIsFine() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "纯文字帖子");

        assertEquals(0, deletePost(token, postId).path("code").asInt(),
                "无图帖子删除应正常成功");

        System.out.println("[del] ✅ 无图帖子删除正常");
    }

    // ==================================================================================
    //  ⭐⭐ 错误场景：10004 与 20002 的区分
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 不存在的帖子 → 10004（不是 20002）")
    void nonexistentPostGives10004() throws Exception {
        String token = register(PHONE_A);

        JsonNode res = deletePost(token, 999999999L);

        assertEquals(10004, res.path("code").asInt(),
                "⭐⭐ 从未存在的帖子应返回 10004（查无记录）。"
                        + "若一律回 20002'内容已删除'，等于**确认了一个不存在的帖子'存在过'**。实际："
                        + res.path("code").asInt());

        System.out.println("[del] ✅ 不存在的帖子 → 10004");
    }

    @Test
    @DisplayName("⭐⭐ 重复删除 → 20002（已删除），而不是又成功一次")
    void doubleDeleteGives20002() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "删两次试试");

        assertEquals(0, deletePost(token, postId).path("code").asInt(), "第一次应成功");

        JsonNode second = deletePost(token, postId);
        assertEquals(20002, second.path("code").asInt(),
                "⭐⭐ 第二次删除应返回 20002'内容已删除'（文档明确要求），"
                        + "而不是再次返回成功。实际：" + second.path("code").asInt()
                        + "：" + second.path("message").asText());
        assertTrue(second.path("message").asText().contains("已删除"),
                "提示应说明已删除，实际：" + second.path("message").asText());

        System.out.println("[del] ✅ 重复删除 → 20002（" + second.path("message").asText() + "）");
    }

    @Test
    @DisplayName("⭐⭐ 已销毁的帖子 → 20002（不能删已销毁的）")
    void destroyedPostCannotBeDeleted() throws Exception {
        String token = register(PHONE_A);
        Long postId = createPost(token, "这条帖子会被 TTL 销毁");

        // 手工模拟 TTL 销毁（DestroyScanTask 是后续任务）
        jdbcTemplate.update("UPDATE post SET status='destroyed', destroyed_at=NOW() WHERE id = ?", postId);

        JsonNode res = deletePost(token, postId);
        assertEquals(20002, res.path("code").asInt(),
                "已销毁的帖子不能再删除，实际：" + res.path("code").asInt());

        // ⭐ 不应被"顺手删掉" —— 销毁的记录本身就是审计信息
        Map<String, Object> row = rawPost(postId);
        assertNotNull(row, "已销毁帖子的物理行不应消失");
        assertNull(row.get("deleted_at"),
                "⭐ 删除失败时不应留下 deleted_at —— 否则这条记录会同时是"
                        + "'destroyed' 与 'deleted'，状态语义混乱");

        System.out.println("[del] ✅ 已销毁的帖子不可删除 → 20002，且未留下 deleted_at");
    }

    // ==================================================================================
    //  ⭐ 归属校验
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 横向越权：不能删除别人的帖子 → 10003，且帖子未被删")
    void cannotDeleteOthersPost() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);

        Long postIdOfA = createPost(tokenA, "这是 A 的帖子，B 不能删");

        JsonNode res = deletePost(tokenB, postIdOfA);

        assertEquals(10003, res.path("code").asInt(),
                "⭐⭐ 非楼主删除必须返回 10003（横向越权防护）。实际：" + res.path("code").asInt());

        Map<String, Object> row = rawPost(postIdOfA);
        assertNull(row.get("deleted_at"),
                "⭐ 越权尝试后帖子必须**未被删除**（deleted_at 仍为 null）");
        assertNotNull(postMapper.selectById(postIdOfA), "帖子应仍可被正常查询到");

        System.out.println("[del] ✅ 横向越权被拒：B 删 A 的帖子 → 10003，帖子完好");
    }

    @Test
    @DisplayName("未登录删除返回 10002")
    void requiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(delete("/posts/1"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[del] ✅ 未登录删除 → 10002");
    }

    @Test
    @DisplayName("⭐⭐ 删除后出现在'我的树洞'里的数量减少（端到端确认过滤生效）")
    void deletedPostDisappearsFromMyPosts() throws Exception {
        String token = register(PHONE_A);
        Long keep = createPost(token, "保留的帖子");
        Long remove = createPost(token, "要删的帖子");

        assertEquals(2, myPostsCount(token), "应有 2 条");

        deletePost(token, remove);

        assertEquals(1, myPostsCount(token),
                "⭐⭐ 删除后'我的树洞'应只剩 1 条 —— 这验证了 @TableLogic 的过滤"
                        + "在真实业务查询里确实生效（而不只是单表 selectById）");
        // 保留的那条仍在
        JsonNode mine = parse(mockMvc.perform(get("/user/posts")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(keep, mine.path("data").path("list").get(0).path("postId").asLong());

        System.out.println("[del] ✅ 端到端：删除后'我的树洞'从 2 条减为 1 条");
    }

    private int myPostsCount(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/posts").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("list").size();
    }

    @Test
    @DisplayName("⭐ 删除后可以重新发帖（身份不会被删除影响）")
    void canPostAgainAfterDelete() throws Exception {
        String token = register(PHONE_A);
        Long first = createPost(token, "第一条");
        deletePost(token, first);

        Long second = createPost(token, "第二条（删帖后再发）");
        assertNotNull(second, "删帖后应能正常再发帖");
        assertEquals("第二条（删帖后再发）", postMapper.selectById(second).getContent(),
                "新帖子内容应正确");

        System.out.println("[del] ✅ 删帖后可正常再发帖（身份与账号不受影响）");
    }

    @Test
    @DisplayName("⭐ pending（待审）的帖子作者可以自己删除")
    void pendingPostCanBeDeletedByAuthor() throws Exception {
        String token = register(PHONE_A);
        // intercept 级内容 → 待审
        Long postId = createPost(token, "你这个人真是个废物");
        assertEquals(PostStatus.PENDING.getCode(), postMapper.selectById(postId).getStatus(),
                "应处于待审");

        JsonNode res = deletePost(token, postId);
        assertEquals(0, res.path("code").asInt(),
                "⭐ 待审帖子**作者本人可以删除** —— 与'不可编辑'不同："
                        + "审核员正在看的内容不该被改（编辑被禁），"
                        + "但作者撤回自己的内容是完全合理的请求（删除允许）。实际："
                        + res.path("code").asInt());
        assertNotNull(rawPost(postId).get("deleted_at"), "应已软删除");

        System.out.println("[del] ✅ 待审帖子作者可自行删除（编辑禁、删除允许）");
    }
}
