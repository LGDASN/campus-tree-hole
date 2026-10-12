package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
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
 * ⭐⭐ 关键词搜索端到端验证 —— {@code GET /posts/search}（《接口文档.md》3.4.6）。
 *
 * <p><b>本类覆盖三块，每块都对应文档里一条明确要求</b>：
 * <ol>
 *   <li><b>⭐⭐ ngram 全文索引真的能搜中文</b> —— 默认分词器会把中文整段当成一个词，
 *       必须用 {@code WITH PARSER ngram}。本类<b>用真实中文数据验证</b>，
 *       而不是只看索引存不存在</li>
 *   <li><b>⭐⭐ 单字搜索的边界</b> —— {@code ngram_token_size = 2} 时
 *       <b>单字查询词不在索引里</b>，用 {@code MATCH} 必然 0 条。
 *       而文档规定关键词 1-32 字 —— 实现必须处理这个边界</li>
 *   <li><b>⭐⭐ 搜索结果走与信息流完全相同的四层过滤链</b> ——
 *       口径不一致会让搜索变成绕过内容治理的后门，
 *       因此本类<b>穷举验证</b>非公开状态都搜不到</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class SearchApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE = "13990000061";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String OTHER_SCHOOL = "演示大学";

    /** 本类专用关键词 —— 避免与库里其它内容碰撞（保证断言确定性） */
    private static final String KW = "紫色独角兽";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);

        List<Long> postIds = jdbcTemplate.queryForList(
                "SELECT id FROM post WHERE school = ?", Long.class, SCHOOL);
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM ai_reply WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM comment WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post_image WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM audit_task WHERE target_type='post' AND target_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        // 清掉本类造的"别校"帖子（用固定关键词识别，不误删演示数据）
        jdbcTemplate.update("DELETE FROM post WHERE school = ? AND content LIKE ?", OTHER_SCHOOL, "%" + KW + "%");

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM like_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            cacheUtil.delete(CacheKeys.ratePost(u.getId()));
            cacheUtil.delete(CacheKeys.ratePostDay(u.getId()));
            cacheUtil.delete(CacheKeys.rateSearch(String.valueOf(u.getId())));
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String register() throws Exception {
        JsonNode r = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", PHONE, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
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

    /** 搜索（token 可为 null = 游客） */
    private JsonNode search(String token, String keyword, String school) throws Exception {
        var req = get("/posts/search");
        if (keyword != null) {
            req = req.param("keyword", keyword);
        }
        if (school != null) {
            req = req.param("school", school);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode searchRaw(String token, String query) throws Exception {
        var req = get("/posts/search" + (query == null ? "" : "?" + query));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<Long> idsOf(JsonNode res) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : res.path("data").path("list")) {
            ids.add(item.path("postId").asLong());
        }
        return ids;
    }

    /** 直接插一条指定状态的帖子（含关键词） */
    private Long insertPostWithStatus(Long uid, String content, String status) {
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

    // ==================================================================================
    //  ⭐⭐ ngram 全文索引真的能搜中文
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ ngram 全文索引能搜中文（而非只把中文当成一个整词）")
    void fulltextMatchesChineseSubstring() throws Exception {
        String token = register();
        Long postId = createPost(token, "今天在图书馆看到一只" + KW + "，太可爱了");

        JsonNode res = search(token, KW, null);
        assertEquals(0, res.path("code").asInt(), "搜索应成功：" + res);
        assertTrue(idsOf(res).contains(postId),
                "⭐⭐ 应能搜到含关键词的帖子 —— MySQL 默认全文索引按空格分词，"
                        + "**中文整段会被当成一个词**，搜『" + KW + "』会匹配不到"
                        + "『今天在图书馆看到一只" + KW + "』。必须用 WITH PARSER ngram。"
                        + "本用例用真实中文数据验证这一点（而不是只看索引存不存在）。实际：" + idsOf(res));

        System.out.println("[srch] ✅ ngram 全文索引搜中文生效（关键词=" + KW + "）");
    }

    @Test
    @DisplayName("⭐⭐ 部分匹配：搜关键词的一部分也能命中（ngram 的核心价值）")
    void fulltextMatchesPartialKeyword() throws Exception {
        String token = register();
        Long postId = createPost(token, "今天在图书馆看到一只" + KW + "，太可爱了");

        // 取关键词的前两个字符 —— 这正是"整词分词"会失败、ngram 会成功的场景
        String partial = KW.substring(0, 2);
        JsonNode res = search(token, partial, null);

        assertTrue(idsOf(res).contains(postId),
                "⭐⭐ 搜『" + partial + "』（关键词的一部分）应命中含『" + KW + "』的帖子 —— "
                        + "这正是 ngram 分词器的核心价值：中文没有空格分词，"
                        + "只有 ngram 才能支持子串搜索。实际：" + idsOf(res));

        System.out.println("[srch] ✅ 部分匹配生效：搜「" + partial + "」命中含「" + KW + "」的帖子");
    }

    @Test
    @DisplayName("⭐ 搜不到的内容返回空列表（不是报错）")
    void noResultReturnsEmptyList() throws Exception {
        String token = register();
        createPost(token, "一条普通的树洞内容");

        JsonNode res = search(token, "绝不可能存在的词xyzqwe", null);
        assertEquals(0, res.path("code").asInt(), "无结果不应报错");
        assertEquals(0, res.path("data").path("list").size(), "应返回空列表");
        assertFalse(res.path("data").path("hasMore").asBoolean(), "hasMore 应为 false");

        System.out.println("[srch] ✅ 无结果 → 空列表（不报错）");
    }

    // ==================================================================================
    //  ⭐⭐ 单字搜索的边界（ngram_token_size = 2）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 单字搜索能出结果（自动降级 LIKE，而非返回空）")
    void singleCharKeywordFallsBackToLike() throws Exception {
        String token = register();
        // 用一个确定唯一的单字场景
        Long postId = createPost(token, "这里有唯一标记字" + "龘" + "的内容");

        JsonNode res = search(token, "龘", null);

        assertEquals(0, res.path("code").asInt(), "单字搜索不应报错");
        assertTrue(idsOf(res).contains(postId),
                "⭐⭐⭐ 单字搜索必须能出结果 —— ngram_token_size = 2 时**单字查询词不在索引里**，"
                        + "用 MATCH 查必然 0 条。而文档规定关键词 1-32 字，"
                        + "用户搜单字得到空结果会以为功能坏了（而它其实'正确地'执行了"
                        + "一个永远匹配不到的查询）。实现必须自动降级为 LIKE。实际：" + idsOf(res));

        System.out.println("[srch] ✅ 单字搜索（龘）→ 自动降级 LIKE，命中 1 条");
    }

    @Test
    @DisplayName("⭐⭐ 双字与单字的行为对比（证明降级确实按长度触发）")
    void oneCharVsTwoCharBehavior() throws Exception {
        String token = register();
        Long postId = createPost(token, "测试词：紫色独角兽出现啦");

        JsonNode oneChar = search(token, "紫", null);
        JsonNode twoChar = search(token, "紫色", null);

        assertTrue(idsOf(oneChar).contains(postId), "⭐ 单字「紫」应命中（走 LIKE 降级）");
        assertTrue(idsOf(twoChar).contains(postId), "⭐ 双字「紫色」应命中（走全文索引）");
        assertEquals(0, oneChar.path("code").asInt(), "单字搜索不应报错");
        assertEquals(0, twoChar.path("code").asInt(), "双字搜索不应报错");

        System.out.println("[srch] ✅ 单字「紫」与双字「紫色」都能命中（长度决定查询方式）");
    }

    // ==================================================================================
    //  ⭐⭐ 四层过滤链（与信息流口径一致）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 非公开状态的内容一律搜不到（穷举 5 种状态）")
    void nonPublicStatusesAreNeverSearchable() throws Exception {
        String token = register();
        Long uid = userIdOf(token);
        Long visible = createPost(token, KW + " 的公开内容");

        // 造出各种非公开状态（内容里都含关键词）
        List<String> hiddenStatuses = List.of("pending", "blocked", "draft", "destroyed", "deleted");
        List<Long> hiddenIds = new ArrayList<>();
        for (String st : hiddenStatuses) {
            hiddenIds.add(insertPostWithStatus(uid, KW + " 的状态测试：" + st, st));
        }

        try {
            List<Long> ids = idsOf(search(token, KW, null));
            assertTrue(ids.contains(visible), "公开内容应能搜到");
            for (int i = 0; i < hiddenStatuses.size(); i++) {
                assertFalse(ids.contains(hiddenIds.get(i)),
                        "⭐⭐ 状态 '" + hiddenStatuses.get(i) + "' 的内容不该被搜到 —— "
                                + "文档要求'搜索结果也走四层过滤链，与列表共用同一套过滤逻辑'。"
                                + "口径不一致会让搜索变成**绕过内容治理的后门**"
                                + "（能搜到已屏蔽/待审内容），且从界面上完全看不出来。实际：" + ids);
            }
        } finally {
            for (Long id : hiddenIds) {
                jdbcTemplate.update("DELETE FROM post WHERE id = ?", id);
            }
        }

        System.out.println("[srch] ✅ 穷举验证：pending/blocked/draft/destroyed/deleted 全部搜不到");
    }

    @Test
    @DisplayName("⭐⭐⭐ 校园围墙：搜不到别校内容（与列表口径一致）")
    void schoolWallAppliesToSearch() throws Exception {
        String token = register();
        Long mine = createPost(token, KW + " 的本校内容");

        // 造一条"别校"的帖子（同一关键词）
        Long identityId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM anonymous_identity WHERE user_id = ?", Long.class, userIdOf(token));
        jdbcTemplate.update(
                "INSERT INTO post (school, anonymous_identity_id, content, emotion_tag, status, "
                        + "ttl_seconds, like_count, comment_count, favorite_count, report_count) "
                        + "VALUES (?, ?, ?, 'none', 'published', 86400, 0, 0, 0, 0)",
                OTHER_SCHOOL, identityId, KW + " 的别校内容");
        Long foreign = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM post WHERE school = ?", Long.class, OTHER_SCHOOL);

        try {
            List<Long> ids = idsOf(search(token, KW, null));
            assertTrue(ids.contains(mine), "本校内容应能搜到");
            assertFalse(ids.contains(foreign),
                    "⭐⭐⭐ 别校内容不该被搜到 —— 校园围墙是**权限模型的一部分**，"
                            + "搜索必须与列表用同一套围墙。若搜索漏了围墙，"
                            + "用户就能通过搜索看到全校际的内容，"
                            + "而列表里看不到（**一个隐蔽的越权通道**）。实际：" + ids);
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", foreign);
        }

        System.out.println("[srch] ✅ 校园围墙对搜索同样生效（别校内容搜不到）");
    }

    @Test
    @DisplayName("⭐⭐ self_only：作者搜得到，他人搜不到")
    void selfOnlySearchVisibility() throws Exception {
        String token = register();
        Long uid = userIdOf(token);
        createPost(token, "占位帖（创建身份）");
        Long selfOnlyId = insertPostWithStatus(uid, KW + " 的仅自己可见内容", "self_only");

        try {
            assertTrue(idsOf(search(token, KW, null)).contains(selfOnlyId),
                    "⭐ 作者应能搜到自己的 self_only 内容");

            // 游客：搜不到
            JsonNode guest = search(null, KW, SCHOOL);
            assertFalse(idsOf(guest).contains(selfOnlyId),
                    "⭐⭐⭐ 游客不该搜到 self_only 内容 —— 与详情页/列表的可见性口径必须一致。"
                            + "实际：" + idsOf(guest));
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", selfOnlyId);
        }

        System.out.println("[srch] ✅ self_only：作者搜得到 / 游客搜不到");
    }

    @Test
    @DisplayName("⭐ 搜索结果与列表的过滤口径完全一致（双向对比）")
    void searchAndFeedHaveSameVisibility() throws Exception {
        String token = register();
        createPost(token, KW + " 的可见内容");
        Long uid = userIdOf(token);
        Long pendingId = insertPostWithStatus(uid, KW + " 的待审内容", "pending");

        try {
            Set<Long> feedIds = new HashSet<>(idsOf(parse(mockMvc.perform(get("/posts")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk()).andReturn())));
            Set<Long> searchIds = new HashSet<>(idsOf(search(token, KW, null)));

            // 搜索到的每一条都必须在列表里可见
            for (Long id : searchIds) {
                assertTrue(feedIds.contains(id),
                        "⭐⭐ 搜索能搜到的内容，列表里也必须能看到（id=" + id + "）—— "
                                + "若搜到而列表看不到，说明两处口径不一致，"
                                + "搜索成了绕过治理的后门。search=" + searchIds + " feed=" + feedIds);
            }
            assertFalse(searchIds.contains(pendingId), "待审内容两边都不该出现");

            System.out.println("[srch] ✅ 搜索与列表口径一致（搜索结果的每条都在列表里可见）");
        } finally {
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pendingId);
        }
    }

    // ==================================================================================
    //  ⭐ 参数校验与路由
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ /posts/search 不会被 /posts/{id} 抢走（路由正确性）")
    void searchRouteIsNotSwallowedByPathVariable() throws Exception {
        String token = register();

        JsonNode res = search(token, KW, null);

        // 若被 /{id} 抢走，会因为 "search" 无法转成 Long 而报错（400 或 500）
        assertEquals(0, res.path("code").asInt(),
                "⭐⭐ /posts/search 必须命中搜索接口 —— 若被 /posts/{id} 抢走，"
                        + "会因为 \"search\" 无法转成 Long 而失败。"
                        + "这类问题在浏览器里表现为 400，很容易被误认为前端传错了。实际：" + res);

        System.out.println("[srch] ✅ 路由正确：/posts/search 未被 /{id} 抢走");
    }

    @Test
    @DisplayName("⭐ 关键词为空 / 超 32 字被拒")
    void keywordValidation() throws Exception {
        String token = register();

        assertEquals(10001, searchRaw(token, "").path("code").asInt(), "空关键词应被拒");
        assertEquals(10001, searchRaw(token, "keyword=").path("code").asInt(), "空值应被拒");
        assertEquals(10001, search(token, "  ", null).path("code").asInt(),
                "纯空白应被拒（trim 后为空）");
        assertEquals(10001, search(token, "x".repeat(33), null).path("code").asInt(),
                "超 32 字应被拒");
        // 边界：恰好 32 字应通过
        assertEquals(0, search(token, "x".repeat(32), null).path("code").asInt(),
                "恰好 32 字应通过（边界）");

        System.out.println("[srch] ✅ 关键词校验：空/空白/33 字被拒，32 字通过");
    }

    @Test
    @DisplayName("⭐⭐⭐ 关键词注入尝试被安全处理（SQL 语法不被破坏、表完好）")
    void keywordInjectionIsSafe() throws Exception {
        String token = register();
        Long postId = createPost(token, "注入测试内容 " + KW);

        // ⚠️ 这是 SQL 注入的经典入口：关键词被拼进 MATCH(...) AGAINST('...')
        //    若不转义单引号，下面的输入会直接破坏 SQL 语法
        JsonNode evil1 = search(token, "'; DROP TABLE post; --", null);
        assertEquals(0, evil1.path("code").asInt(),
                "⭐⭐ 注入输入不应报错（要么匹配不到、要么被安全处理）。实际："
                        + evil1.path("code").asInt() + "：" + evil1.path("message").asText());
        assertNotNull(postMapper.selectById(postId), "⭐⭐⭐ post 表必须还在（注入未生效）");

        // 单引号本身：不能破坏 SQL
        JsonNode evil2 = search(token, "it's", null);
        assertEquals(0, evil2.path("code").asInt(),
                "⭐⭐ 含单引号的关键词不应破坏 SQL —— 关键词是拼进 MATCH ... AGAINST 的，"
                        + "若不把 ' 转义成 ''，SQL 语法会被破坏。实际："
                        + evil2.path("code").asInt() + "：" + evil2.path("message").asText());

        // 反斜杠与百分号（LIKE 路径的通配符 —— 单字降级时会走 LIKE）
        JsonNode evil3 = search(token, "%", null);
        assertEquals(0, evil3.path("code").asInt(), "⭐ 通配符 % 不应报错（它只是普通字符）");

        // 确认表结构与数据完好
        assertNotNull(postMapper.selectById(postId), "⭐ 表与数据必须完好");

        System.out.println("[srch] ✅ 注入/引号/通配符输入均被安全处理，表与数据完好");
    }

    @Test
    @DisplayName("⭐ 记录一个 MySQL 行为：拉丁词短于 innodb_ft_min_token_size 时搜不到")
    void shortLatinWordIsNotIndexed() throws Exception {
        String token = register();
        createPost(token, "包含 it's 的测试内容");

        // ⭐ 这不是 bug，是 InnoDB 全文索引的固有行为，值得记录下来：
        //    ngram_token_size = 2 只管**中文**；
        //    拉丁词由 innodb_ft_min_token_size 控制（本环境实测为 3）。
        //    因此 "it"（2 字符）与 "s"（1 字符）都**不在索引里**，
        //    搜 "it's" 必然 0 条 —— 转义本身是对的，只是没有可匹配的词元。
        JsonNode res = search(token, "it's", null);
        assertEquals(0, res.path("code").asInt(), "不应报错");
        assertEquals(0, res.path("data").path("list").size(),
                "⚠️ 拉丁词短于 innodb_ft_min_token_size（本环境为 3）时不会被索引 —— "
                        + "这是 InnoDB 全文索引的固有行为，不是本项目的 bug。"
                        + "《数据库设计.md》已记录该变量，若要支持 1-2 字母的英文搜索需调整它并重建索引。");

        System.out.println("[srch] ✅ 已记录：短拉丁词（<3 字符）不被索引（InnoDB 固有行为）");
    }

    @Test
    @DisplayName("⭐ size / cursor 校验与列表一致")
    void sizeAndCursorValidation() throws Exception {
        String token = register();

        assertEquals(10001, searchRaw(token, "keyword=" + KW + "&size=21").path("code").asInt(),
                "size=21 应被拒");
        assertEquals(10001, searchRaw(token, "keyword=" + KW + "&cursor=0").path("code").asInt(),
                "cursor=0 应被拒");
        assertEquals(0, searchRaw(token, "keyword=" + KW + "&size=20").path("code").asInt(),
                "size=20 应通过");

        System.out.println("[srch] ✅ size/cursor 校验与列表一致");
    }

    @Test
    @DisplayName("⭐ 游客搜索必须传 school")
    void guestMustProvideSchool() throws Exception {
        JsonNode res = search(null, KW, null);
        assertEquals(10001, res.path("code").asInt(),
                "⭐ 游客搜索必须显式传 school（与列表同理：让'跨校浏览'成为自觉选择）。实际："
                        + res.path("code").asInt() + " " + res.path("message").asText());

        // 传了 school 就能搜
        assertEquals(0, search(null, KW, SCHOOL).path("code").asInt(),
                "游客传了 school 应能正常搜索");

        System.out.println("[srch] ✅ 游客未传 school → 10001；传了则正常");
    }

    @Test
    @DisplayName("⭐⭐ 搜索限流：登录用户 30 次/分钟后返回 20001")
    void searchRateLimit() throws Exception {
        String token = register();
        createPost(token, KW + " 的限流测试内容");

        int ok = 0;
        for (int i = 1; i <= 30; i++) {
            JsonNode r = search(token, KW, null);
            assertEquals(0, r.path("code").asInt(),
                    "第 " + i + " 次搜索应成功，实际：" + r.path("code").asInt());
            ok++;
        }
        assertEquals(30, ok, "前 30 次都应成功");

        JsonNode over = search(token, KW, null);
        assertEquals(20001, over.path("code").asInt(),
                "⭐⭐ 第 31 次应返回 20001（30 次/分钟）—— 搜索是最容易被脚本批量抓取的接口"
                        + "（keyword 枚举 + 翻页），不限流则整个内容库可以被'用字典跑一遍'拖走。实际："
                        + over.path("code").asInt() + "：" + over.path("message").asText());

        System.out.println("[srch] ✅ 搜索限流：前 30 次成功，第 31 次 → 20001");
    }

    @Test
    @DisplayName("⭐⭐ 游客不限流（避免校园网共享出口 IP 被误伤）")
    void guestIsNotRateLimited() throws Exception {
        // 游客没有 userId，按 IP 限流会让"一个人刷搜索，整栋宿舍楼用不了"
        for (int i = 1; i <= 35; i++) {
            JsonNode r = search(null, KW, SCHOOL);
            assertEquals(0, r.path("code").asInt(),
                    "⭐ 第 " + i + " 次游客搜索应成功（游客不限流）—— 校园网出口 IP 共享，"
                            + "按 IP 限流会误伤整栋宿舍楼。实际：" + r.path("code").asInt());
        }
        System.out.println("[srch] ✅ 游客不限流（连续 35 次均成功）");
    }

    // ==================================================================================
    //  ⭐ 分页与出参
    // ==================================================================================

    @Test
    @DisplayName("⭐ 游标分页：多页取完不重不漏")
    void searchPaginationWorks() throws Exception {
        String token = register();
        Set<Long> expected = new HashSet<>();
        for (int i = 1; i <= 7; i++) {
            expected.add(createPost(token, KW + " 的第 " + i + " 条内容"));
        }

        Set<Long> collected = new HashSet<>();
        List<Long> order = new ArrayList<>();
        Long cursor = null;
        int pages = 0;
        while (pages < 15) {
            var req = get("/posts/search").param("keyword", KW).param("size", "3");
            if (cursor != null) {
                req = req.param("cursor", String.valueOf(cursor));
            }
            req = req.header("Authorization", "Bearer " + token);
            JsonNode res = parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());

            List<Long> ids = idsOf(res);
            collected.addAll(ids);
            order.addAll(ids);
            pages++;
            if (!res.path("data").path("hasMore").asBoolean()) {
                break;
            }
            cursor = res.path("data").path("nextCursor").asLong();
        }

        assertTrue(collected.containsAll(expected),
                "⭐ 分页应能取到全部 7 条。期望包含 " + expected + "，实际 " + collected);
        assertEquals(order.size(), new HashSet<>(order).size(), "不应有重复条目");

        System.out.println("[srch] ✅ 搜索游标分页：" + pages + " 页取到全部 7 条，不重不漏");
    }

    @Test
    @DisplayName("⭐⭐ 搜索出参字段与列表一致，且不含身份标识")
    void searchResponseFieldsAreSafe() throws Exception {
        String token = register();
        createPost(token, KW + " 的字段检查内容");

        JsonNode res = search(token, KW, null);
        JsonNode item = res.path("data").path("list").get(0);
        assertNotNull(item, "应有结果");

        for (String field : List.of("postId", "displayName", "avatarSeed", "content",
                "images", "emotionTag", "likeCount", "liked", "favorited", "createdAt")) {
            assertTrue(item.has(field), "⭐ 搜索出参应含字段 " + field + "，实际：" + fieldNames(item));
        }
        for (String forbidden : List.of("userId", "anonymousIdentityId", "phone", "ip")) {
            assertFalse(item.has(forbidden),
                    "⭐⭐⭐ 搜索出参绝不能含 " + forbidden + "（与列表同理）。实际：" + fieldNames(item));
        }

        System.out.println("[srch] ✅ 搜索出参字段与列表一致且无身份标识");
    }

    private List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
