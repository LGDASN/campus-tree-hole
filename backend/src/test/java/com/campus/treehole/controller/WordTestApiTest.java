package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.SensitiveWord;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.SensitiveWordMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.WordFilterService;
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
 * ⭐⭐ 词条匹配测试接口的验证 —— {@code POST /words/test}（《接口文档.md》3.9.5）。
 *
 * <p><b>本类守的四条线</b>：
 * <ol>
 *   <li><b>⭐⭐⭐ 必须返回 {@code normalizedText}</b> —— 没有它，管理员看到
 *       「我测的文本里没有这个词，怎么命中了」会无法理解。这是本接口的核心价值</li>
 *   <li><b>⭐⭐⭐ 只读：不落库、不影响 {@code hitCount}</b>（文档明确要求）</li>
 *   <li><b>⭐⭐ 测出来的结果必须与线上真实判定一致</b> ——
 *       否则调试工具<b>反过来误导人</b>，比没有更糟</li>
 *   <li><b>⭐ 路由不被 {@code /words/{id}} 抢走</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class WordTestApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private SensitiveWordMapper sensitiveWordMapper;
    @Autowired private WordFilterService wordFilterService;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_ADMIN = "13990000111";
    private static final String PHONE_USER = "13990000112";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";
    private static final String TEST_PREFIX = "测试词条-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        // ⭐ 只清理自己造的词条（绝不 blanket 复位，见 WordAdminApiTest 的说明）
        jdbcTemplate.update("DELETE FROM sensitive_word WHERE word LIKE ?", TEST_PREFIX + "%");

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            cacheUtil.delete("treehole:rate:post:" + u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));

        try {
            wordFilterService.reload();
        } catch (Exception ignored) {
            // 清理阶段重建失败不影响用例结果
        }
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /**
     * JSON 节点是否表示"空"。
     *
     * <p><b>⚠️ 必须同时认 {@code null} 与「字段缺失」</b>：Jackson 的 {@code NON_NULL}
     * 会把值为 null 的字段**整个省略**，此时 {@code path()} 返回 {@code MissingNode}，
     * 而它的 {@code isNull()} 是 {@code false}。
     * 只写 {@code isNull()} 会得到 {@code ""}（空字符串）从而误判。
     * （本项目在 {@code PostDetailApiTest} 的 {@code destroyAt} 断言上踩过这个坑。）
     */
    private static boolean isNullNode(JsonNode node) {
        return node == null || node.isNull() || node.isMissingNode();
    }
    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String registerAs(String phone, String role) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);

        if ("user".equals(role)) {
            return reg.path("data").path("token").asText();
        }
        jdbcTemplate.update("UPDATE user SET role = ? WHERE phone = ?", role, phone);
        return parse(mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn()).path("data").path("token").asText();
    }

    private JsonNode test(String token, String text) throws Exception {
        var req = post("/words/test")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("text", text)));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private Long createWord(String token, String word, String matchType, String category, String action)
            throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("word", word);
        b.put("matchType", matchType);
        b.put("category", category);
        b.put("action", action);
        b.put("enabled", true);
        b.put("remark", "用于词条匹配测试");
        JsonNode r = parse(mockMvc.perform(post("/words")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(b)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, r.path("code").asInt(), "建词失败：" + r);
        return r.path("data").path("wordId").asLong();
    }

    private long hitCountOf(String word) {
        SensitiveWord w = sensitiveWordMapper.selectOne(
                new LambdaQueryWrapper<SensitiveWord>().eq(SensitiveWord::getWord, word).last("LIMIT 1"));
        return w == null || w.getHitCount() == null ? -1 : w.getHitCount();
    }

    // ==================================================================================
    //  ⭐⭐⭐ normalizedText 必须返回（本接口的核心价值）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 返回 normalizedText，解释「我文本里没有这个词为什么命中了」")
    void returnsNormalizedText() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        // 种子里已有「傻子」（log）/「加微信」（replace），间隔符变体应命中
        JsonNode res = test(admin, "傻*子 出现在这里");

        assertEquals(0, res.path("code").asInt(), "测试应成功：" + res);
        String normalized = res.path("data").path("normalizedText").asText();
        assertNotNull(normalized, "⭐⭐⭐ 必须返回 normalizedText");
        assertFalse(normalized.isEmpty(), "normalizedText 不应为空");

        assertEquals("傻*子 出现在这里".replace("*", "").replace(" ", ""), normalized,
                "⭐⭐⭐ normalizedText 应是**去掉间隔符后**的文本 —— "
                        + "本接口的核心价值就在这里：输入里写的是「傻*子」，"
                        + "归一化后是「傻子」，所以命中了词条「傻子」。"
                        + "**没有这个字段，管理员会以为「我文本里明明没有这个词，怎么命中了」**。实际："
                        + normalized);

        assertTrue(res.path("data").path("matched").asBoolean(),
                "应标记为命中");
        System.out.println("[wtest] ✅ normalizedText =「" + normalized + "」（间隔符已被去掉）");
    }

    @Test
    @DisplayName("⭐⭐ matchedForm 展示「实际命中的片段」，与词条原文对照")
    void matchedFormExplainsWhyHit() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode res = test(admin, "这里有傻*子");
        JsonNode matches = res.path("data").path("matches");
        assertTrue(matches.size() > 0, "应有命中");

        JsonNode first = matches.get(0);
        assertEquals("傻子", first.path("word").asText(), "命中词条原文应为「傻子」");
        assertEquals("傻子", first.path("matchedForm").asText(),
                "⭐⭐ matchedForm 应是**归一化文本里实际命中的片段**（傻子），"
                        + "而输入里是「傻*子」—— 两者对照，管理员立刻明白间隔符被去掉了。实际："
                        + first.path("matchedForm").asText());
        assertEquals("contains", first.path("matchType").asText(),
                "⭐ 应带 matchType，字面命中为 contains（这是本实现补充的字段，"
                        + "因为字面命中与拼音命中的处置规则完全不同）");

        System.out.println("[wtest] ✅ matchedForm 对照：word=傻子 / matchedForm=傻子（输入是 傻*子）");
    }

    // ==================================================================================
    //  ⭐⭐⭐ 只读：不落库、不影响 hitCount
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 测试不污染 hitCount（反复调试不该把命中数刷高）")
    void testDoesNotPolluteHitCount() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "不计命中";
        createWord(admin, word, "contains", "abuse", "intercept");

        long before = hitCountOf(word);
        assertEquals(0L, before, "新词条 hitCount 应为 0");

        // ⭐ 连续测 10 次
        for (int i = 1; i <= 10; i++) {
            JsonNode r = test(admin, "反复测试 " + word + " 第 " + i + " 次");
            assertTrue(r.path("data").path("matched").asBoolean(), "第 " + i + " 次应命中");
        }

        assertEquals(before, hitCountOf(word),
                "⭐⭐⭐ 测试**不得**影响 hitCount —— 否则一个反复调试的管理员会把某词的命中数刷到很高，"
                + "而「命中次数」是词库优化的核心依据（长期零命中=废词、高命中=查误伤），"
                + "被测试污染后这个依据就废了。文档 3.9.5 明确要求本接口只读");

        System.out.println("[wtest] ✅ 连续测试 10 次，hitCount 恒为 0");
    }

    @Test
    @DisplayName("⭐⭐⭐ 测试不落库（不产生任何评论/帖子/审核任务）")
    void testDoesNotWriteAnyTable() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        Integer postsBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM post", Integer.class);
        Integer commentsBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comment", Integer.class);
        Integer tasksBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_task", Integer.class);
        Integer logsBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class);

        test(admin, "这里有傻子和加微信");

        assertEquals(postsBefore, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM post", Integer.class),
                "⭐⭐ 测试不该产生帖子");
        assertEquals(commentsBefore, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comment", Integer.class),
                "⭐⭐ 测试不该产生评论");
        assertEquals(tasksBefore, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_task", Integer.class),
                "⭐⭐ 测试不该产生审核任务");
        assertEquals(logsBefore, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class),
                "⭐ 测试是只读调试操作，**不记 EDIT_WORD** —— "
                        + "否则审计日志会被「管理员试了 50 次词」淹没，"
                        + "真正需要追溯的变更反而找不到");

        System.out.println("[wtest] ✅ 测试后 post/comment/audit_task/operation_log 均无新增");
    }

    // ==================================================================================
    //  ⭐⭐ 结果必须与线上真实判定一致
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 测试结果与线上真实判定一致（同一套检测逻辑）")
    void testMatchesRealVerdict() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        List<String> samples = List.of(
                "傻*子 出现在这里",          // 间隔符变体
                "这里有加微信",              // 字面命中 replace
                "这是ＡＢＣ全角",            // 全角变体
                "完全干净的一句话",           // 无命中
                "有事就jiaweixin聊");        // 拼音变体

        for (String text : samples) {
            JsonNode r = test(admin, text).path("data");
            // ⚠️ Jackson 的 NON_NULL 会**省略** null 字段，此时 path() 返回 MissingNode ——
            //    而 MissingNode.isNull() 是 false（本项目在 PostDetailApiTest 踩过同一个坑）。
            //    因此必须同时判 isNull() 与 isMissingNode()。
            String testAction = isNullNode(r.path("finalAction")) ? null : r.path("finalAction").asText();

            // ⭐ 服务端真实检测（与线上发帖走的是同一个方法）
            String realAction = wordFilterService.check(text).getAction();

            assertEquals(realAction, testAction,
                    "⭐⭐⭐ 测试接口的动作必须与线上真实判定**完全一致** —— "
                            + "两者若分叉，管理员会照着错误结论去调词库，"
                            + "**调试工具反过来误导人，比没有更糟**。文本：" + text
                            + "，测试=" + testAction + "，真实=" + realAction);

            // ⭐ 命中条目数也应一致
            assertEquals(wordFilterService.check(text).getHitCount(), r.path("matches").size(),
                    "命中条数也应一致，文本：" + text);
        }

        System.out.println("[wtest] ✅ 5 条样本：测试结果与真实判定完全一致");
    }

    @Test
    @DisplayName("⭐⭐ finalAction 取最严重动作")
    void finalActionIsMostSevere() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        // 「傻子」=log、「加微信」=replace、「废物」=intercept 同时出现
        JsonNode res = test(admin, "傻子 加微信 废物 都在这里");

        assertEquals("intercept", res.path("data").path("finalAction").asText(),
                "⭐⭐ 三档同现应取最严重的 intercept（reject > intercept > replace > log）。实际："
                        + res.path("data").path("finalAction").asText());
        assertTrue(res.path("data").path("matches").size() >= 3,
                "三条命中都应列出（便于管理员逐条核对），实际："
                        + res.path("data").path("matches").size());

        System.out.println("[wtest] ✅ finalAction = intercept（三档同现取最严重）");
    }

    @Test
    @DisplayName("⭐ 无命中时 matched=false 且 finalAction 为 null")
    void cleanTextHasNoAction() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode data = test(admin, "今天天气不错，去图书馆复习").path("data");

        assertFalse(data.path("matched").asBoolean(), "matched 应为 false");
        assertTrue(isNullNode(data.path("finalAction")),
                "⭐ 无命中时 finalAction 应为 null（与 log 不同：log 是命中了但只记录）");
        assertEquals(0, data.path("matches").size(), "matches 应为空数组");

        System.out.println("[wtest] ✅ 干净文本：matched=false / finalAction=null");
    }

    // ==================================================================================
    //  ⭐ 拼音变体也要能在测试接口里看出来
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 拼音命中在测试结果里可辨识（matchType=pinyin，位置为 -1）")
    void pinyinHitIsVisible() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode data = test(admin, "有事就jiaweixin聊").path("data");
        JsonNode matches = data.path("matches");

        JsonNode pinyinHit = null;
        for (JsonNode m : matches) {
            if ("pinyin".equals(m.path("matchType").asText())) {
                pinyinHit = m;
                break;
            }
        }
        assertNotNull(pinyinHit,
                "⭐⭐ 拼音变体命中应出现在结果里，且 matchType=pinyin —— "
                        + "若不带这个字段，管理员看到「命中了、动作是 log」会以为词条配错了，"
                        + "实际是「拼音命中被降级了」。实际命中：" + matches);

        assertEquals("加微信", pinyinHit.path("word").asText(),
                "⭐ word 应是词条原文（加微信），不是拼音串");
        assertEquals(-1, pinyinHit.path("start").asInt(),
                "⭐⭐ 拼音命中的位置在拼音串上、与原文无对应关系，必须为 -1（不可用于定位/替换）");
        assertEquals("jiaweixin", pinyinHit.path("matchedForm").asText(),
                "⭐⭐ matchedForm 应是该词条的**紧凑拼音**，明确告诉管理员「是以拼音形式命中的」—— "
                        + "而不是编一个看似合理的下标。实际：" + pinyinHit.path("matchedForm").asText());

        System.out.println("[wtest] ✅ 拼音命中可辨识：matchType=pinyin, start=-1, matchedForm=jiaweixin");
    }

    // ==================================================================================
    //  ⭐ 其它字段与边界
    // ==================================================================================

    @Test
    @DisplayName("⭐ 返回耗时与词库版本号")
    void returnsCostAndVersion() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode data = test(admin, "这里有傻子").path("data");

        assertTrue(data.has("costMs"), "应返回 costMs（管理员直观看到检测耗时，正常应 <50ms）");
        long cost = data.path("costMs").asLong();
        assertTrue(cost >= 0 && cost < 50,
                "⭐ 单次检测耗时应在 50ms 内（文档 T-WORD-008 的验收标准），实际：" + cost + "ms");

        String version = data.path("wordVersion").asText();
        assertFalse(version.isEmpty(),
                "⭐ 应返回 wordVersion —— 它回答「这次测试用的是哪一版词库」："
                        + "刚加完词却测不出命中时，第一个要排除的就是「内存词库还没替换」");

        System.out.println("[wtest] ✅ costMs=" + cost + "ms, wordVersion=" + version);
    }

    @Test
    @DisplayName("⭐⭐ /words/test 不被 /words/{id} 抢走（路由正确性）")
    void testRouteIsNotSwallowed() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode res = test(admin, "路由测试：这里有傻子");

        assertEquals(0, res.path("code").asInt(),
                "⭐⭐ /words/test 必须命中测试接口 —— 若被 PUT/DELETE 的 /{id} 抢走，"
                        + "会因为 \"test\" 无法转成 Long 而失败，"
                        + "在浏览器里表现为 400，很容易被误认为前端传错了参数。实际：" + res);
        assertTrue(res.path("data").has("normalizedText"),
                "⭐ 应返回测试接口特有的 normalizedText（不是别的接口的响应）");

        System.out.println("[wtest] ✅ 路由正确：/words/test 未被 /{id} 抢走");
    }

    @Test
    @DisplayName("⭐ 文本为空 / 超 2000 字被拒")
    void textValidation() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        assertEquals(10001, test(admin, "").path("code").asInt(), "空文本应被拒");
        assertEquals(10001, test(admin, "   ").path("code").asInt(), "纯空白应被拒");
        assertEquals(10001, test(admin, "好".repeat(2001)).path("code").asInt(), "超 2000 字应被拒");

        JsonNode ok = test(admin, "好".repeat(2000));
        assertEquals(0, ok.path("code").asInt(), "恰好 2000 字应通过（边界）");

        System.out.println("[wtest] ✅ 文本校验：空/空白/2001 字被拒，2000 字通过");
    }

    @Test
    @DisplayName("⭐⭐ 只有管理员能调用")
    void onlyAdminCanTest() throws Exception {
        String user = registerAs(PHONE_USER, "user");

        assertEquals(10003, test(user, "这里有傻子").path("code").asInt(),
                "⭐⭐ 词条测试能暴露整份词库的命中规则，只应对管理员开放");
        assertEquals(10002, test(null, "这里有傻子").path("code").asInt(),
                "未登录应 10002");

        System.out.println("[wtest] ✅ 权限：普通用户 10003 / 未登录 10002");
    }

    @Test
    @DisplayName("⭐ 新建的词条立刻能被测试命中（配合热更新）")
    void newWordIsTestableImmediately() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "立即可测";

        JsonNode before = test(admin, "文本里有" + word).path("data");
        assertFalse(before.path("matched").asBoolean(), "加词之前不该命中");

        createWord(admin, word, "contains", "abuse", "reject");

        JsonNode after = test(admin, "文本里有" + word).path("data");
        assertTrue(after.path("matched").asBoolean(),
                "⭐ 新增词条后应**立即可测出命中** —— 这依赖 create 时的 reload()；"
                        + "若热更新没做，管理员会以为「加了词也不生效」，"
                        + "从而反复加/删词条");
        assertEquals("reject", after.path("finalAction").asText(), "动作应为 reject");

        System.out.println("[wtest] ✅ 新增词条立即可被测试命中");
    }

    @Test
    @DisplayName("⭐ 停用的词条不参与匹配（测试也能体现）")
    void disabledWordDoesNotMatch() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "停用词";

        Long id = createWord(admin, word, "contains", "abuse", "reject");
        assertTrue(test(admin, "文本里有" + word).path("data").path("matched").asBoolean(),
                "启用时应命中");

        // 停用
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("word", word);
        b.put("matchType", "contains");
        b.put("category", "abuse");
        b.put("action", "reject");
        b.put("enabled", false);
        b.put("remark", "停用以验证不参与匹配");
        assertEquals(0, parse(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .put("/words/" + id)
                                .header("Authorization", "Bearer " + admin)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(b)))
                .andExpect(status().isOk()).andReturn()).path("code").asInt());

        JsonNode after = test(admin, "文本里有" + word).path("data");
        assertFalse(after.path("matched").asBoolean(),
                "⭐ 停用的词条不该参与匹配 —— 自动机只加载 enabled=1 的词条，"
                        + "测试接口也应体现这一点（它走的是同一个内存词库）");

        System.out.println("[wtest] ✅ 停用词条不参与匹配");
    }

    @Test
    @DisplayName("⭐ 词条不存在时也不报错（无命中即空结果）")
    void sanitizedForCleanInput() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode data = test(admin, "这是一段完全无关的文字，不含任何敏感词").path("data");
        assertTrue(isNullNode(data.path("finalAction")),
                "无命中时 finalAction 应为 null（NON_NULL 下该字段会被省略，"
                        + "所以既要认 null 也要认缺失）。实际：" + data.path("finalAction"));
        assertEquals(0, data.path("matches").size(), "命中列表应为空数组（不是 null）");

        System.out.println("[wtest] ✅ 无命中 → finalAction=null, matches=[]");
    }
}
