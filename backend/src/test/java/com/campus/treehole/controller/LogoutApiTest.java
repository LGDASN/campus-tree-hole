package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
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
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 退出登录端到端验证 —— {@code POST /auth/logout}（《接口文档.md》3.1.3）。
 *
 * <p><b>⭐ 本测试的重点不是"接口返回成功"，而是"退出后 token 真的作废"</b>。
 * 一个只断言 {@code code=0} 的测试无法发现"黑名单没写进 Redis"这类致命问题 ——
 * 那种情况下接口照样返回成功，但被复制的 token 在 7 天内仍然可用。
 *
 * <p>因此每个用例都验证完整链路：<b>退出 → 用同一 token 再访问受保护接口 → 必须 10002</b>。
 * 受保护接口用 {@code GET /probe/need-login}（阶段一的鉴权探针，无业务副作用）。
 *
 * <p><b>隔离策略</b>：测试账号用 {@code 139} 前缀；Redis 的黑名单 key 在前后都清空
 * （黑名单 TTL 是 7 天，不清理会永久残留，且本测试类还会断言 key 的存在与形态）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class LogoutApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private RedisTemplate<String, Object> redisTemplate;

    private static final String P = "139";
    private static final String PHONE = "13922220001";
    private static final String PASSWORD = "abc12345";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        clearBlacklist();
    }

    /** 清掉全部 token 黑名单 key（TTL 7 天，不清理会残留并干扰断言） */
    private void clearBlacklist() {
        try {
            Set<String> keys = redisTemplate.keys("treehole:token:blacklist:*");
            if (keys != null && !keys.isEmpty()) {
                redisTemplate.delete(keys);
            }
        } catch (Exception ignored) {
            // Redis 不可用时忽略（本测试的断言会因拿不到 key 而自然失败，无需在此报错）
        }
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /** 注册一个测试账号并返回其 token */
    private String registerAndGetToken() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", PHONE, "password", PASSWORD, "school", "演示大学", "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andReturn());
    }

    /** 用指定 token 访问受保护接口，返回业务响应 */
    private JsonNode accessProtected(String token) throws Exception {
        return parse(mockMvc.perform(get("/probe/need-login")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn());
    }

    /** 用指定 token 退出登录 */
    private JsonNode logout(String token) throws Exception {
        return parse(mockMvc.perform(post("/auth/logout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // ==================================================================================
    //  一、核心链路：退出后 token 作废
    // ==================================================================================

    @Test
    @DisplayName("⭐ 退出后同一 token 立即失效（受保护接口返回 10002）")
    void logoutInvalidatesToken() throws Exception {
        String token = registerAndGetToken();

        // 退出前：token 可用
        JsonNode before = accessProtected(token);
        assertEquals(0, before.path("code").asInt(),
                "退出前 token 应可用，实际：" + before.path("message").asText());

        // 退出
        JsonNode logoutRes = logout(token);
        assertEquals(0, logoutRes.path("code").asInt(), "退出应成功：" + logoutRes);

        // ⭐ 退出后：同一 token 必须失效
        JsonNode after = accessProtected(token);
        assertEquals(10002, after.path("code").asInt(),
                "⭐ 退出后同一 token 必须返回 10002（否则 token 未真正作废），实际 code="
                        + after.path("code").asInt());
        assertEquals("未登录或登录已失效", after.path("message").asText());

        System.out.println("[logout] ✅ 退出前 code=0 → 退出成功 → 退出后 code=10002（token 真正作废）");
    }

    @Test
    @DisplayName("⭐ 黑名单 key 确实写入 Redis，且存的是摘要而非 token 原文")
    void blacklistKeyWrittenAsDigest() throws Exception {
        String token = registerAndGetToken();
        assertEquals(0, logout(token).path("code").asInt());

        Set<String> keys = redisTemplate.keys("treehole:token:blacklist:*");
        assertNotNull(keys, "Redis 不可用，无法验证黑名单");
        assertTrue(!keys.isEmpty(), "⭐ 退出后应存在黑名单 key，实际为空 —— 说明 token 未写入黑名单");

        String key = keys.iterator().next();

        // ⭐ key 中必须是 SHA-256 摘要（64 位十六进制），不能是 token 原文
        String digest = key.substring("treehole:token:blacklist:".length());
        assertEquals(64, digest.length(), "摘要应为 64 位十六进制，实际 " + digest.length() + " 位");
        assertTrue(digest.matches("[0-9a-f]{64}"), "摘要应只含小写十六进制字符");
        assertTrue(!key.contains(token), "⭐ key 中绝不能出现 token 原文");
        assertNotEquals(token, digest, "摘要不应等于原文");

        System.out.println("[logout] ✅ 黑名单 key 已写入，存的是 64 位 SHA-256 摘要（不含 token 原文）");
    }

    @Test
    @DisplayName("黑名单 TTL 等于 token 剩余有效期（不会永久占用 Redis）")
    void blacklistTtlMatchesRemainingValidity() throws Exception {
        String token = registerAndGetToken();
        assertEquals(0, logout(token).path("code").asInt());

        Set<String> keys = redisTemplate.keys("treehole:token:blacklist:*");
        assertNotNull(keys);
        assertTrue(!keys.isEmpty(), "应有黑名单 key");

        Long ttlSeconds = redisTemplate.getExpire(keys.iterator().next(), java.util.concurrent.TimeUnit.SECONDS);
        assertNotNull(ttlSeconds, "应能取到 TTL");
        assertTrue(ttlSeconds > 0, "TTL 应为正值，实际 " + ttlSeconds);

        // token 有效期 7 天 = 604800 秒。刚签发的 token 剩余应接近这个值。
        // 留 60 秒余量（测试执行耗时），并断言不超过 7 天（不能比 token 本身活得久）。
        assertTrue(ttlSeconds <= 604800L,
                "TTL 不应超过 token 有效期 7 天，实际 " + ttlSeconds + " 秒");
        assertTrue(ttlSeconds > 604800L - 300L,
                "刚签发的 token 剩余有效期应接近 7 天，实际 " + ttlSeconds + " 秒");

        System.out.println("[logout] ✅ 黑名单 TTL=" + ttlSeconds + " 秒（≈7 天，与 token 剩余有效期一致）");
    }

    // ==================================================================================
    //  二、幂等与其他行为
    // ==================================================================================

    @Test
    @DisplayName("⭐ 幂等：重复退出不报错；已作废的 token 再退出仍返回 10002 而非 500")
    void logoutIsIdempotent() throws Exception {
        String token = registerAndGetToken();

        assertEquals(0, logout(token).path("code").asInt(), "首次退出应成功");

        // 第二次退出：token 已进黑名单 → 鉴权阶段就拦下，返回 10002
        // （注意：不是"返回成功"—— 因为 @RequireLogin 先执行，此时 token 已失效）
        JsonNode second = logout(token);
        assertEquals(10002, second.path("code").asInt(),
                "⭐ 已作废 token 再次退出应返回 10002（鉴权拦下），而不是 500 或 success，实际 "
                        + second.path("code").asInt());

        System.out.println("[logout] ✅ 幂等性：首次退出 0，重复退出 10002（鉴权先拦下，未报 500）");
    }

    @Test
    @DisplayName("未携带 token 退出返回 10002（@RequireLogin 生效）")
    void logoutRequiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(post("/auth/logout"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "无 token 退出应返回 10002");
        System.out.println("[logout] ✅ 未携带 token 退出返回 10002");
    }

    @Test
    @DisplayName("伪造 token 退出返回 10002（不会写入黑名单）")
    void fakeTokenRejected() throws Exception {
        JsonNode res = logout("garbage.fake.token");
        assertEquals(10002, res.path("code").asInt(), "伪造 token 应返回 10002");

        Set<String> keys = redisTemplate.keys("treehole:token:blacklist:*");
        assertTrue(keys == null || keys.isEmpty(),
                "⭐ 伪造 token 不应产生黑名单记录（否则可被用来灌满 Redis）");
        System.out.println("[logout] ✅ 伪造 token 返回 10002，且未写入黑名单");
    }

    @Test
    @DisplayName("⭐ 退出只影响当前 token：重新登录得到的新 token 可用")
    void reloginGetsWorkingToken() throws Exception {
        String oldToken = registerAndGetToken();
        assertEquals(0, logout(oldToken).path("code").asInt());

        // 重新登录拿新 token
        JsonNode loginRes = postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", PHONE, "password", PASSWORD)));
        assertEquals(0, loginRes.path("code").asInt(), "重新登录应成功");
        String newToken = loginRes.path("data").path("token").asText();
        assertNotEquals(oldToken, newToken, "新 token 应与旧 token 不同");

        // 新 token 可用
        assertEquals(0, accessProtected(newToken).path("code").asInt(),
                "重新登录得到的新 token 应可正常使用");

        // 旧 token 仍失效（退出不应被"重新登录"撤销）
        assertEquals(10002, accessProtected(oldToken).path("code").asInt(),
                "⭐ 旧 token 应持续失效，不因重新登录而恢复");

        System.out.println("[logout] ✅ 退出只作废当前 token：新 token 可用，旧 token 持续失效");
    }

    @Test
    @DisplayName("⭐ 同一秒内两次登录得到不同 token（jti 保证，避免误踢其他会话）")
    void sameSecondLoginsGetDistinctTokens() throws Exception {
        registerAndGetToken();

        // 连续两次登录，中间**不等待** —— 刻意落在同一秒内。
        // 若 JWT 不带 jti，同一秒内 iat + 相同 claims 会产生逐字节相同的 token，
        // 导致"两个会话实际是同一个 token"，退出任一会踢掉另一个。
        String t1 = postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", PHONE, "password", PASSWORD)))
                .path("data").path("token").asText();
        String t2 = postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", PHONE, "password", PASSWORD)))
                .path("data").path("token").asText();

        assertNotEquals(t1, t2,
                "⭐ 同一秒内两次登录必须得到不同 token（否则退出 A 会连带踢掉 B）");

        // 两者都应可用，且退出其一不影响另一个
        assertEquals(0, accessProtected(t1).path("code").asInt());
        assertEquals(0, accessProtected(t2).path("code").asInt());
        assertEquals(0, logout(t1).path("code").asInt());
        assertEquals(10002, accessProtected(t1).path("code").asInt(), "t1 应失效");
        assertEquals(0, accessProtected(t2).path("code").asInt(),
                "⭐ t2 不应受影响（证明了两个会话确实互相独立）");

        System.out.println("[logout] ✅ jti 生效：同秒两次登录得到不同 token，会话互相独立");
    }

    @Test
    @DisplayName("退出不影响其他会话（两个 token 相互独立）")
    void logoutDoesNotAffectOtherSessions() throws Exception {
        // 第一次注册拿 token A
        String tokenA = registerAndGetToken();
        // 再登录一次拿 token B（模拟另一台设备）
        String tokenB = postJson("/auth/login", objectMapper.writeValueAsString(
                java.util.Map.of("phone", PHONE, "password", PASSWORD)))
                .path("data").path("token").asText();

        assertEquals(0, logout(tokenA).path("code").asInt(), "退出 token A");

        assertEquals(10002, accessProtected(tokenA).path("code").asInt(), "token A 应失效");
        assertEquals(0, accessProtected(tokenB).path("code").asInt(),
                "⭐ 同账号的另一个 token 不应受影响（黑名单是按 token 而非按用户）");

        System.out.println("[logout] ✅ 会话独立：退出 token A 不影响 token B");
    }

    @Test
    @DisplayName("退出返回 Result<Void>：data 为 null")
    void logoutReturnsNoData() throws Exception {
        String token = registerAndGetToken();
        JsonNode res = logout(token);
        assertEquals(0, res.path("code").asInt());
        assertEquals("success", res.path("message").asText());
        assertTrue(res.path("data").isMissingNode() || res.path("data").isNull(),
                "退出的 data 应为 null，实际：" + res.path("data"));
        System.out.println("[logout] ✅ 退出响应为 {code:0, message:success, data:null}");
    }

    @Test
    @DisplayName("退出后 token 摘要可被 JwtUtil 识别为已拉黑（机制层验证）")
    void invalidateMechanismVerified() throws Exception {
        String token = registerAndGetToken();
        assertNotNull(jwtUtil.parse(token), "退出前应能解析");

        jwtUtil.invalidate(token);
        assertEquals(null, jwtUtil.parse(token),
                "⭐ invalidate 后 parse 应返回 null（黑名单在解析层生效）");
        assertEquals(null, jwtUtil.parse(token), "重复 parse 仍应为 null");

        System.out.println("[logout] ✅ 机制层验证：invalidate 后 JwtUtil.parse 返回 null");
    }
}
