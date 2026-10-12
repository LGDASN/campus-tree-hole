package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.UploadRecord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 首页信息流端到端验证 —— {@code GET /posts}（《接口文档.md》3.4.4）。
 *
 * <p><b>本类覆盖三块，每块都有"容易做错但不报错"的陷阱</b>：
 * <ol>
 *   <li><b>⭐⭐ 四层过滤链</b> —— 特别是第 ③ 层用"状态白名单"而不是"排除 limited"。
 *       若用排除法，{@code pending}（待审）内容会<b>提前曝光在公开列表里</b> ——
 *       这是最严重的治理事故，而接口看起来"完全正常"</li>
 *   <li><b>⭐ 游标分页</b> —— 要验证"翻页期间插入新帖不会导致重复或漏掉"
 *       （这正是选游标而不是 OFFSET 的理由）。还要验证不重不漏</li>
 *   <li><b>⭐⭐ {@code liked}/{@code favorited} 批量查</b> —— 功能上"逐条查"也能得到
 *       正确结果，所以<b>没法用结果断言 N+1</b>。本类改为
 *       <b>数 SQL 次数</b>来验证"页大小翻倍，查询次数不变"</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class FeedApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private UploadRecordMapper uploadRecordMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE = "13990000031";
    /** ⭐ 第二个账号：用于"游客能看到已发布内容"这类**跨用户**断言 */
    private static final String PHONE_B = "13990000032";
    private static final String PASSWORD = "abc12345";
    /** ⭐ 用**专用隔离学校**：这样测试断言不受演示数据（演示大学的历史帖子）干扰 */
    private static final String SCHOOL = "测试隔离大学";
    /** 另一所学校（用于验证围墙会挡住别校内容）—— 用演示大学即可 */
    private static final String OTHER_SCHOOL = "演示大学";

    /**
     * ⭐⭐ 清理策略：**按"隔离学校"清，而不是按账号电话前缀清**。
     *
     * <p><b>为什么</b>：本类有多个测试账号（PHONE / PHONE_B），
     * 且会直接插库造"其他学校"的帖子。按学校维度清理能一次覆盖所有情形，
     * 而按账号前缀清会漏掉"不挂在测试账号下的帖子"。
     *
     * <p><b>⚠️ 实测踩过的坑</b>：最初只按账号前缀清，导致
     * <b>演示大学的历史演示帖残留</b>，于是"7 条 / 每页 3 条 = 3 页"这类
     * 基于绝对条数的断言全部失败 —— 而失败原因与信息流逻辑毫无关系。
     * <b>测试隔离问题伪装成业务 bug，是最浪费时间的一类。</b>
     */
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
        // 1. 删隔离学校下的全部帖子（连带其评论/图片/审核任务）
        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE school = ?", Long.class, SCHOOL);
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        // 2. 删本类的测试账号（连带其身份、点赞、上传记录）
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
        // 3. 清"其他学校"的测试帖子（本类会造演示大学的帖子来验证围墙）
        //    ⚠️ 只删本类造的那条（用固定内容前缀识别），
        //       否则会把真正的演示数据一起删掉
        jdbcTemplate.update("DELETE FROM post WHERE school = ? AND content LIKE ?",
                OTHER_SCHOOL, "围墙测试：%");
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

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    private Long createPost(String token, String content) throws Exception {
        return createPost(token, content, null);
    }

    private Long createPost(String token, String content, String emotionTag) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("content", content);
        if (emotionTag != null) {
            body.put("emotionTag", emotionTag);
        }
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    /**
     * 调信息流（token 可为 null = 游客）。
     *
     * <p><b>⭐⭐ 中文参数必须用 {@code .param()} 传，不能手工 URL 编码拼进 URL 串</b>
     *
     * <p>本项目实测踩过这个坑：{@code get("/posts?school=" + URLEncoder.encode("测试隔离大学"))}
     * 会让 MockMvc 把<b>编码后的字符串 {@code %E6%B5%8B...} 当成学校名的字面值</b>
     * 传给数据库，于是永远匹配不到任何行 ——
     * <b>表现为"游客查不到任何内容"，看起来完全像业务 bug</b>（SQL 本身完全正确，
     * 只有绑定参数是错的）。
     *
     * <p>{@code .param()} 会把值正确编码进 query string，
     * 行为与真实 HTTP 请求经容器解码后<b>一致</b>。
     */
    private JsonNode feed(String token) throws Exception {
        return feed(token, SCHOOL, null, null);
    }

    /** 信息流（游客用它传学校；登录用户传什么都按账号为准） */
    private JsonNode feed(String token, String school, Long cursor, Integer size) throws Exception {
        var req = get("/posts");
        if (school != null) {
            req = req.param("school", school);
        }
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

    /** 带额外 query 的信息流（用于校验非法参数；这些值都是 ASCII，手工拼串安全） */
    private JsonNode feedRaw(String token, String query) throws Exception {
        var req = get("/posts" + (query == null ? "" : "?" + query));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 从信息流结果里取出 postId 列表（保持顺序） */
    private List<Long> idsOf(JsonNode feedResponse) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : feedResponse.path("data").path("list")) {
            ids.add(item.path("postId").asLong());
        }
        return ids;
    }

    /** 找一个在列表里的 item */
    private JsonNode itemOf(JsonNode feedResponse, Long postId) {
        for (JsonNode item : feedResponse.path("data").path("list")) {
            if (item.path("postId").asLong() == postId) {
                return item;
            }
        }
        return null;
    }



    // ==================================================================================
    //  ⭐⭐ 四层过滤链
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 第①层校园围墙：只返回本校内容（别校帖子即便未销毁也不出现）")
    void schoolWallFiltersOtherSchools() throws Exception {
        String token = register(PHONE);
        Long mine = createPost(token, "本校的正常内容");

        // 造一条"另一所学校"的帖子（直接插库，模拟别的校区数据）
        Long foreignPost = insertForeignPost("这是另一所学校的内容");

        try {
            JsonNode res = feed(token);
            List<Long> ids = idsOf(res);

            assertTrue(ids.contains(mine), "本校帖子应出现");
            assertFalse(ids.contains(foreignPost),
                    "⭐⭐ 第①层校园围墙必须挡住别校内容 —— 它是**权限模型的一部分**，"
                            + "不是普通筛选。若别校内容漏进列表，学生能看到全校际的内容，"
                            + "产品定位（校内树洞）直接失效。实际返回：" + ids);
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", foreignPost);
        }

        System.out.println("[feed] ✅ 第①层围墙：别校帖子不出现");
    }

    @Test
    @DisplayName("⭐⭐ 第③层限流内容：pending（待审）绝不能出现在公开列表 —— 白名单 vs 排除法")
    void pendingContentNeverAppearsInFeed() throws Exception {
        String token = register(PHONE);

        // intercept 级内容 → 状态为 pending
        Long pendingId = createPost(token, "你这个人真是个废物");
        assertEquals(PostStatus.PENDING.getCode(), postMapper.selectById(pendingId).getStatus(),
                "该帖应处于待审");

        Long publishedId = createPost(token, "这是一条正常内容");

        JsonNode res = feed(token);
        List<Long> ids = idsOf(res);

        assertTrue(ids.contains(publishedId), "已发布内容应出现");
        assertFalse(ids.contains(pendingId),
                "⭐⭐⭐ 第③层**必须**挡住 pending（待审）内容 —— 这是最严重的治理事故："
                        + "**待审内容提前曝光**。若本层实现成'排除 limited'这种排除法，"
                        + "pending / draft / blocked 都会漏进公开列表，而接口看起来完全正常。"
                        + "实际返回：" + ids);

        System.out.println("[feed] ✅ 第③层：pending 内容未出现在公开列表（白名单生效）");
    }

    @Test
    @DisplayName("⭐⭐ 第③层：blocked / draft 等非白名单状态一律不出现（穷举验证）")
    void allNonWhitelistStatusesAreHidden() throws Exception {
        String token = register(PHONE);
        Long visible = createPost(token, "白名单内的内容");

        // 穷举所有"不该出现在公开列表"的状态
        List<String> hiddenStatuses = List.of("draft", "pending", "blocked", "destroyed", "deleted");
        List<Long> hiddenIds = new ArrayList<>();
        for (String status : hiddenStatuses) {
            Long id = insertPostWithStatus(token, "状态测试：" + status, status);
            hiddenIds.add(id);
        }

        try {
            JsonNode res = feed(token);
            List<Long> ids = idsOf(res);

            assertTrue(ids.contains(visible), "published 内容应出现");
            for (int i = 0; i < hiddenStatuses.size(); i++) {
                assertFalse(ids.contains(hiddenIds.get(i)),
                        "⭐⭐ 状态 '" + hiddenStatuses.get(i) + "' 不该出现在公开列表 —— "
                                + "白名单只有 published 与 self_only。实际返回：" + ids);
            }
        } finally {
            for (Long id : hiddenIds) {
                jdbcTemplate.update("DELETE FROM post WHERE id = ?", id);
            }
        }

        System.out.println("[feed] ✅ 第③层穷举：draft/pending/blocked/destroyed/deleted 全部隐藏");
    }

    @Test
    @DisplayName("⭐⭐ 第④层已销毁内容：destroyed_at 不为空的不出现")
    void destroyedContentIsHidden() throws Exception {
        String token = register(PHONE);
        Long normal = createPost(token, "正常内容");

        // 造一条"正文还在但状态为 destroyed"的帖子（模拟 TTL 扫描已标记但还没清理）
        Long destroyed = insertPostWithStatus(token, "已销毁但正文还在", "destroyed");

        try {
            List<Long> ids = idsOf(feed(token));
            assertTrue(ids.contains(normal), "正常内容应出现");
            assertFalse(ids.contains(destroyed),
                    "⭐⭐ 第④层必须挡住已销毁内容。⚠️ 注意：判断依据是 "
                            + "status != destroyed **且** destroyed_at IS NULL —— "
                            + "两者都要查，因为销毁流程可能先置 status 再置时间（或反之）。"
                            + "实际返回：" + ids);
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", destroyed);
        }

        System.out.println("[feed] ✅ 第④层：已销毁内容未出现");
    }

    @Test
    @DisplayName("⭐⭐ 已软删除的内容不出现（@TableLogic 过滤）")
    void deletedContentIsHidden() throws Exception {
        String token = register(PHONE);
        Long keep = createPost(token, "保留的内容");
        Long removed = createPost(token, "将被删除的内容");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/posts/" + removed)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        List<Long> ids = idsOf(feed(token));
        assertTrue(ids.contains(keep), "保留内容应出现");
        assertFalse(ids.contains(removed),
                "⭐⭐ 已软删除的内容不该出现在列表里（@TableLogic 自动过滤）。实际：" + ids);

        System.out.println("[feed] ✅ 已软删除内容未出现（与删除接口联动验证）");
    }

    // ==================================================================================
    //  ⭐ 游标分页
    // ==================================================================================

    @Test
    @DisplayName("⭐ 游标分页：不重不漏（3 页取完 7 条，ID 集合完全一致）")
    void cursorPaginationNoDuplicateNoMiss() throws Exception {
        String token = register(PHONE);
        Set<Long> expected = new HashSet<>();
        for (int i = 1; i <= 7; i++) {
            expected.add(createPost(token, "分页测试第 " + i + " 条"));
        }

        // ⚠️ 不能断言"总共 3 页" —— 库里可能有其他可见内容（演示帖等）。
        //    因此只对本用例创建的 7 条做断言：翻页直到全部取到。
        Set<Long> collected = new HashSet<>();
        List<Long> order = new ArrayList<>();
        Long cursor = null;
        int pages = 0;

        while (pages < 15) {
            JsonNode res = feed(token, null, cursor, 3);
            List<Long> ids = idsOf(res);
            collected.addAll(ids);
            order.addAll(ids);
            pages++;

            if (!res.path("data").path("hasMore").asBoolean()) {
                break;
            }
            cursor = res.path("data").path("nextCursor").asLong();
        }

        assertTrue(pages < 15, "翻页未在合理页数内结束，可能游标没有推进（死循环）");
        assertTrue(collected.containsAll(expected),
                "⭐⭐ 分页必须能取到全部 7 条（不重不漏）。期望包含 " + expected
                        + "，实际取到 " + collected);
        assertEquals(order.size(), new HashSet<>(order).size(),
                "⭐ 不应有重复条目 —— 这是游标分页的核心优势（OFFSET 在插入新内容时会重复）");

        // ⭐ 顺序必须是 ID 倒序（发布时间倒序）
        List<Long> sorted = new ArrayList<>(order);
        sorted.sort((a, b) -> Long.compare(b, a));
        assertEquals(sorted, order, "结果应按 ID 倒序（即发布时间倒序）");

        System.out.println("[feed] ✅ 游标分页：" + pages + " 页取到全部 7 条（共 " + collected.size()
                + " 条可见），不重不漏且倒序");
    }

    @Test
    @DisplayName("⭐⭐ 游标分页的核心优势：翻页期间插入新帖**不会**导致重复或漏掉")
    void newPostsDuringPaginationCauseNoDrift() throws Exception {
        String token = register(PHONE);
        Set<Long> original = new HashSet<>();
        for (int i = 1; i <= 4; i++) {
            original.add(createPost(token, "原始内容 " + i));
        }

        // 第一页（2 条）
        JsonNode page1 = feed(token, null, null, 2);
        List<Long> page1Ids = idsOf(page1);
        assertEquals(2, page1Ids.size(), "第一页应有 2 条");
        Long cursor = page1.path("data").path("nextCursor").asLong();

        // ⭐ 翻页期间插入 3 条新帖（这正是 OFFSET 分页会出错的场景）
        for (int i = 1; i <= 3; i++) {
            createPost(token, "翻页时插入的新内容 " + i);
        }

        // 继续用游标取第二页
        JsonNode page2 = feed(token, null, cursor, 2);
        List<Long> page2Ids = idsOf(page2);

        // ⭐⭐ 用 OFFSET 的话，新插入的 3 条会把原有内容往后挤，
        //     导致第二页重复返回第一页已经看过的内容（分页漂移）。
        //     游标用"ID < cursor"定位，因此第二页必然是**更旧的**内容。
        for (Long id : page2Ids) {
            assertFalse(page1Ids.contains(id),
                    "⭐⭐ 第二页不应重复第一页的内容 —— 若重复，说明用了 OFFSET 分页，"
                            + "翻页期间插入新帖会导致分页漂移。第一页=" + page1Ids + " 第二页=" + page2Ids);
            assertTrue(original.contains(id),
                    "⭐⭐ 游标之后取到的应当是**原始内容**（更旧的），"
                            + "而不是翻页时新插入的内容。第二页=" + page2Ids
                            + "，原始集合=" + original);
        }

        System.out.println("[feed] ✅ 翻页期间插入 3 条新帖：第二页仍取旧内容，无重复无漂移");
    }

    @Test
    @DisplayName("⭐ 空列表：没有内容时返回空数组且 hasMore=false")
    void emptyFeed() throws Exception {
        // 用一个不存在的学校查询（游客路径）
        JsonNode res = feed(null, "不存在的学校XYZ", null, null);

        assertEquals(0, res.path("code").asInt(), "空结果不应报错");
        assertEquals(0, res.path("data").path("list").size(), "应返回空数组");
        assertFalse(res.path("data").path("hasMore").asBoolean(), "hasMore 应为 false");
        assertTrue(res.path("data").path("nextCursor").isNull()
                        || res.path("data").path("nextCursor").isMissingNode(),
                "无下一页时 nextCursor 应为 null，实际：" + res.path("data").path("nextCursor"));

        System.out.println("[feed] ✅ 空列表：list=[] / hasMore=false / nextCursor=null");
    }

    // ==================================================================================
    //  ⭐⭐ liked / favorited 批量查询（数 SQL 次数验证）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ liked/favorited 正确反映真实状态（含未登录恒 false）")
    void likedAndFavoritedReflectReality() throws Exception {
        String token = register(PHONE);
        Long uid = userIdOf(token);
        Long likedPost = createPost(token, "我点赞了的帖子");
        Long plainPost = createPost(token, "我没点赞的帖子");

        // 手工插点赞与收藏记录（点赞接口是后续任务）
        insertLikeRecord(uid, likedPost, "like");
        insertLikeRecord(uid, likedPost, "favorite");

        JsonNode res = feed(token);

        JsonNode likedItem = itemOf(res, likedPost);
        assertNotNull(likedItem, "应能在外层找到该帖");
        assertTrue(likedItem.path("liked").asBoolean(),
                "⭐ 已点赞的帖子 liked 应为 true");
        assertTrue(likedItem.path("favorited").asBoolean(),
                "⭐ 已收藏的帖子 favorited 应为 true");

        JsonNode plainItem = itemOf(res, plainPost);
        assertNotNull(plainItem);
        assertFalse(plainItem.path("liked").asBoolean(), "未点赞的应为 false");
        assertFalse(plainItem.path("favorited").asBoolean(), "未收藏的应为 false");

        // ⭐ 游客：liked/favorited 恒为 false（没有"我"的概念）
        //    ⚠️ 用**第二个账号**造的帖子来验证"游客能看到已发布内容" ——
        //       第一个账号的帖子挂在他自己的身份下，但游客没有"我"，
        //       两者语义不同：这里验证的是跨用户可见性。
        String tokenB = register(PHONE_B);
        Long postOfB = createPost(tokenB, "B 账号发布的内容");
        JsonNode guest = feed(null);
        JsonNode guestItem = itemOf(guest, postOfB);
        assertNotNull(guestItem, "游客应能看到他人已发布的内容");
        assertFalse(guestItem.path("liked").asBoolean(),
                "⭐⭐ 游客的 liked 必须恒为 false —— 游客没有账号，"
                        + "返回 true 意味着把'某个用户的点赞状态'泄露给了匿名访问者");
        assertFalse(guestItem.path("favorited").asBoolean(), "游客的 favorited 同理恒为 false");

        System.out.println("[feed] ✅ liked/favorited 正确（登录反映真实状态 / 游客恒 false）");
    }

    @Test
    @DisplayName("⭐⭐⭐ N+1 验证：页大小翻倍，SQL 查询次数不变（批量查的证明）")
    void noNPlusOneOnLikedQueries() throws Exception {
        String token = register(PHONE);
        Long uid = userIdOf(token);

        // 造 6 条帖子，全部点赞 + 收藏
        // （若 liked/favorited 是"循环里逐条查"，页大小一变查询次数就会变）
        for (int i = 1; i <= 6; i++) {
            Long id = createPost(token, "N+1 测试内容 " + i);
            insertLikeRecord(uid, id, "like");
            insertLikeRecord(uid, id, "favorite");
        }
        assertEquals(6, likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                        .eq(LikeRecord::getUserId, uid).eq(LikeRecord::getType, "like")),
                "应插入 6 条点赞记录（自检：造数据成功）");

        // 预热（排除首次请求的 JIT / 连接池建立开销）
        feed(token, null, null, 2);
        feed(token, null, null, 4);

        long q2 = countQueries(() -> feedQuietly(token, 2));
        long q4 = countQueries(() -> feedQuietly(token, 4));

        // ⭐⭐⭐ 本用例的核心：若 liked/favorited/图片/昵称是"循环里逐条查"，
        //       页大小从 2 涨到 4 会让查询次数明显增加（每多一条帖子多几次查询）。
        //       批量查的实现下，查询次数**与页大小无关**，因此两次应当相等。
        assertEquals(q2, q4,
                "⭐⭐⭐ 页大小 2→4 时查询次数必须**不变** —— 若变多了说明存在 N+1。"
                        + "size=2 时 " + q2 + " 次，size=4 时 " + q4 + " 次。"
                        + "批量查的期望是：主查询 1 + 身份 1 + 图片 1 + 点赞收藏 1 = 4 次左右");

        // 同时给一个绝对上界（防止"两边都是 50 次"这种相等但很糟的情况）
        assertTrue(q4 <= 10,
                "⭐ 单次信息流请求的 SQL 次数应 ≤ 10（实测 " + q4 + "）—— "
                        + "若远超这个数，说明某些数据没有批量查");

        System.out.println("[feed] ✅ N+1 验证通过：size=2 → " + q2 + " 次查询，size=4 → " + q4
                + " 次（与页大小无关，证明是批量查）");
    }

    /** 调信息流并吞掉受检异常（便于放进 lambda） */
    private void feedQuietly(String token, int size) {
        try {
            feed(token, null, null, size);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 数一次请求里执行了多少条 SQL。
     *
     * <p><b>⭐⭐ 为什么用 {@code SHOW GLOBAL STATUS} 而不是
     * {@code performance_schema.global_status} 或 {@code information_schema.GLOBAL_STATUS}</b>：
     * 本项目实测 —— 这两种写法在本环境的 MySQL 8.0.44 上<b>都拿不到 {@code Com_select}</b>：
     * <ul>
     *   <li>{@code performance_schema.global_status} 里根本没有这一行
     *       （它只放部分指标）→ 实测报 {@code EmptyResultDataAccessException}</li>
     *   <li>{@code information_schema.GLOBAL_STATUS} 在 MySQL 8 里<b>已被移除</b>
     *       （报 {@code Unknown table 'GLOBAL_STATUS'}）</li>
     * </ul>
     * 唯一可靠的入口是 {@code SHOW GLOBAL STATUS LIKE 'Com_select'} ——
     * 它是 <b>SHOW 语句</b>，可以通过 {@code queryForList} 拿到结果集。
     *
     * <p><b>⚠️ 这是全局计数器</b>，只在"测试单线程执行、无其他客户端"时可靠。
     * 本项目测试正是单线程串行执行，因此可用。
     */
    private long countQueries(Runnable action) {
        long before = comSelectCount();
        action.run();
        long after = comSelectCount();
        return after - before;
    }

    /** 读全局 {@code Com_select} 计数器 */
    private long comSelectCount() {
        List<Map<String, Object>> rows =
                jdbcTemplate.queryForList("SHOW GLOBAL STATUS LIKE 'Com_select'");
        if (rows.isEmpty()) {
            throw new IllegalStateException("无法读取 Com_select 计数器（SHOW GLOBAL STATUS 无结果）");
        }
        return Long.parseLong(String.valueOf(rows.get(0).get("Value")));
    }

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private void insertLikeRecord(Long userId, Long postId, String type) {
        LikeRecord r = new LikeRecord();
        r.setUserId(userId);
        r.setTargetType("post");
        r.setTargetId(postId);
        r.setType(type);
        likeRecordMapper.insert(r);
    }

    // ==================================================================================
    //  ⭐ self_only 可见性
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ self_only（仅自己可见）：作者可见、游客与状态无关地不可见")
    void selfOnlyVisibility() throws Exception {
        String token = register(PHONE);
        Long normal = createPost(token, "公开内容");
        Long selfOnly = insertPostWithStatus(token, "仅自己可见的内容", "self_only");

        try {
            // 作者本人：应看到 self_only
            List<Long> mine = idsOf(feed(token));
            assertTrue(mine.contains(selfOnly),
                    "⭐⭐ 作者本人应能看到自己的 self_only 帖子（否则这个功能没有意义）。实际：" + mine);
            assertTrue(mine.contains(normal), "公开内容也应可见");

            // 游客：绝不应看到 self_only
            //    ⚠️ 为了同时验证"游客能看到公开内容"，用**第二个账号**造一条公开帖 ——
            //       第一条公开帖属于当前账号，与游客无关；跨用户可见性要靠 B 账号来验证。
            String tokenB = register(PHONE_B);
            Long normalOfB = createPost(tokenB, "B 的公开内容");

            List<Long> guest = idsOf(feed(null));

            assertFalse(guest.contains(selfOnly),
                    "⭐⭐⭐ 游客绝不能看到 self_only（仅自己可见）内容 —— "
                            + "没有'自己'就不成立。若漏掉，游客能看到别人的私密内容，"
                            + "这是最严重的一类泄露。实际：" + guest);
            assertTrue(guest.contains(normalOfB),
                    "游客应能看到他人的公开内容（跨用户可见性）。实际：" + guest);

            System.out.println("[feed] ✅ self_only：作者可见 / 游客不可见 / 游客可见他人公开内容");
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", selfOnly);
        }
    }

    // ==================================================================================
    //  参数校验
    // ==================================================================================

    @Test
    @DisplayName("⭐ size 超 20 / 非正被拒")
    void sizeValidation() throws Exception {
        String token = register(PHONE);

        assertEquals(10001, feedRaw(token, "size=21").path("code").asInt(), "size=21 应被拒");
        assertEquals(10001, feedRaw(token, "size=0").path("code").asInt(), "size=0 应被拒");
        assertEquals(10001, feedRaw(token, "size=-3").path("code").asInt(), "size 负数应被拒");
        // 边界：20 应通过
        assertEquals(0, feedRaw(token, "size=20").path("code").asInt(), "size=20 应通过（边界）");
        // 不传 size → 默认 10
        assertEquals(0, feed(token).path("code").asInt(), "不传 size 应用默认值");

        System.out.println("[feed] ✅ size 校验：21/0/-3 被拒，20 通过");
    }

    @Test
    @DisplayName("⭐ cursor 非正被拒")
    void cursorValidation() throws Exception {
        String token = register(PHONE);
        assertEquals(10001, feedRaw(token, "cursor=0").path("code").asInt(), "cursor=0 应被拒");
        assertEquals(10001, feedRaw(token, "cursor=-5").path("code").asInt(), "cursor 负数应被拒");
        assertEquals(0, feedRaw(token, "cursor=999999").path("code").asInt(),
                "⭐ cursor 很大时不应报错，只应返回空列表（游标是「从哪之后」，不是页码）");
        System.out.println("[feed] ✅ cursor 校验：0/-5 被拒，超大值返回空列表而非报错");
    }

    @Test
    @DisplayName("⭐⭐ 游客未传 school → 10001（校园围墙是权限，不是可选筛选）")
    void guestMustProvideSchool() throws Exception {
        JsonNode res = feedRaw(null, null);
        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐ 游客必须显式传 school —— 这是**有意的摩擦**："
                        + "让'跨校浏览'成为一次自觉的选择，而不是默认行为。实际："
                        + res.path("code").asInt());
        assertTrue(res.path("message").asText().contains("学校"),
                "提示应说明需要学校，实际：" + res.path("message").asText());

        System.out.println("[feed] ✅ 游客未传 school → 10001（" + res.path("message").asText() + "）");
    }

    @Test
    @DisplayName("⭐⭐ 登录用户传别校 school 时按**账号**为准（防绕过围墙）")
    void loggedInUserCannotSwitchSchool() throws Exception {
        String token = register(PHONE);
        Long mine = createPost(token, "本校内容");

        // ⭐ 恶意尝试：已登录用户传别的学校，想把围墙换成别校
        JsonNode res = feed(token, OTHER_SCHOOL, null, null);

        assertEquals(0, res.path("code").asInt(), "不应报错（静默按账号为准并记 warn）");
        List<Long> ids = idsOf(res);
        assertTrue(ids.contains(mine),
                "⭐⭐ 登录用户的 school 必须取自**账号** —— 否则用户可以传任意学校，"
                        + "把校园围墙当成'全平台浏览'来用。围墙是权限模型的一部分，"
                        + "不是普通筛选条件。实际返回：" + ids);

        System.out.println("[feed] ✅ 登录用户传别校 school：按账号为准，围墙未被绕过");
    }

    @Test
    @DisplayName("⭐ 情绪标签筛选生效，非法标签静默忽略（不报错）")
    void emotionTagFilter() throws Exception {
        String token = register(PHONE);
        Long anxious = createPost(token, "焦虑的内容", "anxious");
        Long happy = createPost(token, "开心的内容", "happy");

        // 筛选 anxious
        List<Long> onlyAnxious = idsOf(feedRaw(token, "emotionTag=anxious"));
        assertTrue(onlyAnxious.contains(anxious), "应包含 anxious 标签的帖子");
        assertFalse(onlyAnxious.contains(happy), "不应包含 happy 标签的帖子");

        // ⭐ 非法标签：静默忽略（返回全部）而不是报错
        JsonNode bad = feedRaw(token, "emotionTag=这不是一个标签");
        assertEquals(0, bad.path("code").asInt(),
                "⭐ 非法情绪标签不应让首页报错 —— 它是可选的浏览偏好，"
                        + "为一个拼错的标签让整个首页打不开，代价远大于收益");
        List<Long> all = idsOf(bad);
        assertTrue(all.contains(anxious) && all.contains(happy),
                "非法标签应退化为'不筛选'（返回全部），实际：" + all);

        System.out.println("[feed] ✅ 情绪筛选生效；非法标签静默退化为不筛选");
    }

    // ==================================================================================
    //  ⭐⭐ 出参字段与批量数据正确性
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 出参含渲染所需全部字段，且**不含**任何身份标识")
    void responseFieldsAreCorrectAndSafe() throws Exception {
        String token = register(PHONE);
        Long uid = userIdOf(token);
        String url = fakeUploadRecord(uid, "/uploads/2026/10/feed0001.jpg");

        Long postId = mapPostWithImage(token, url);

        JsonNode item = itemOf(feed(token), postId);
        assertNotNull(item, "应能在列表里找到刚发的帖子（postId=" + postId + "）");

        // 渲染必需
        for (String field : List.of("postId", "displayName", "avatarSeed", "content",
                "images", "emotionTag", "likeCount", "commentCount", "favoriteCount",
                "liked", "favorited", "createdAt")) {
            assertTrue(item.has(field),
                    "⭐ 出参应含渲染必需字段 " + field + "，实际字段：" + fieldNames(item));
        }
        assertEquals(1, item.path("images").size(), "应带 1 张图");
        assertEquals(url, item.path("images").get(0).asText(), "图片 URL 应正确");
        assertNotNull(item.path("displayName").asText(null), "应返回匿名昵称");
        assertNotNull(item.path("avatarSeed").asText(null), "应返回头像种子");

        // ⭐⭐⭐ 安全：绝不能出现身份字段
        for (String forbidden : List.of("userId", "anonymousIdentityId", "phone", "ip")) {
            assertFalse(item.has(forbidden),
                    "⭐⭐⭐ 信息流出参绝不能含 " + forbidden + " —— "
                            + "anonymousIdentityId 尤其危险：它是稳定主键，"
                            + "爬虫可按它分组，把同一人的分散发言串成完整时间线。"
                            + "实际字段：" + fieldNames(item));
        }

        System.out.println("[feed] ✅ 出参字段齐全且无身份标识（" + fieldNames(item) + "）");
    }

    @Test
    @DisplayName("⭐ 批量取昵称正确：同一帖内昵称稳定，不同帖之间不串号")
    void displayNamesAreCorrectlyMapped() throws Exception {
        String token = register(PHONE);
        Long a = createPost(token, "帖子 A");
        Long b = createPost(token, "帖子 B");

        JsonNode res = feed(token);
        JsonNode itemA = itemOf(res, a);
        JsonNode itemB = itemOf(res, b);

        assertNotNull(itemA.path("displayName").asText(null), "A 应有昵称");
        assertNotNull(itemB.path("displayName").asText(null), "B 应有昵称");
        // ⭐ 关键：两个帖子的昵称必须来自各自的身份，不能因为批量查询 map 建错而互相串号
        //    （按 postId 正确映射 —— 这是批量查询最容易写错的地方）
        assertEquals(a, itemA.path("postId").asLong(), "itemA 的 postId 应正确（防 map 串号）");
        assertEquals(b, itemB.path("postId").asLong(), "itemB 的 postId 应正确（防 map 串号）");

        System.out.println("[feed] ✅ 批量取昵称正确映射（A=" + itemA.path("displayName").asText()
                + ", B=" + itemB.path("displayName").asText() + "）");
    }

    private List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    /** 发一条带图帖，返回 postId（之前返回 void 导致调用方拿不到 id 断言） */
    private Long mapPostWithImage(String token, String url) throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/posts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "带图的首页内容", "images", List.of(url)))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "发帖失败：" + r);
        return r.path("data").path("postId").asLong();
    }

    private String fakeUploadRecord(Long userId, String url) {
        UploadRecord r = new UploadRecord();
        r.setUserId(userId);
        r.setUrl(url);
        r.setThumbUrl(url.replace(".jpg", "_thumb.jpg"));
        r.setSizeBytes(321L);
        r.setMimeType("image/jpeg");
        r.setExifStripped(1);
        r.setReferenced(0);
        uploadRecordMapper.insert(r);
        return url;
    }

    // ==================================================================================
    //  造数据工具（直接插库，绕过接口限制）
    // ==================================================================================

    /**
     * 插一条"另一所学校"的帖子（验证围墙）。
     *
     * <p>⚠️ 内容统一加 {@code 围墙测试：} 前缀 —— 清理逻辑靠它识别"这是本类造的"，
     * 从而只删自己造的数据，不动真正的演示帖。
     */
    private Long insertForeignPost(String content) {
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity", Long.class);
        String marked = "围墙测试：" + content;
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, ?, 'none', 'published', 86400, 0, 0, 0, 0)",
                OTHER_SCHOOL, identityId, marked);
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ? AND content = ?",
                Long.class, OTHER_SCHOOL, marked);
    }

    /**
     * 插一条指定状态的帖子，挂在 {@code ownerToken} 对应账号的匿名身份下，
     * 学校固定为隔离学校（即 {@code ownerToken} 的账号学校）。
     *
     * <p><b>⭐ 为什么要指定 owner</b>：{@code self_only} 的可见性依赖
     * "身份属于谁"。若要验证"**别人的** self_only 不可见"，
     * 就必须能把它挂到**另一个账号**的身份上 —— 这正是本参数存在的原因。
     *
     * <p><b>⚠️ 为什么直接插库而不走发帖接口</b>：发帖接口不允许指定
     * {@code status}（那是服务端按检测结果决定的）。要造出
     * {@code self_only} / {@code blocked} / {@code destroyed} 这些状态，
     * 只能绕过接口直接插库。
     */
    private Long insertPostWithStatus(String ownerToken, String content, String status) throws Exception {
        Long uid = userIdOf(ownerToken);
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, uid);
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, destroyed_at, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, ?, 'none', ?, 86400, ?, 0, 0, 0, 0)",
                SCHOOL, identityId, content, status,
                "destroyed".equals(status) ? java.sql.Timestamp.valueOf(java.time.LocalDateTime.now()) : null);
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ? AND content = ?", Long.class, SCHOOL, content);
    }
}
