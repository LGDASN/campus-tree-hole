package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.PostImageMapper;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 我的树洞端到端验证 —— {@code GET /user/posts}（《接口文档.md》3.1.6）。
 *
 * <p><b>⭐ 本测试最重要的一条：计数与列表必须一致</b>。
 * 3.1.4 的 {@code postCount} 与 3.1.6 的列表若过滤条件不同（例如一个漏了
 * {@code post_id IS NOT NULL}、另一个漏了软删除过滤），就会出现
 * "计数显示 3 条、点进去只有 2 条"—— <b>用户一眼就能发现，而开发期不做对比测试极难自查</b>。
 * 因此这里专门写了一个用例直接对比两者。
 *
 * <p><b>其他覆盖点</b>：
 * <ul>
 *   <li>作者能看到 {@code pending} / {@code blocked} 等非公开状态（否则以为帖子消失）</li>
 *   <li>看不到别人的帖子</li>
 *   <li>游标分页不重复、不遗漏</li>
 *   <li>返回 {@code displayName} 而非 {@code userId}</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class MyPostsApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private PostImageMapper postImageMapper;

    private static final String P = "139";
    private static final String PHONE = "13955550001";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    /** 本测试造出来的身份 ID，用于精确清理 */
    private final List<Long> createdIdentityIds = new ArrayList<>();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        for (Long id : createdIdentityIds) {
            // ⚠️ 必须先判断空列表：MyBatis-Plus 在空集合上调用 in() 会生成
            //    DELETE ... WHERE post_id IN () 这种非法 SQL（本测试因此报过 BadSqlGrammarException）
            List<Long> postIds = postMapper.selectList(new LambdaQueryWrapper<Post>()
                            .select(Post::getId)
                            .eq(Post::getAnonymousIdentityId, id))
                    .stream().map(Post::getId).toList();
            if (!postIds.isEmpty()) {
                postImageMapper.delete(new LambdaQueryWrapper<PostImage>().in(PostImage::getPostId, postIds));
            }
            postMapper.delete(new LambdaQueryWrapper<Post>().eq(Post::getAnonymousIdentityId, id));
            identityMapper.deleteById(id);
        }
        createdIdentityIds.clear();

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        for (User u : users) {
            List<AnonymousIdentity> ids = identityMapper.selectList(
                    new LambdaQueryWrapper<AnonymousIdentity>().eq(AnonymousIdentity::getUserId, u.getId()));
            for (AnonymousIdentity ai : ids) {
                List<Long> pids = postMapper.selectList(new LambdaQueryWrapper<Post>()
                                .select(Post::getId)
                                .eq(Post::getAnonymousIdentityId, ai.getId()))
                        .stream().map(Post::getId).toList();
                if (!pids.isEmpty()) {
                    postImageMapper.delete(new LambdaQueryWrapper<PostImage>().in(PostImage::getPostId, pids));
                }
                postMapper.delete(new LambdaQueryWrapper<Post>().eq(Post::getAnonymousIdentityId, ai.getId()));
            }
            identityMapper.delete(new LambdaQueryWrapper<AnonymousIdentity>()
                    .eq(AnonymousIdentity::getUserId, u.getId()));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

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

    /** 调用我的树洞列表 */
    private JsonNode myPosts(String token, String query) throws Exception {
        String url = "/user/posts" + (query == null || query.isBlank() ? "" : "?" + query);
        return parse(mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 造一个贴抛身份 */
    private Long newIdentity(Long userId, Long postId, String displayName) {
        AnonymousIdentity ai = new AnonymousIdentity();
        ai.setUserId(userId);
        ai.setPostId(postId);
        ai.setDisplayName(displayName);
        ai.setAvatarSeed("seed-" + displayName);
        ai.setScope(IdentityScope.POST.getCode());
        assertEquals(1, identityMapper.insert(ai));
        createdIdentityIds.add(ai.getId());
        return ai.getId();
    }

    /** 造一个帖子，返回 ID */
    private Long newPost(Long identityId, String content, String status) {
        Post p = new Post();
        p.setSchool(SCHOOL);
        p.setAnonymousIdentityId(identityId);
        p.setContent(content);
        p.setEmotionTag("none");
        p.setStatus(status);
        p.setLikeCount(0); p.setCommentCount(0); p.setFavoriteCount(0); p.setReportCount(0);
        p.setCreatedAt(LocalDateTime.now());
        assertEquals(1, postMapper.insert(p));
        return p.getId();
    }

    /** 造一张图片 */
    private void newImage(Long postId) {
        PostImage img = new PostImage();
        img.setPostId(postId);
        img.setUrl("/uploads/probe/" + postId + ".jpg");
        img.setSizeBytes(1024);
        img.setMimeType("image/jpeg");
        img.setExifStripped(true);
        img.setSortOrder(0);
        assertEquals(1, postImageMapper.insert(img));
    }

    private List<Long> idsOf(JsonNode data) {
        List<Long> ids = new ArrayList<>();
        data.path("list").forEach(n -> ids.add(n.path("postId").asLong()));
        return ids;
    }

    // ==================================================================================
    //  一、⭐ 计数与列表一致性（最重要）
    // ==================================================================================

    @Test
    @DisplayName("⭐ postCount 与列表条目数完全一致（同口径，否则用户一眼发现）")
    void countMatchesList() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        // 造 2 个帖子 + 1 个日抛身份（不应被任何一边计入）
        Long id1 = newIdentity(userId, 910001L, "一致猫一");
        Long id2 = newIdentity(userId, 910002L, "一致猫二");
        newPost(id1, "一致性验证帖 1", PostStatus.PUBLISHED.getCode());
        newPost(id2, "一致性验证帖 2", PostStatus.PENDING.getCode());
        newIdentity(userId, null, "日抛不该被算");

        JsonNode me = parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        long count = me.path("data").path("postCount").asLong();

        JsonNode list = myPosts(token, null);
        int listSize = list.path("data").path("list").size();

        assertEquals(2L, count, "postCount 应为 2（日抛身份不计）");
        assertEquals(2, listSize, "列表应有 2 条");
        assertEquals(count, (long) listSize,
                "⭐ postCount 与列表条目数必须相等（口径不一致时用户会看到'计数 3 条、点进去 2 条'）");

        System.out.println("[myposts] ✅ 计数与列表一致：postCount=" + count + " 列表=" + listSize + " 条");
    }

    @Test
    @DisplayName("⭐ 软删除的帖子在计数与列表中同时消失（两边口径同步）")
    void softDeletedExcludedFromBoth() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910003L, "软删一致身份");
        newPost(id, "保留的帖子", PostStatus.PUBLISHED.getCode());
        Long toDelete = newPost(id, "将被删除的帖子", PostStatus.PUBLISHED.getCode());

        // 删除前
        assertEquals(2, myPosts(token, null).path("data").path("list").size());
        // 软删除
        postMapper.deleteById(toDelete);

        JsonNode me = parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1L, me.path("data").path("postCount").asLong(), "计数应减为 1");
        assertEquals(1, myPosts(token, null).path("data").path("list").size(), "列表也应只剩 1 条");

        System.out.println("[myposts] ✅ 软删除后计数与列表同步减少（两边都是 1）");
    }

    // ==================================================================================
    //  二、⭐ 作者能看到自己的全部状态
    // ==================================================================================

    @Test
    @DisplayName("⭐ 作者能看到 pending / blocked / self_only（否则以为帖子凭空消失）")
    void authorSeesAllOwnStatuses() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910004L, "全状态身份");
        newPost(id, "已发布", PostStatus.PUBLISHED.getCode());
        newPost(id, "审核中", PostStatus.PENDING.getCode());
        newPost(id, "已屏蔽", PostStatus.BLOCKED.getCode());
        newPost(id, "仅自己可见", PostStatus.SELF_ONLY.getCode());

        JsonNode data = myPosts(token, null).path("data");
        Set<String> statuses = new HashSet<>();
        data.path("list").forEach(n -> statuses.add(n.path("status").asText()));

        assertEquals(4, data.path("list").size(), "作者应看到自己的全部 4 条（含非公开状态）");
        assertTrue(statuses.contains(PostStatus.PENDING.getCode()), "应包含 pending（审核中）");
        assertTrue(statuses.contains(PostStatus.BLOCKED.getCode()), "应包含 blocked（已屏蔽）");
        assertTrue(statuses.contains(PostStatus.SELF_ONLY.getCode()), "应包含 self_only");

        System.out.println("[myposts] ✅ 作者可见全部状态：" + statuses);
    }

    @Test
    @DisplayName("status 筛选生效（只返回指定状态）")
    void statusFilterWorks() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910005L, "筛选身份");
        newPost(id, "已发布 A", PostStatus.PUBLISHED.getCode());
        newPost(id, "已发布 B", PostStatus.PUBLISHED.getCode());
        newPost(id, "审核中", PostStatus.PENDING.getCode());

        JsonNode published = myPosts(token, "status=published").path("data");
        assertEquals(2, published.path("list").size(), "published 应筛出 2 条");
        published.path("list").forEach(n -> assertEquals("published", n.path("status").asText()));

        JsonNode pending = myPosts(token, "status=pending").path("data");
        assertEquals(1, pending.path("list").size(), "pending 应筛出 1 条");

        // 不传 status 返回全部
        assertEquals(3, myPosts(token, null).path("data").path("list").size(), "不传应返回全部 3 条");

        System.out.println("[myposts] ✅ 状态筛选生效：published=2, pending=1, 不传=3");
    }

    // ==================================================================================
    //  三、隔离：看不到别人的帖子
    // ==================================================================================

    @Test
    @DisplayName("⭐ 看不到别人的帖子（身份归属判断错误的兜底）")
    void cannotSeeOthersPosts() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        // 自己的 1 条
        Long myId = newIdentity(userId, 910006L, "我的身份");
        newPost(myId, "我的帖子", PostStatus.PUBLISHED.getCode());

        // 别人的 2 条（借 seed 用户 3）
        Long otherId = newIdentity(3L, 910007L, "别人的身份");
        newPost(otherId, "别人的帖子 1", PostStatus.PUBLISHED.getCode());
        newPost(otherId, "别人的帖子 2", PostStatus.PUBLISHED.getCode());

        JsonNode data = myPosts(token, null).path("data");
        assertEquals(1, data.path("list").size(),
                "⭐ 只能看到自己的 1 条，绝不能串入别人的帖子");
        assertEquals("我的帖子", data.path("list").get(0).path("content").asText());

        System.out.println("[myposts] ✅ 隔离生效：自己的 1 条可见，别人的 2 条未串入");
    }

    // ==================================================================================
    //  四、游标分页
    // ==================================================================================

    @Test
    @DisplayName("⭐ 游标分页连续翻页：不重复、不遗漏、顺序稳定")
    void cursorPaginationIsStable() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910008L, "分页身份");
        // 造 7 条，每页 3 条 → 应翻 3 页（3 + 3 + 1）
        for (int i = 1; i <= 7; i++) {
            newPost(id, "分页帖 " + i, PostStatus.PUBLISHED.getCode());
        }

        Set<Long> seen = new HashSet<>();
        List<Long> allIds = new ArrayList<>();
        Long cursor = null;
        int page = 0;
        while (true) {
            page++;
            String q = "size=3" + (cursor == null ? "" : "&cursor=" + cursor);
            JsonNode data = myPosts(token, q).path("data");
            List<Long> ids = idsOf(data);
            System.out.println("  [分页诊断] 第 " + page + " 页 cursor=" + cursor
                    + " 返回 " + ids.size() + " 条 ids=" + ids
                    + " hasMore=" + data.path("hasMore").asBoolean()
                    + " nextCursor=" + data.path("nextCursor"));
            for (Long pid : ids) {
                assertTrue(seen.add(pid), "⭐ 游标分页出现重复条目：" + pid + "（第 " + page + " 页）");
                allIds.add(pid);
            }
            if (!data.path("hasMore").asBoolean()) {
                break;
            }
            cursor = data.path("nextCursor").asLong();
            assertTrue(page <= 5, "翻页次数异常，可能有死循环");
        }

        // 先确认数据本身造了 7 条（把"数据没造够"与"分页逻辑有 bug"区分开）
        Long dbCount = postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getAnonymousIdentityId, id));
        assertEquals(7L, dbCount, "前置检查：库里应确实有 7 条帖子（若这里失败说明是造数据的问题）");
        assertEquals(7, allIds.size(), "⭐ 7 条应全部取到，不遗漏");
        // 顺序应为 ID 倒序（最新在前）
        List<Long> sorted = new ArrayList<>(allIds);
        sorted.sort((a, b) -> Long.compare(b, a));
        assertEquals(sorted, allIds, "应按 ID 倒序返回（最新在前）");

        System.out.println("[myposts] ✅ 游标分页：" + page + " 页取到 " + allIds.size()
                + " 条，无重复无遗漏，顺序为 ID 倒序");
    }

    @Test
    @DisplayName("size 上限 20（防前端传超大值拖垮数据库）")
    void sizeIsCapped() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910009L, "上限身份");
        for (int i = 0; i < 5; i++) {
            newPost(id, "上限帖 " + i, PostStatus.PUBLISHED.getCode());
        }

        // 传超大 size，应被截到 20（这里是 5 条数据，验证不报错即可）
        JsonNode data = myPosts(token, "size=9999").path("data");
        assertEquals(5, data.path("list").size(), "数据只有 5 条，应全部返回");

        // 传 0 / 负数应回落到默认值 10，而不是报错或返回空
        assertEquals(5, myPosts(token, "size=0").path("data").path("list").size(), "size=0 应回落默认值");
        assertEquals(5, myPosts(token, "size=-1").path("data").path("list").size(), "size=-1 应回落默认值");

        System.out.println("[myposts] ✅ size 归一化生效：9999 / 0 / -1 均未导致异常");
    }

    @Test
    @DisplayName("空列表返回空数组且 hasMore=false（新用户路径）")
    void emptyListForNewUser() throws Exception {
        String token = (String) createAccount()[0];
        JsonNode data = myPosts(token, null).path("data");
        assertEquals(0, data.path("list").size(), "新用户列表应为空");
        assertEquals(false, data.path("hasMore").asBoolean(), "空列表 hasMore 应为 false");
        assertTrue(data.path("nextCursor").isMissingNode() || data.path("nextCursor").isNull(),
                "空列表 nextCursor 应为 null");
        System.out.println("[myposts] ✅ 新用户返回空列表（list=[], hasMore=false, nextCursor=null）");
    }

    // ==================================================================================
    //  五、字段与安全
    // ==================================================================================

    @Test
    @DisplayName("⭐ 返回 displayName 而非 userId；响应体无身份字段")
    void returnsDisplayNameNotUserId() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910010L, "昵称验证橘猫");
        newPost(id, "字段验证帖", PostStatus.PUBLISHED.getCode());

        JsonNode item = myPosts(token, null).path("data").path("list").get(0);
        assertEquals("昵称验证橘猫", item.path("displayName").asText(), "应返回匿名昵称");

        String raw = item.toString();
        assertTrue(!raw.contains("userId"), "⭐ 列表项不得含 userId 字段");
        assertTrue(!raw.contains("anonymousIdentityId"), "⭐ 列表项不得含 anonymousIdentityId");
        assertTrue(!raw.contains(PHONE), "列表项不得含手机号");

        System.out.println("[myposts] ✅ 字段安全：返回 displayName=" + item.path("displayName").asText()
                + "，无 userId / anonymousIdentityId / 手机号");
    }

    @Test
    @DisplayName("imageCount 反映真实图片数；destroyAt 正确返回")
    void imageCountAndDestroyAt() throws Exception {
        Object[] acc = createAccount();
        String token = (String) acc[0];
        Long userId = (Long) acc[1];

        Long id = newIdentity(userId, 910011L, "图片身份");
        Long withImages = newPost(id, "带图帖子", PostStatus.PUBLISHED.getCode());
        newImage(withImages);
        newImage(withImages);
        Long noImage = newPost(id, "无图帖子", PostStatus.PUBLISHED.getCode());

        // 给无图帖子设个销毁时间
        Post upd = new Post();
        upd.setId(noImage);
        upd.setDestroyAt(LocalDateTime.now().plusHours(6));
        upd.setTtlSeconds(21600);
        postMapper.updateById(upd);

        JsonNode list = myPosts(token, null).path("data").path("list");
        for (JsonNode n : list) {
            if (n.path("postId").asLong() == withImages) {
                assertEquals(2, n.path("imageCount").asInt(), "带图帖子 imageCount 应为 2");
                assertTrue(n.path("destroyAt").isMissingNode() || n.path("destroyAt").isNull(),
                        "未设 TTL 的帖子 destroyAt 应为 null");
            } else {
                assertEquals(0, n.path("imageCount").asInt(), "无图帖子 imageCount 应为 0");
                assertTrue(n.has("destroyAt") && !n.path("destroyAt").isNull(),
                        "设了 TTL 的帖子应返回 destroyAt");
            }
        }

        System.out.println("[myposts] ✅ imageCount 与 destroyAt 正确（带图=2，无图=0，TTL 帖有销毁时间）");
    }

    @Test
    @DisplayName("未登录返回 10002")
    void requiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(get("/user/posts"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[myposts] ✅ 未登录返回 10002");
    }
}
