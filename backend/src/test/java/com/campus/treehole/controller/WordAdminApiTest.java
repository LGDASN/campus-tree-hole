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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 敏感词库管理端到端验证 —— {@code /words}（《接口文档.md》3.9.1~3.9.4）。
 *
 * <p><b>本类覆盖的几条硬要求</b>：
 * <ol>
 *   <li><b>⭐⭐⭐ 正则必须先试编译</b> —— 非法正则若入库，<b>会让整个词库加载失败、
 *       全站检测瘫痪</b>。必须返回 {@code 10001} 且<b>不落库</b></li>
 *   <li><b>⭐⭐ 写操作必须触发热更新</b> —— 只改库不重建自动机，
 *       等于"后台显示已修改、实际检测仍是旧的"，而这种不一致从界面上完全看不出来</li>
 *   <li><b>⭐ 唯一索引</b> {@code uk_word_category(word, category)} → {@code 20004}</li>
 *   <li><b>⭐⭐ 物理删除</b>（不是软删除）+ 删除后立即生效</li>
 *   <li><b>⭐ 权限</b>：普通用户 / 审核员都不能动词库</li>
 *   <li><b>⭐⭐ 写操作记 {@code EDIT_WORD}</b>，且快照<b>不含词条原文</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class WordAdminApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private SensitiveWordMapper sensitiveWordMapper;
    @Autowired private WordFilterService wordFilterService;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_USER = "13990000101";
    private static final String PHONE_AUDITOR = "13990000102";
    /** 管理员用固定号码，若已存在则直接改角色 */
    private static final String PHONE_ADMIN = "13990000103";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    /** 本类创建的词条统一用这个前缀，便于清理时不误删种子词 */
    private static final String TEST_PREFIX = "测试词条-";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);

        // ⭐ 只删本类创建的词条（TEST_PREFIX），绝不碰种子词。
        //
        // ⚠️⚠️ 这里**不能**用「把非测试词条一律 enabled=1」这种"复位"写法：
        //    seed.sql 里 politics 分类的占位词是**刻意 enabled=0** 的
        //    （注释：「真实涉政词不入仓库；本条仅示意分类结构，不参与匹配」），
        //    一条 blanket UPDATE 就会把它启用，等于**悄悄改变了种子数据的语义**，
        //    而测试全绿、没人会发现。本类第一版就犯过这个错。
        //    正确做法：只清理自己造的数据，别人的状态一概不碰。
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

        // 最后重建一次，让内存词库回到干净状态（本类大量改动词库）
        try {
            wordFilterService.reload();
        } catch (Exception ignored) {
            // 清理阶段重建失败不应让用例失败（下一类会自己 reload）
        }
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

    /** 注册并把角色改成指定值（admin / auditor / user） */
    private String registerAs(String phone, String role) throws Exception {
        String token = register(phone);
        if (!"user".equals(role)) {
            jdbcTemplate.update("UPDATE user SET role = ? WHERE phone = ?", role, phone);
            // ⭐ 角色写在 DB，但 token 里的角色是签发时的快照 —— 重新登录拿到新角色
            token = parse(mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "phone", phone, "password", PASSWORD))))
                    .andExpect(status().isOk()).andReturn()).path("data").path("token").asText();
        }
        return token;
    }

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Map<String, Object> body(String suffix, String matchType, String category,
                                     String action, Boolean enabled) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("word", TEST_PREFIX + suffix);
        m.put("matchType", matchType);
        m.put("category", category);
        m.put("action", action);
        if (enabled != null) {
            m.put("enabled", enabled);
        }
        m.put("remark", "集成测试：验证词库管理接口");
        return m;
    }

    private JsonNode createWord(String token, Map<String, Object> body) throws Exception {
        return parse(mockMvc.perform(post("/words")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode updateWord(String token, Long id, Map<String, Object> body) throws Exception {
        return parse(mockMvc.perform(put("/words/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode deleteWord(String token, Long id) throws Exception {
        return parse(mockMvc.perform(delete("/words/" + id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    /**
     * 词库列表。
     *
     * <p><b>⚠️ 参数必须走 {@code .param(...)}，不能手写进 URL</b>：
     * MockMvc 不会解码手写 URL 里的请求串，
     * 于是 {@code keyword=测试词条} 会被当成字面量 {@code %E6%B5%8B...} 绑定，
     * 表现为「关键词永远查不到东西」—— 而真实 HTTP 请求没有这个问题。
     * （本项目在 FeedApiTest 也踩过同一个坑。）
     */
    private JsonNode listWords(String token, Map<String, String> params) throws Exception {
        var req = get("/words");
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                req = req.param(e.getKey(), e.getValue());
            }
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    /** 构造查询参数（便于 Map.of 表达非 ASCII 值） */
    private Map<String, String> params(Map<String, String> m) {
        return m;
    }
    /** 直接查库（绕开内存快照），确认数据真的落库/删除了 */
    private SensitiveWord dbWord(String word, String category) {
        return sensitiveWordMapper.selectOne(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getWord, word)
                .eq(SensitiveWord::getCategory, category));
    }

    private long dbCount(String word) {
        return sensitiveWordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getWord, word));
    }

    // ==================================================================================
    //  ⭐⭐⭐ 正则必须先试编译（本类最重要的一条）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 非法正则在入库前被拒（否则整个词库加载会失败、全站检测瘫痪）")
    void invalidRegexIsRejectedBeforePersist() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        Map<String, Object> bad = body("非法正则", "regex", "abuse", "reject", true);
        bad.put("word", TEST_PREFIX + "([未闭合");

        JsonNode res = createWord(admin, bad);

        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐⭐ 非法正则必须返回 10001 —— 它若入库，重建自动机时"
                        + "**整个词库加载都会失败**，全站内容检测瘫痪。"
                        + "一个错误的词条能废掉整套治理能力，所以必须在写库之前拦住。实际："
                        + res.path("code").asInt() + "：" + res.path("message").asText());
        assertTrue(res.path("message").asText().contains("正则"),
                "提示应指出是正则问题，实际：" + res.path("message").asText());

        // ⭐ 关键：**不落库**
        assertEquals(0, dbCount(TEST_PREFIX + "([未闭合"),
                "⭐⭐ 被拒的词条绝不能落库 —— 落库就等于埋了一颗"
                        + "「下次重建词库时全站检测瘫痪」的雷");

        // ⭐ 词库仍然可用（没被这个坏正则搞坏）
        assertEquals(0, wordFilterService.currentWordCount() < 1 ? 1 : 0,
                "词库仍应有词条（种子词在），说明未被非法正则破坏");
        System.out.println("[word] ✅ 非法正则 → 10001 且未落库");
    }

    @Test
    @DisplayName("⭐⭐ 修改时把 matchType 改成 regex，也按新值校验正则")
    void invalidRegexOnUpdateIsRejected() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long id = createWord(admin, body("改成正则", "contains", "abuse", "log", true))
                .path("data").path("wordId").asLong();

        Map<String, Object> change = new LinkedHashMap<>();
        change.put("word", "([又未闭合");
        change.put("matchType", "regex");
        change.put("category", "abuse");
        change.put("action", "log");
        change.put("remark", "改成非法正则");

        JsonNode res = updateWord(admin, id, change);

        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐ 修改时同样必须校验 —— 且必须按**改后的最终 matchType** 判断："
                        + "若只看旧值（contains）就会放过这个非法正则。实际："
                        + res.path("code").asInt());

        SensitiveWord after = sensitiveWordMapper.selectById(id);
        assertEquals("contains", after.getMatchType(),
                "⭐⭐ 被拒的修改**不得部分生效** —— 若 matchType 已被写成 regex 而 word 没改，"
                        + "库里就留下一条非法正则，下次重建照样炸。实际："
                        + after.getMatchType());
        System.out.println("[word] ✅ 修改成非法正则 → 10001，且未部分生效");
    }

    // ==================================================================================
    //  ⭐⭐ 写操作必须触发热更新
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 新增词条后立即生效（热更新，无需重启）")
    void createReloadsImmediately() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "热更新验证";

        int before = wordFilterService.currentWordCount();
        JsonNode res = createWord(admin, body("热更新验证", "contains", "abuse", "reject", true));

        assertEquals(0, res.path("code").asInt(), "新增应成功：" + res);
        assertTrue(res.path("data").path("reloaded").asBoolean(),
                "⭐⭐ reloaded 必须为 true —— 它回答的是「我加的这个词现在生效了吗」，"
                        + "而这个问题与「数据存进库了没有」是两件独立的事");
        assertNotNull(res.path("data").path("reloadCostMs").asText(null),
                "⭐ 应返回重建耗时（评估「词库规模 → 热更新代价」的唯一数字依据）");

        assertEquals(before + 1, wordFilterService.currentWordCount(),
                "⭐⭐ 内存词库的词条数必须立刻 +1 —— 若只改库不重建自动机，"
                        + "就会出现「后台显示已修改、实际检测仍是旧的」，"
                        + "而这种不一致**从界面上完全看不出来**");

        // ⭐ 真正生效：检测立刻能命中
        assertEquals("reject", wordFilterService.check(word).getAction(),
                "⭐⭐ 新增的词条必须**立刻能拦住内容**，而不是等下一次重启");
        System.out.println("[word] ✅ 新增 → reloaded=true，检测立刻生效");
    }

    @Test
    @DisplayName("⭐⭐ 删除词条后立即失效（热更新）")
    void deleteReloadsImmediately() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "待删除验证";

        Long id = createWord(admin, body("待删除验证", "contains", "abuse", "reject", true))
                .path("data").path("wordId").asLong();
        assertEquals("reject", wordFilterService.check(word).getAction(), "先确认它生效了");

        JsonNode res = deleteWord(admin, id);

        assertEquals(0, res.path("code").asInt(), "删除应成功：" + res);
        assertTrue(res.path("data").path("reloaded").asBoolean(), "删除后也应重建");
        assertNull(wordFilterService.check(word).getAction(),
                "⭐⭐ 删除后必须**立刻不再命中** —— 否则管理员以为删掉了，"
                        + "实际拦截还在继续，会反复排查「为什么删了还拦」");
        System.out.println("[word] ✅ 删除 → 立刻失效");
    }

    @Test
    @DisplayName("⭐⭐ 修改动作为 log 后立刻降级（不再阻断）")
    void updateActionTakesEffectImmediately() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "降级验证";

        Long id = createWord(admin, body("降级验证", "contains", "abuse", "reject", true))
                .path("data").path("wordId").asLong();
        assertEquals("reject", wordFilterService.check(word).getAction(), "初始为 reject");

        Map<String, Object> change = new LinkedHashMap<>();
        change.put("word", word);
        change.put("matchType", "contains");
        change.put("category", "abuse");
        change.put("action", "log");
        change.put("remark", "误伤，降级为仅记录");

        assertEquals(0, updateWord(admin, id, change).path("code").asInt());

        assertEquals("log", wordFilterService.check(word).getAction(),
                "⭐⭐ 改成 log 后必须**立刻不再阻断** —— 这是文档 3.9.3 的运营原则："
                        + "「误伤时优先降级动作而不是删词」，若降级不生效，"
                        + "管理员会以为降级没用，转而直接删词（那会让该词再次畅通无阻）");
        System.out.println("[word] ✅ 改动作 → 立刻生效（reject → log）");
    }

    // ==================================================================================
    //  ⭐ 唯一索引与取值校验
    // ==================================================================================

    @Test
    @DisplayName("⭐ 同分类下词条重复 → 20004（唯一索引）")
    void duplicateWordInSameCategory() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        assertEquals(0, createWord(admin, body("重复", "contains", "abuse", "log", true))
                .path("code").asInt(), "首次新增应成功");

        JsonNode dup = createWord(admin, body("重复", "contains", "abuse", "log", true));
        assertEquals(20004, dup.path("code").asInt(),
                "⭐ 同分类下同名词条应返回 20004（uk_word_category）。实际："
                        + dup.path("code").asInt() + "：" + dup.path("message").asText());

        // ⭐ 不同分类下同名是允许的（唯一键是 word + category）
        assertEquals(0, createWord(admin, body("重复", "contains", "ad", "log", true))
                .path("code").asInt(),
                "⭐ 不同分类下允许同名词条 —— 唯一索引是 (word, category)，不是 word 单列");
        System.out.println("[word] ✅ 同分类重复 → 20004；跨分类同名允许");
    }

    @Test
    @DisplayName("⭐ 分类 / 动作 / 匹配方式取值非法 → 10001")
    void invalidEnumValuesAreRejected() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        assertEquals(10001, createWord(admin, body("坏分类", "contains", "不存在的分类", "log", true))
                .path("code").asInt(), "非法分类应被拒（Bean Validation）");
        assertEquals(10001, createWord(admin, body("坏动作", "contains", "abuse", "block", true))
                .path("code").asInt(), "非法动作应被拒");
        assertEquals(10001, createWord(admin, body("坏匹配", "startsWith", "abuse", "log", true))
                .path("code").asInt(), "非法匹配方式应被拒");
        assertEquals(0, dbCount(TEST_PREFIX + "坏动作"), "被拒的词条不应落库");

        System.out.println("[word] ✅ 取值校验：坏分类/坏动作/坏匹配均 10001");
    }

    @Test
    @DisplayName("⭐⭐ 缺 remark 被拒（因为它是审计日志的理由）")
    void missingRemarkIsRejected() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Map<String, Object> noRemark = body("无备注", "contains", "abuse", "log", true);
        noRemark.remove("remark");

        JsonNode res = createWord(admin, noRemark);

        assertEquals(10001, res.path("code").asInt(),
                "⭐⭐ remark 必填（文档标选填，本实现收紧）—— 它同时是操作日志的理由，"
                        + "operation_log.reason 是 NOT NULL，为空会让日志插入失败"
                        + "**并被静默吞掉**，这次变更就没有审计记录。实际：" + res.path("code").asInt());
        System.out.println("[word] ✅ 缺 remark → 10001");
    }

    // ==================================================================================
    //  ⭐ 列表与筛选
    // ==================================================================================

    @Test
    @DisplayName("⭐ 列表分页 + 筛选（分类/动作/启用/关键词）")
    void listWithFilters() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        createWord(admin, body("筛选A", "contains", "abuse", "log", true));
        createWord(admin, body("筛选B", "contains", "abuse", "reject", false));
        createWord(admin, body("筛选C", "contains", "ad", "log", true));

        // ---- 关键词 ----
        JsonNode byKeyword = listWords(admin, params(Map.of("keyword", TEST_PREFIX + "筛选", "size", "100")));
        assertEquals(0, byKeyword.path("code").asInt(), "查询应成功：" + byKeyword);
        assertTrue(byKeyword.path("data").path("total").asLong() >= 3,
                "关键词应能查出 3 条，实际：" + byKeyword.path("data").path("total").asLong());

        // ---- 分类 + 动作 ----
        JsonNode byCat = listWords(admin, params(Map.of("keyword", TEST_PREFIX + "筛选", "category", "abuse")));
        assertTrue(byCat.path("data").path("total").asLong() >= 2, "abuse 分类应有 2 条");

        JsonNode byAction = listWords(admin, params(Map.of("keyword", TEST_PREFIX, "action", "reject", "category", "abuse")));
        long rejectTotal = byAction.path("data").path("total").asLong();
        assertTrue(rejectTotal >= 1, "abuse + reject 至少有 1 条");

        // ---- 启用状态（⭐ false 与"不传"必须不同）----
        JsonNode disabled = listWords(admin, params(Map.of("keyword", TEST_PREFIX, "enabled", "false")));
        for (JsonNode item : disabled.path("data").path("list")) {
            assertFalse(item.path("enabled").asBoolean(),
                    "⭐ enabled=false 必须只返回停用词条 —— "
                            + "若把 false 与「不传」当成同一件事，筛选就完全失效了");
        }

        System.out.println("[word] ✅ 列表筛选：关键词/分类/动作/启用状态均生效");
    }

    @Test
    @DisplayName("⭐ 分页结构：page/size/total 齐全，且 size 超限被拒")
    void listPagination() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode res = listWords(admin, params(Map.of("page", "1", "size", "5")));
        assertEquals(0, res.path("code").asInt());
        assertEquals(1, res.path("data").path("page").asInt(), "应回显 page");
        assertEquals(5, res.path("data").path("size").asInt(), "应回显 size");
        assertNotNull(res.path("data").path("total"), "应返回 total（管理端要显示「共 N 条」）");
        assertTrue(res.path("data").path("list").size() <= 5, "每页条数不应超过 size");

        assertEquals(10001, listWords(admin, params(Map.of("size", "101"))).path("code").asInt(), "size 超 100 应被拒");
        assertEquals(10001, listWords(admin, params(Map.of("page", "0"))).path("code").asInt(), "page=0 应被拒");

        System.out.println("[word] ✅ 分页：page/size/total 齐全，size=101 / page=0 被拒");
    }

    @Test
    @DisplayName("⭐⭐ 筛选参数取值非法 → 10001（不静默忽略）")
    void invalidFilterValueIsRejected() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        assertEquals(10001, listWords(admin, params(Map.of("category", "abuse1"))).path("code").asInt(),
                "⭐⭐ 传了不存在的分类必须报错而不是忽略 —— 若静默忽略，"
                        + "管理员会看到**全量词库**并以为「筛出这么多」，从而做出错误判断");
        assertEquals(10001, listWords(admin, params(Map.of("action", "block"))).path("code").asInt(),
                "⭐⭐ 非法动作同理");

        System.out.println("[word] ✅ 非法筛选值 → 10001（不静默忽略）");
    }

    // ==================================================================================
    //  ⭐⭐ 物理删除
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 删除是物理删除（行真的没了，不留 enabled=0 僵尸）")
    void deleteIsPhysical() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        String word = TEST_PREFIX + "物理删除";

        Long id = createWord(admin, body("物理删除", "contains", "abuse", "log", true))
                .path("data").path("wordId").asLong();
        assertEquals(1, dbCount(word), "删除前应存在");

        assertEquals(0, deleteWord(admin, id).path("code").asInt());

        assertEquals(0, dbCount(word),
                "⭐⭐ 必须是**物理删除**（文档 3.9.4）—— 词库不是用户数据，无需留痕"
                        + "（变更已在 operation_log 有记录）。"
                        + "留着 enabled=0 的僵尸词条会让词库越来越难维护");
        assertNull(sensitiveWordMapper.selectById(id), "行应真的不存在");

        System.out.println("[word] ✅ 物理删除：行已不存在");
    }

    @Test
    @DisplayName("⭐ 删除不存在的词条 → 10004")
    void deleteNonexistent() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        assertEquals(10004, deleteWord(admin, 999999999L).path("code").asInt(), "应返回 10004");
        assertEquals(10004, updateWord(admin, 999999999L,
                body("不存在", "contains", "abuse", "log", true)).path("code").asInt(),
                "修改不存在的词条同样 10004");
        System.out.println("[word] ✅ 不存在的词条 → 10004");
    }

    // ==================================================================================
    //  ⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 只有管理员能动词库（普通用户 / 审核员都不行）")
    void onlyAdminCanManageWords() throws Exception {
        String user = registerAs(PHONE_USER, "user");
        String auditor = registerAs(PHONE_AUDITOR, "auditor");

        for (String token : List.of(user, auditor)) {
            assertEquals(10003, listWords(token, (Map<String, String>) null).path("code").asInt(),
                    "⭐⭐ 词库列表只对管理员开放");
            assertEquals(10003, createWord(token, body("越权", "contains", "abuse", "log", true))
                    .path("code").asInt(),
                    "⭐⭐ 普通用户/审核员不能新增词条 —— 谁能改词库，"
                            + "谁就能决定「什么内容会被拦、什么会被放行」，"
                            + "这是最高的内容治理权限，不该开放给审核员"
                            + "（审核员处置具体内容，不制定规则）");
        }
        assertEquals(0, dbCount(TEST_PREFIX + "越权"), "越权请求不应落库");

        // 未登录
        assertEquals(10002, listWords(null, (Map<String, String>) null).path("code").asInt(), "未登录应 10002");

        System.out.println("[word] ✅ 权限：普通用户/审核员 10003，未登录 10002");
    }

    // ==================================================================================
    //  ⭐⭐ 操作日志
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 写操作记 EDIT_WORD，且快照不含词条原文")
    void writesAreLogged() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long uid = parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();

        String secretWord = TEST_PREFIX + "审计验证";
        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", uid);

        Long id = createWord(admin, body("审计验证", "contains", "abuse", "log", true))
                .path("data").path("wordId").asLong();
        assertEquals(0, updateWord(admin, id, body("审计验证", "contains", "abuse", "reject", true))
                .path("code").asInt());
        assertEquals(0, deleteWord(admin, id).path("code").asInt());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, target_type, target_id, reason, operator_role, after_snapshot "
                        + "FROM operation_log WHERE operator_id = ? AND action = 'EDIT_WORD' "
                        + "ORDER BY id", uid);

        assertEquals(3, logs.size(),
                "⭐⭐ 新增/修改/删除三次写操作都应记 EDIT_WORD（operation_log 建表注释里已预定义该 action）。"
                        + "实际：" + logs.size() + " 条");

        for (Map<String, Object> log : logs) {
            assertEquals("word", log.get("target_type"), "target_type 应为 word");
            assertNotNull(log.get("reason"), "reason 不可为空（NOT NULL）—— 取自请求体的 remark");
            assertEquals("admin", log.get("operator_role"), "操作人角色应如实记录为 admin");
        }
        assertEquals(String.valueOf(id), String.valueOf(logs.get(0).get("target_id")),
                "⭐ target_id 应指向被操作词条（新增时由返回值提供）");

        // ⭐⭐⭐ 快照绝不含词条原文
        for (Map<String, Object> log : logs) {
            String snap = String.valueOf(log.get("after_snapshot"));
            assertFalse(snap.contains(secretWord),
                    "⭐⭐⭐ 审计快照**绝不能含词条原文** —— operation_log 是长期留存表，"
                            + "把词表抄进去等于让任何有日志读取权限的人**还原整份敏感词库**。"
                            + "审计只需要回答「改的是哪一条、改成了什么档位」。实际：" + snap);
        }

        System.out.println("[word] ✅ 3 次写操作均记 EDIT_WORD，快照不含词条原文");
    }

    @Test
    @DisplayName("⭐⭐ 失败的操作不产生日志")
    void failedWritesAreNotLogged() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long uid = parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();

        jdbcTemplate.update("DELETE FROM operation_log WHERE operator_id = ?", uid);

        // 非法正则 → 10001
        Map<String, Object> bad = body("失败日志", "regex", "abuse", "log", true);
        bad.put("word", TEST_PREFIX + "([坏");
        assertEquals(10001, createWord(admin, bad).path("code").asInt());

        Integer logs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE operator_id = ? AND action = 'EDIT_WORD'",
                Integer.class, uid);

        assertEquals(0, logs,
                "⭐⭐ 失败的操作**不产生日志**（本项目约定）：审计记录的是「实际发生了什么」，"
                        + "若失败的尝试也记，日志会被无效记录淹没，且会误导审计"
                        + "（看起来像「有人新增了词条」，实际没有）");
        System.out.println("[word] ✅ 失败操作（10001）不产生日志");
    }

    // ==================================================================================
    //  ⭐ 默认值与部分更新
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 本类不改变种子词状态（涉政占位词必须保持 enabled=0）")
    void seedWordsAreNotPolluted() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        // 做一轮完整的写操作，再检查种子词是否被牵连
        Long id = createWord(admin, body("污染检查", "contains", "abuse", "log", true))
                .path("data").path("wordId").asLong();
        assertEquals(0, deleteWord(admin, id).path("code").asInt());

        Integer politicsEnabled = jdbcTemplate.queryForObject(
                "SELECT enabled FROM sensitive_word WHERE category = 'politics' LIMIT 1",
                Integer.class);

        assertEquals(0, politicsEnabled,
                "⭐⭐ politics 分类的占位词必须保持 enabled=0 —— "
                        + "seed.sql 明确写着「真实涉政词不入仓库；本条仅示意分类结构，不参与匹配」。"
                        + "若测试把它启用了，就等于**悄悄改变了种子数据的语义**："
                        + "一个占位词参与了匹配，而这个变化不会有任何报错");
        System.out.println("[word] ✅ 种子词状态未被污染（politics 占位词仍 enabled=0）");
    }

    @Test
    @DisplayName("⭐ 不传 enabled 时默认启用（管理员加完就期望生效）")
    void defaultEnabledIsTrue() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");

        JsonNode res = createWord(admin, body("默认启用", "contains", "abuse", "log", null));
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);

        SensitiveWord db = dbWord(TEST_PREFIX + "默认启用", "abuse");
        assertNotNull(db, "应落库");
        assertTrue(db.getEnabled(),
                "⭐ 不传 enabled 应默认 true —— 管理员加完词条就期望它生效，"
                        + "不该再让他多点一次「启用」");
        assertEquals(0L, db.getHitCount(), "新词条命中数应为 0");

        System.out.println("[word] ✅ 默认 enabled=true，hitCount=0");
    }

    @Test
    @DisplayName("⭐⭐ 修改不清零 hitCount（历史命中是事实）")
    void updateKeepsHitCount() throws Exception {
        String admin = registerAs(PHONE_ADMIN, "admin");
        Long id = createWord(admin, body("保留计数", "contains", "abuse", "log", true))
                .path("data").path("wordId").asLong();

        // 人为写入历史命中数
        jdbcTemplate.update("UPDATE sensitive_word SET hit_count = 42 WHERE id = ?", id);

        assertEquals(0, updateWord(admin, id, body("保留计数", "contains", "abuse", "intercept", true))
                .path("code").asInt());

        assertEquals(42L, sensitiveWordMapper.selectById(id).getHitCount(),
                "⭐⭐ 修改动作/分类不该清零 hitCount —— 它是历史累计事实，"
                        + "「这个词过去拦过 42 次」不会因为现在改了档位就变成 0");

        System.out.println("[word] ✅ 修改保留 hitCount=42");
    }
}
