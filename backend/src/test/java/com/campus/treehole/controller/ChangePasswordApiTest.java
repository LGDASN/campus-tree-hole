package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.CommentMapper;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.mapper.PostImageMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.impl.UserServiceImpl;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 修改密码端到端验证 —— {@code PUT /user/password}（《接口文档.md》3.1.5）。
 *
 * <p><b>⭐ 本测试的重点不是"接口返回成功"，而是"新旧密码的登录行为确实互换了"</b>。
 * 只断言 {@code code=0} 无法发现"哈希没落库"或"原密码没校验"这类致命问题 ——
 * 前者导致用户改密后登不进去，后者是一枚严重的安全漏洞。
 *
 * <p>因此每个成功用例都补一步：<b>用旧密码登录应失败、新密码登录应成功</b>。
 *
 * <p><b>⚠️ 与 Redis 的交互</b>：登录失败会写失败计数，因此本测试必须在前后清理
 * Redis 中的登录失败/锁定 key，否则会把测试账号锁住、干扰后续用例。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ChangePasswordApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private com.campus.treehole.mapper.AnonymousIdentityMapper identityMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private PostImageMapper postImageMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private com.campus.treehole.common.redis.CacheUtil cacheUtil;

    private static final String P = "139";
    private static final String PHONE = "13944440001";
    private static final String OLD_PWD = "abc12345";
    private static final String NEW_PWD = "xyz98765";
    /** 刻意错误且长度合法的密码，用于"原密码错误"类用例 */
    private static final String WRONG_MAX_PWD = "wrongpass9";

    /**
     * 本类显式构造 Service，用来做<b>业务层</b>用例（如"原密码错 + 新密码弱"的顺序验证）。
     *
     * <p>⚠️ 不能靠 {@code @Autowired UserService}：那拿到的是 Spring 代理，
     * 而本类测的正是"注解层与业务层谁先执行"，直连实现类才能精确控制调用入口。
     * 因为构造需要真实依赖，构造放在 {@link #setUp()} 里（字段注入完成后），
     * 不能放在测试类的构造器里 —— 那时 {@code @Autowired} 字段都还是 null。
     */
    private UserServiceImpl userService;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl(userMapper, identityMapper, postMapper,
                postImageMapper, commentMapper, likeRecordMapper, passwordEncoder);
    }

    @BeforeEach
    @AfterEach
    void cleanUp() {
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        // 清登录失败计数（本测试会故意用错密码登录，不清会累积到锁定）
        String d = com.campus.treehole.common.util.MaskUtil.digestPhone(PHONE);
        cacheUtil.delete(com.campus.treehole.common.redis.CacheKeys.loginFail(d));
        cacheUtil.delete(com.campus.treehole.common.redis.CacheKeys.loginLock(d));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String registerAndGetToken() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", PHONE, "password", OLD_PWD, "school", "演示大学", "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    /**
     * 调用改密接口。
     *
     * <p><b>⚠️ 用 HashMap 而不是 {@code Map.of()}</b>：{@code Map.of()} 不接受 null 值，
     * 传 null 会直接抛 {@code NullPointerException}（本测试因此报过一次错）。
     * 而"字段缺失"这个用例恰恰需要传 null。
     * 另外 null 值字段会被 Jackson 序列化成 JSON 的 {@code null}，
     * 对 {@code @NotBlank} 而言与"字段不存在"同样被视为空 —— 正是我们要测的。
     */
    private JsonNode changePassword(String token, String oldPwd, String newPwd) throws Exception {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("oldPassword", oldPwd);
        body.put("newPassword", newPwd);
        return parse(mockMvc.perform(put("/user/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    /** 用指定密码登录，返回业务响应 */
    private JsonNode login(String password) throws Exception {
        return postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", PHONE, "password", password)));
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private User dbUser() {
        return userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, PHONE));
    }

    // ==================================================================================
    //  一、成功路径 —— 核心是"新旧密码行为互换"
    // ==================================================================================

    @Test
    @DisplayName("⭐ 改密成功：旧密码登不进、新密码登得进（真正的验收标准）")
    void changePasswordSwapsLoginBehaviour() throws Exception {
        String token = registerAndGetToken();
        String hashBefore = dbUser().getPasswordHash();

        // 改密前：旧密码可登录
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "改密前旧密码应能登录");

        // 改密
        JsonNode res = changePassword(token, OLD_PWD, NEW_PWD);
        assertEquals(0, res.path("code").asInt(), "改密应成功：" + res);
        assertTrue(res.path("data").isMissingNode() || res.path("data").isNull(),
                "改密的 data 应为 null");

        // ⭐ 数据库哈希应已变化，且能用新密码校验通过
        String hashAfter = dbUser().getPasswordHash();
        assertNotEquals(hashBefore, hashAfter, "密码哈希应已更新");
        assertTrue(hashAfter.startsWith("$2a$"), "仍应是 BCrypt 哈希");
        assertTrue(passwordEncoder.matches(NEW_PWD, hashAfter), "新哈希应能用新密码校验通过");
        assertTrue(!passwordEncoder.matches(OLD_PWD, hashAfter), "新哈希不应能用旧密码校验通过");

        // ⭐ 最关键的验收：登录行为已互换
        assertEquals(10005, login(OLD_PWD).path("code").asInt(),
                "⭐ 改密后旧密码必须登不进去");
        assertEquals(0, login(NEW_PWD).path("code").asInt(),
                "⭐ 改密后新密码必须能登进去");

        System.out.println("[chpwd] ✅ 改密成功：哈希已更新，旧密码 10005 / 新密码 code=0");
    }

    @Test
    @DisplayName("改密后原 token 仍然可用（本项目不做强制下线，明确取舍）")
    void existingTokenStillWorks() throws Exception {
        String token = registerAndGetToken();
        assertEquals(0, changePassword(token, OLD_PWD, NEW_PWD).path("code").asInt());

        // ⭐ 文档明确说明"不做强制下线"，因此原 token 应继续可用
        JsonNode me = parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, me.path("code").asInt(),
                "本项目改密不强制下线，原 token 应继续可用（若这里变 10002，说明行为与文档不符）");

        System.out.println("[chpwd] ✅ 原 token 改密后仍可用（与文档'不做强制下线'的取舍一致）");
    }

    @Test
    @DisplayName("可以连续改密（新密码再次作为原密码）")
    void canChangePasswordRepeatedly() throws Exception {
        String token = registerAndGetToken();
        assertEquals(0, changePassword(token, OLD_PWD, NEW_PWD).path("code").asInt(),
                "第一次改密应成功");
        assertEquals(0, changePassword(token, NEW_PWD, "qwe45678").path("code").asInt(),
                "第二次改密（用上次的新密码作原密码）应成功");
        assertEquals(0, login("qwe45678").path("code").asInt(), "最终密码应可登录");
        assertEquals(10005, login(NEW_PWD).path("code").asInt(), "中间密码应已失效");
        System.out.println("[chpwd] ✅ 连续改密正常：OLD → NEW → qwe45678，最终密码生效");
    }

    // ==================================================================================
    //  二、⭐ 原密码校验（安全核心）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 原密码错误返回 10005，且密码不被修改")
    void wrongOldPasswordRejected() throws Exception {
        String token = registerAndGetToken();
        String hashBefore = dbUser().getPasswordHash();

        JsonNode res = changePassword(token, "wrongpass1", NEW_PWD);
        assertEquals(10005, res.path("code").asInt(), "原密码错误应返回 10005");
        assertEquals("原密码错误", res.path("message").asText());

        // ⭐ 数据库不得有任何变化
        assertEquals(hashBefore, dbUser().getPasswordHash(), "⭐ 原密码错误时密码不得被修改");

        // 新旧密码都应保持原状：旧密码仍能登录，新密码登不进
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "旧密码应仍有效");
        assertEquals(10005, login(NEW_PWD).path("code").asInt(), "新密码不应生效");

        System.out.println("[chpwd] ✅ 原密码校验生效：返回 10005，密码未被修改（旧密码仍可登录）");
    }

    @Test
    @DisplayName("⭐ 原密码为空被 @Valid 拦下（不会走到 BCrypt 比对）")
    void blankOldPasswordRejected() throws Exception {
        String token = registerAndGetToken();
        assertEquals(10001, changePassword(token, "", NEW_PWD).path("code").asInt(),
                "空原密码应被 10001 拦下");
        System.out.println("[chpwd] ✅ 空原密码返回 10001");
    }

    // ==================================================================================
    //  三、新密码强度与业务校验
    // ==================================================================================

    @Test
    @DisplayName("⭐ 原密码错误 + 新密码强度不足 → 返回 10005（不是 10001）")
    void wrongOldPasswordWinsOverWeakNewPassword() throws Exception {
        // ⭐ 本用例锁住一条安全不变量：原密码校验必须排在强度校验之前。
        //    若有人把 @Pattern 加回 ChangePasswordRequest，@Valid 会抢在原密码比对前执行，
        //    本用例立刻失败（返回 10001）—— 这就是它的价值。
        String token = registerAndGetToken();
        String hashBefore = dbUser().getPasswordHash();

        // 组合 1：原密码错 + 新密码纯字母（强度不足）
        JsonNode r1 = changePassword(token, WRONG_MAX_PWD, "abcdefghij");
        assertEquals(10005, r1.path("code").asInt(),
                "⭐ 原密码错误必须优先返回 10005，而不是被 @Valid 的强度校验抢成 10001；实际：" + r1);

        // 组合 2：原密码错 + 新密码纯数字（强度不足）
        JsonNode r2 = changePassword(token, WRONG_MAX_PWD, "1234567890");
        assertEquals(10005, r2.path("code").asInt(),
                "⭐ 原密码错误必须优先返回 10005；实际：" + r2);

        // 组合 3：原密码错 + 新密码含空格（不符合 \\S 口径）
        JsonNode r3 = changePassword(token, WRONG_MAX_PWD, "abc 1234");
        assertEquals(10005, r3.path("code").asInt(),
                "⭐ 原密码错误必须优先返回 10005；实际：" + r3);

        // 密码始终不得被修改
        assertEquals(hashBefore, dbUser().getPasswordHash(), "⭐ 以上用例都不得改动密码哈希");
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "旧密码应仍有效");

        // ---- 业务层直连对照：注解层被绕过时，顺序同样成立且返回 10005 ----
        //    （证明"顺序"不是靠 HTTP 路径的偶然，而是写在 Service 里的）
        Long uid = dbUser().getId();
        com.campus.treehole.dto.request.ChangePasswordRequest req =
                new com.campus.treehole.dto.request.ChangePasswordRequest();
        req.setOldPassword(WRONG_MAX_PWD);
        req.setNewPassword("abcdefghij");

        com.campus.treehole.security.UserContext.set(
                new com.campus.treehole.security.CurrentUser(uid, "user", "演示大学"));
        try {
            userService.changePassword(req);
            fail("业务层也应先判原密码（原密码错时不应走到强度校验）");
        } catch (com.campus.treehole.common.exception.BizException e) {
            assertEquals(10005, e.getErrorCode().getCode(),
                    "⭐ Service 层同样必须原密码优先（10005）；实际：" + e.getErrorCode());
        } finally {
            com.campus.treehole.security.UserContext.clear();
        }

        System.out.println("[chpwd] ⭐⭐ 通过：原密码错误优先于强度校验（HTTP 层与业务层均为 10005）");
    }

    @Test
    @DisplayName("新密码强度不足被拒（10001，原密码正确）")
    void weakNewPasswordRejected() throws Exception {
        String token = registerAndGetToken();

        // 长度不足 / 纯字母 / 纯数字 / 超长（>20）
        // ⚠️ 这一组刻意用**正确的原密码**：只有原密码通过后，强度校验才应该生效。
        record Case(String pwd, String desc) {}
        var cases = java.util.List.of(
                new Case("abc123", "不足 8 位"),
                new Case("abcdefghij", "纯字母"),
                new Case("1234567890", "纯数字"),
                new Case("a1" + "b".repeat(19), "超 20 位(21)"));

        for (var c : cases) {
            JsonNode res = changePassword(token, OLD_PWD, c.pwd());
            assertEquals(10001, res.path("code").asInt(),
                    "新密码" + c.desc() + "应被拒，实际 code=" + res.path("code").asInt()
                            + " msg=" + res.path("message").asText());
        }

        // 密码未被改动
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "所有强度校验失败后密码应保持原样");
        System.out.println("[chpwd] ✅ 4 种强度不足情形均被 10001 拒绝，且密码未被改动");
    }

    @Test
    @DisplayName("⭐ 新密码强度与注册一致（边界 8/20 接受、7/21 拒绝）")
    void strengthMatchesRegistration() throws Exception {
        assertEquals(8, ("a1" + "b".repeat(6)).length());
        assertEquals(20, ("a1" + "b".repeat(18)).length());
        assertEquals(21, ("a1" + "b".repeat(19)).length());

        // 恰好 8 位：接受
        String t1 = registerAndGetToken();
        assertEquals(0, changePassword(t1, OLD_PWD, "a1" + "b".repeat(6)).path("code").asInt(),
                "恰好 8 位应被接受");

        // 恰好 20 位：接受
        assertEquals(0, changePassword(t1, "a1" + "b".repeat(6), "a1" + "b".repeat(18)).path("code").asInt(),
                "恰好 20 位应被接受");

        // 21 位：拒绝
        assertEquals(10001, changePassword(t1, "a1" + "b".repeat(18), "a1" + "b".repeat(19)).path("code").asInt(),
                "⭐ 21 位应被拒绝（改密上限 20，与注册一致；文档早期写的 32 位是错的）");

        System.out.println("[chpwd] ✅ 强度边界与注册一致：8/20 接受、21 拒绝");
    }

    @Test
    @DisplayName("⭐ 新密码与原密码相同被拒（用明文比对，不是比对哈希）")
    void samePasswordRejected() throws Exception {
        String token = registerAndGetToken();
        JsonNode res = changePassword(token, OLD_PWD, OLD_PWD);
        assertEquals(10001, res.path("code").asInt(), "新旧密码相同应返回 10001");
        assertTrue(res.path("message").asText().contains("不能与原密码相同"),
                "提示应说明原因，实际：" + res.path("message").asText());
        System.out.println("[chpwd] ✅ 新旧密码相同被拒：" + res.path("message").asText());
    }

    @Test
    @DisplayName("缺少字段被 @Valid 拦下")
    void missingFieldsRejected() throws Exception {
        String token = registerAndGetToken();
        // 缺新密码（传 null）
        assertEquals(10001, changePassword(token, OLD_PWD, null).path("code").asInt(),
                "缺新密码应被拒");
        // 完全空的请求体（未携带 token 的请求另有用例覆盖）
        assertEquals(10001, changePassword(token, null, null).path("code").asInt(),
                "两个字段都缺应被拒");
        // 密码未被改动
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "校验失败后密码应保持原样");
        System.out.println("[chpwd] ✅ 缺字段被 @Valid 拦下（10001），密码未改动");
    }

    // ==================================================================================
    //  四、鉴权与安全
    // ==================================================================================

    @Test
    @DisplayName("未登录无法改密（10002）")
    void requiresLogin() throws Exception {
        registerAndGetToken();   // 先建账号，确保不是"账号不存在"导致的失败
        JsonNode res = parse(mockMvc.perform(put("/user/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "oldPassword", OLD_PWD, "newPassword", NEW_PWD))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");

        // 密码不应被改动
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "未登录的改密请求不得产生任何效果");
        System.out.println("[chpwd] ✅ 未登录改密返回 10002，密码未被改动");
    }

    @Test
    @DisplayName("已作废 token 无法改密（10002，与退出登录联动）")
    void revokedTokenCannotChangePassword() throws Exception {
        String token = registerAndGetToken();
        // 退出登录使 token 作废
        parse(mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());

        JsonNode res = changePassword(token, OLD_PWD, NEW_PWD);
        assertEquals(10002, res.path("code").asInt(), "已作废 token 应返回 10002");
        assertEquals(0, login(OLD_PWD).path("code").asInt(), "密码不应被改动");
        System.out.println("[chpwd] ✅ 已作废 token 改密返回 10002，密码未被改动");
    }

    @Test
    @DisplayName("⭐ 改密只影响自己：改完后 seed 账号仍能用原密码登录")
    void doesNotAffectOtherAccounts() throws Exception {
        String token = registerAndGetToken();
        assertEquals(0, changePassword(token, OLD_PWD, NEW_PWD).path("code").asInt());

        // seed 普通用户仍能用自己的密码登录
        JsonNode seedLogin = postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", "13800000003", "password", "test1234")));
        assertEquals(0, seedLogin.path("code").asInt(),
                "⭐ 改密不得影响其他账号（按 userId 更新时写错条件会在此暴露）");

        System.out.println("[chpwd] ✅ 改密仅作用于自己：seed 账号仍可用原密码登录");
    }

    @Test
    @DisplayName("响应体不含任何密码信息")
    void responseLeaksNoPassword() throws Exception {
        String token = registerAndGetToken();
        JsonNode res = changePassword(token, OLD_PWD, NEW_PWD);
        String raw = res.toString();
        assertTrue(!raw.contains(OLD_PWD), "响应体不得含原密码");
        assertTrue(!raw.contains(NEW_PWD), "响应体不得含新密码");
        assertTrue(!raw.contains("$2a$"), "响应体不得含密码哈希");
        assertNotNull(dbUser().getPasswordHash(), "哈希应已落库（但不出现在响应中）");
        System.out.println("[chpwd] ✅ 响应体不含新旧密码与哈希");
    }
}
