package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.UserStatus;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.JwtUtil;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 登录接口端到端验证 —— {@code POST /auth/login}（《接口文档.md》3.1.2）。
 *
 * <p><b>本测试的核心是验证"防账号枚举"这个安全设计真的成立</b>，而不只是"能登录"。
 * 具体验证三件事：
 * <ol>
 *   <li>手机号不存在 与 密码错误 → <b>完全相同的 code 与 message</b></li>
 *   <li>封禁账号<b>密码正确</b>才返回 10006；密码错误仍返回 10005（不暴露账号状态）</li>
 *   <li><b>未注册手机号无论失败多少次都不返回 10008</b> —— 否则攻击者可借"是否被锁"反推手机号是否存在</li>
 * </ol>
 *
 * <p><b>⭐ 清理策略</b>：测试账号用 {@code 139} 前缀（与 seed 的 138 区分），
 * 在 {@code @BeforeEach/@AfterEach} 中显式删除。
 * <b>同时清理 Redis 的登录失败计数</b> —— 它不在数据库事务里，不清理会污染后续测试
 * （前一测试把某号锁了，后一测试用同号就会被误判为锁定）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class LoginApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private CacheUtil cacheUtil;

    /** 测试账号统一前缀（seed 用 138，明确区分） */
    private static final String P = "139";
    private static final String EXISTING_PHONE = "13911110001";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    /** 未注册的手机号（每次测试都用它，验证"不因失败被锁"） */
    private static final String NO_SUCH_PHONE = "13999998888";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        // 数据库：清掉本测试用 139 前缀建的账号
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        // Redis：清掉登录失败计数与锁定标记（不在事务内，必须显式清）
        for (String phone : new String[]{EXISTING_PHONE, NO_SUCH_PHONE, "13911110002", "13911110003"}) {
            String d = MaskUtil.digestPhone(phone);
            cacheUtil.delete(CacheKeys.loginFail(d));
            cacheUtil.delete(CacheKeys.loginLock(d));
        }
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /** 建一个可登录的测试账号（走注册接口，保证密码哈希与真实链路一致） */
    private void createAccount(String phone) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true));
        JsonNode r = postJson("/auth/register", body);
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
    }

    private JsonNode postJson(String path, String json) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andReturn();
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(
                result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private JsonNode login(String phone, String password) throws Exception {
        return postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", phone, "password", password)));
    }

    // ==================================================================================
    //  一、成功路径
    // ==================================================================================

    @Test
    @DisplayName("登录成功：返回 token 与身份信息，并更新 lastLoginAt")
    void loginSuccess() throws Exception {
        createAccount(EXISTING_PHONE);
        User before = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, EXISTING_PHONE));
        assertEquals(null, before.getLastLoginAt(), "新建账号的 lastLoginAt 应为 null");

        JsonNode res = login(EXISTING_PHONE, PASSWORD);

        assertEquals(0, res.path("code").asInt(), "应登录成功：" + res);
        JsonNode data = res.path("data");
        assertNotNull(data.path("token").asText(null), "必须返回 token");
        assertEquals(before.getId(), data.path("userId").asLong());
        assertEquals("user", data.path("role").asText());
        assertEquals(SCHOOL, data.path("school").asText());
        assertEquals("normal", data.path("status").asText());

        // ⭐ 响应体不得包含手机号或密码
        String raw = res.toString();
        assertTrue(!raw.contains(EXISTING_PHONE), "响应体不得含手机号");
        assertTrue(!raw.contains(PASSWORD), "响应体不得含密码");

        // ⭐ 返回的 token 必须能被解析
        var cu = jwtUtil.parse(data.path("token").asText());
        assertNotNull(cu, "token 应可解析");
        assertEquals(before.getId(), cu.getUserId());

        // ⭐ lastLoginAt 应被更新
        User after = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, EXISTING_PHONE));
        assertNotNull(after.getLastLoginAt(), "登录成功应更新 lastLoginAt");

        System.out.println("[login] ✅ 登录成功 userId=" + after.getId()
                + " lastLoginAt=" + after.getLastLoginAt() + " token 可解析=是");
    }

    @Test
    @DisplayName("seed 管理员账号可登录，且 role 为 admin")
    void seedAdminCanLogin() throws Exception {
        JsonNode res = login("13800000001", "admin123");
        assertEquals(0, res.path("code").asInt(), "seed 管理员应能登录：" + res);
        assertEquals("admin", res.path("data").path("role").asText());
        System.out.println("[login] ✅ seed 管理员登录成功，role=admin");
    }

    // ==================================================================================
    //  二、⭐ 防账号枚举（本测试的重点）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 防枚举：手机号不存在 与 密码错误 的 code 与 message 完全一致")
    void antiEnumeration() throws Exception {
        createAccount(EXISTING_PHONE);

        // 情形 A：手机号存在，密码错误
        JsonNode wrongPassword = login(EXISTING_PHONE, "wrong12345");
        // 情形 B：手机号根本不存在
        JsonNode noSuchUser = login(NO_SUCH_PHONE, "wrong12345");

        assertEquals(10005, wrongPassword.path("code").asInt(), "密码错误应返回 10005");
        assertEquals(10005, noSuchUser.path("code").asInt(), "手机号不存在也应返回 10005");

        // ⭐ 关键：两种情形的 code 与 message 必须逐字相同，否则可被枚举
        assertEquals(wrongPassword.path("code").asInt(), noSuchUser.path("code").asInt(),
                "⭐ 两种情形的 code 必须相同");
        assertEquals(wrongPassword.path("message").asText(), noSuchUser.path("message").asText(),
                "⭐ 两种情形的 message 必须逐字相同，否则攻击者可据文案差异枚举手机号");
        // 失败时不应带 data（否则可能从中泄露账号是否存在的线索）
        assertTrue(wrongPassword.path("data").isMissingNode() || wrongPassword.path("data").isNull(),
                "失败时 data 应为空，实际：" + wrongPassword.path("data"));
        assertTrue(noSuchUser.path("data").isMissingNode() || noSuchUser.path("data").isNull(),
                "失败时 data 应为空，实际：" + noSuchUser.path("data"));

        System.out.println("[login] ✅ 防枚举生效：手机号不存在与密码错误均为 code="
                + wrongPassword.path("code").asInt() + " msg=" + wrongPassword.path("message").asText());
    }

    @Test
    @DisplayName("⭐ 防枚举：未注册手机号无论失败多少次都不返回 10008（不暴露号是否存在）")
    void unregisteredPhoneNeverLocked() throws Exception {
        // 连续失败 8 次（超过阈值 5）—— 若实现错误，第 6 次起会返回 10008，
        // 攻击者即可断定"这个号没注册"（因为注册过的号会被锁）
        int lockCount = 0;
        for (int i = 1; i <= 8; i++) {
            JsonNode res = login(NO_SUCH_PHONE, "wrong12345");
            int code = res.path("code").asInt();
            assertEquals(10005, code,
                    "⭐ 第 " + i + " 次失败应仍为 10005（未注册号不得进入锁定流程），实际 " + code);
            if (code == 10008) {
                lockCount++;
            }
        }
        assertEquals(0, lockCount, "⭐ 未注册手机号绝不应返回 10008");
        System.out.println("[login] ✅ 未注册手机号连续失败 8 次，始终返回 10005，未泄露账号存在性");
    }

    // ==================================================================================
    //  三、封禁账号（校验顺序）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 封禁账号：密码正确返回 10006，密码错误仍返回 10005（不提前暴露状态）")
    void bannedAccountCheckOrder() throws Exception {
        createAccount(EXISTING_PHONE);

        // 手动把账号置为封禁
        User u = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, EXISTING_PHONE));
        User upd = new User();
        upd.setId(u.getId());
        upd.setStatus(UserStatus.BANNED.getCode());
        upd.setBanReason("测试封禁");
        userMapper.updateById(upd);

        // ⭐ 情形 A：密码错误 → 应返回 10005（而非 10006），否则"输错密码也能知道号被封了"
        JsonNode wrongPwd = login(EXISTING_PHONE, "wrong12345");
        assertEquals(10005, wrongPwd.path("code").asInt(),
                "⭐ 封禁账号输错密码应返回 10005，不得暴露封禁状态");

        // ⭐ 情形 B：密码正确 → 才返回 10006
        JsonNode correctPwd = login(EXISTING_PHONE, PASSWORD);
        assertEquals(10006, correctPwd.path("code").asInt(),
                "封禁账号密码正确时应返回 10006");
        assertEquals(null, correctPwd.path("data").asText(null), "封禁账号不得返回 token");

        System.out.println("[login] ✅ 封禁校验顺序正确：先密码（10005）后状态（10006）");
    }

    // ==================================================================================
    //  四、登录失败锁定（FR-ACC-008）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 已注册账号连续失败 5 次后被锁定（10008），且锁定期间正确密码也被拒")
    void loginLockAfterFiveFailures() throws Exception {
        createAccount(EXISTING_PHONE);

        // 前 4 次失败：仍返回 10005
        for (int i = 1; i <= 4; i++) {
            JsonNode res = login(EXISTING_PHONE, "wrong12345");
            assertEquals(10005, res.path("code").asInt(),
                    "第 " + i + " 次失败应为 10005，实际 " + res.path("code").asInt());
        }

        // 第 5 次失败：触发锁定
        JsonNode fifth = login(EXISTING_PHONE, "wrong12345");
        assertEquals(10005, fifth.path("code").asInt(), "第 5 次失败本身仍返回 10005");

        // 第 6 次：无论密码对错，都应返回 10008（锁定优先于密码校验）
        JsonNode locked6 = login(EXISTING_PHONE, "wrong12345");
        assertEquals(10008, locked6.path("code").asInt(),
                "⭐ 第 6 次应返回 10008（已锁定），实际 " + locked6.path("code").asInt());

        // ⭐ 锁定期间即使密码**正确**也必须被拒 —— 否则锁定形同虚设
        JsonNode lockedCorrect = login(EXISTING_PHONE, PASSWORD);
        assertEquals(10008, lockedCorrect.path("code").asInt(),
                "⭐ 锁定期间用正确密码也必须返回 10008");

        System.out.println("[login] ✅ 失败 5 次触发锁定；锁定期间正确密码亦被拒（10008）");
    }

    @Test
    @DisplayName("登录成功后失败计数被清零（不会累积触发锁定）")
    void failureCountResetOnSuccess() throws Exception {
        createAccount(EXISTING_PHONE);

        // 先失败 3 次（未达阈值）
        for (int i = 1; i <= 3; i++) {
            assertEquals(10005, login(EXISTING_PHONE, "wrong12345").path("code").asInt());
        }
        // 成功一次 → 计数应清零
        assertEquals(0, login(EXISTING_PHONE, PASSWORD).path("code").asInt(), "应登录成功");

        // 再失败 4 次：若计数没清零，累计 3+4=7 次会触发锁定（返回 10008）
        for (int i = 1; i <= 4; i++) {
            JsonNode res = login(EXISTING_PHONE, "wrong12345");
            assertEquals(10005, res.path("code").asInt(),
                    "⭐ 登录成功后计数应已清零，第 " + i + " 次失败不应触发锁定，实际 "
                            + res.path("code").asInt());
        }

        System.out.println("[login] ✅ 登录成功清零失败计数（失败3次→成功→再失败4次仍未锁定）");
    }

    // ==================================================================================
    //  五、参数校验
    // ==================================================================================

    @Test
    @DisplayName("手机号或密码为空被拒（10001）")
    void blankFieldsRejected() throws Exception {
        assertEquals(10001, postJson("/auth/login",
                objectMapper.writeValueAsString(java.util.Map.of("phone", "", "password", PASSWORD)))
                .path("code").asInt(), "手机号为空应被拒");
        assertEquals(10001, postJson("/auth/login",
                objectMapper.writeValueAsString(java.util.Map.of("phone", EXISTING_PHONE, "password", "")))
                .path("code").asInt(), "密码为空应被拒");
        assertEquals(10001, postJson("/auth/login", "{}").path("code").asInt(),
                "空请求体应被拒");

        System.out.println("[login] ✅ 空手机号 / 空密码 / 空请求体均返回 10001");
    }

    @Test
    @DisplayName("登录是公开接口：匿名可访问（不需要 token）")
    void loginIsPublic() throws Exception {
        createAccount(EXISTING_PHONE);
        // 不携带 Authorization 头
        JsonNode res = login(EXISTING_PHONE, PASSWORD);
        assertEquals(0, res.path("code").asInt(),
                "登录是公开接口，未登录应可访问；若返回 10002 说明被拦截器误拦");
        System.out.println("[login] ✅ 公开接口验证通过：无 token 也能登录");
    }

    @Test
    @DisplayName("⭐ 手机号格式不做校验（避免与'未注册'产生不同的错误码）")
    void phoneFormatNotValidated() throws Exception {
        // 若对登录手机号做格式校验，这类请求会返回 10001 而不是 10005，
        // 攻击者据此可区分"格式错"与"未注册"，因此刻意不校验格式。
        assertEquals(10005, login("abc", PASSWORD).path("code").asInt(),
                "非手机号格式的输入应返回 10005（而非 10001），以保持认证失败响应单一");
        assertEquals(10005, login("12345", PASSWORD).path("code").asInt(),
                "位数不足也应返回 10005");
        System.out.println("[login] ✅ 登录不校验手机号格式，认证失败响应保持单一（10005）");
    }

    @Test
    @DisplayName("⭐ 脱敏工具：MaskUtil.maskPhone 的边界行为")
    void maskUtilBehaviour() {
        assertEquals("138****1234", MaskUtil.maskPhone("13812341234"));
        assertEquals("", MaskUtil.maskPhone(null));
        assertEquals("", MaskUtil.maskPhone("   "));
        // ⚠️ 长度不足时必须整体隐去，不能"照原样返回"（那等于没脱敏）
        assertEquals("***", MaskUtil.maskPhone("123456"));
        assertNotEquals("123456", MaskUtil.maskPhone("123456"), "短号不得原样返回");
        // 摘要稳定且不含原文
        String d = MaskUtil.digestPhone("13812341234");
        assertEquals(64, d.length(), "SHA-256 十六进制应为 64 字符");
        assertTrue(!d.contains("13812341234"), "摘要不得含原文");
        assertEquals(d, MaskUtil.digestPhone("13812341234"), "同输入应得同摘要");
        System.out.println("[login] ✅ MaskUtil 脱敏与摘要边界行为正确（短号返回 ***，摘要 64 位）");
    }
}
