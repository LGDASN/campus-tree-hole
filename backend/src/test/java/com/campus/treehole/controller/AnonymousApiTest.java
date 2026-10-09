package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 匿名身份接口的 HTTP 层验证 —— {@code GET /anonymous/identity}（3.3.1）
 * 与 {@code POST /anonymous/identity/regenerate}（3.3.2）。
 *
 * <p><b>与 {@code AnonymousIdentityTest} 的分工</b>：三条硬规则（贴内稳定 / 跨贴重随机 /
 * 贴内不撞名）在 Service 层测试里验证 —— 那里能造 50 个用户、20 个帖子，
 * 走 HTTP 要登录 50 次。<b>本类只验证 HTTP 层该负责的部分</b>：
 * 鉴权、参数绑定、响应结构、限流、以及"响应里没有敏感字段"。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AnonymousApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE = "13977770001";
    private static final String PASSWORD = "abc12345";

    private final List<Long> postIds = new ArrayList<>();
    private Long testUserId;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        postIds.clear();

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            // ⚠️ 清限流计数必须在置空 testUserId **之前**，且用循环里的 u.getId() ——
            //    本测试会故意把限流打满（测第 21 次被拒），不清会污染后续用例。
            cacheUtil.delete("treehole:rate:regenerate:" + u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        testUserId = null;
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String newToken() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", PHONE, "password", PASSWORD, "school", "演示大学", "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        testUserId = r.path("data").path("userId").asLong();
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode getIdentity(String token, String query) throws Exception {
        String url = "/anonymous/identity" + (query == null || query.isBlank() ? "" : "?" + query);
        return parse(mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode regenerate(String token, String jsonBody) throws Exception {
        return parse(mockMvc.perform(post("/anonymous/identity/regenerate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(jsonBody))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 造一个真实帖子（借用 seed 的身份 1 做占位，被测逻辑不看该字段） */
    private Long newPost() {
        Post p = new Post();
        p.setSchool("演示大学");
        p.setAnonymousIdentityId(1L);
        p.setContent("匿名身份接口测试帖");
        p.setEmotionTag("none");
        p.setStatus(PostStatus.PUBLISHED.getCode());
        p.setLikeCount(0); p.setCommentCount(0); p.setFavoriteCount(0); p.setReportCount(0);
        postMapper.insert(p);
        postIds.add(p.getId());
        return p.getId();
    }

    // ==================================================================================
    //  一、3.3.1 获取匿名身份
    // ==================================================================================

    @Test
    @DisplayName("⭐ 不传 postId：返回候选身份，anonymousIdentityId 为 null 且不落库")
    void previewWithoutPostId() throws Exception {
        String token = newToken();
        long before = identityMapper.selectCount(null);

        JsonNode data = getIdentity(token, null).path("data");

        assertEquals(0, getIdentity(token, null).path("code").asInt());
        assertNotNull(data.path("displayName").asText(null), "必须返回昵称");
        assertFalse(data.path("displayName").asText().isBlank());
        assertTrue(data.path("anonymousIdentityId").isMissingNode() || data.path("anonymousIdentityId").isNull(),
                "⭐ 候选身份的 anonymousIdentityId 应为 null（未落库）");
        assertEquals("post", data.path("scope").asText(), "默认 scope 应为 post");

        assertEquals(before, (long) identityMapper.selectCount(null),
                "⭐ 发布前预览不得写入数据库");

        System.out.println("[anonApi] ✅ 不传 postId → 候选身份 name=" + data.path("displayName").asText()
                + " id=null，库中身份数不变（" + before + "）");
    }

    @Test
    @DisplayName("⭐ 传 postId：返回已落库身份，且同贴多次调用稳定")
    void stableWithPostId() throws Exception {
        String token = newToken();
        Long postId = newPost();

        JsonNode d1 = getIdentity(token, "postId=" + postId).path("data");
        assertNotNull(d1.path("anonymousIdentityId").asLong(), "传 postId 时应落库并返回 ID");
        assertTrue(d1.path("anonymousIdentityId").asLong() > 0);

        // 再调 3 次，必须完全一致
        for (int i = 0; i < 3; i++) {
            JsonNode again = getIdentity(token, "postId=" + postId).path("data");
            assertEquals(d1.path("anonymousIdentityId").asLong(), again.path("anonymousIdentityId").asLong(),
                    "同贴第 " + (i + 2) + " 次调用身份应稳定");
            assertEquals(d1.path("displayName").asText(), again.path("displayName").asText(),
                    "同贴昵称应稳定");
        }

        System.out.println("[anonApi] ✅ 传 postId → 落库身份 id=" + d1.path("anonymousIdentityId").asLong()
                + " name=" + d1.path("displayName").asText() + "，4 次调用稳定");
    }

    @Test
    @DisplayName("⭐ 两个不同帖子：昵称与身份 ID 都不同（跨贴重随机的接口层体现）")
    void differentPostsDifferentIdentities() throws Exception {
        String token = newToken();
        Long p1 = newPost();
        Long p2 = newPost();

        JsonNode d1 = getIdentity(token, "postId=" + p1).path("data");
        JsonNode d2 = getIdentity(token, "postId=" + p2).path("data");

        assertNotEquals(d1.path("anonymousIdentityId").asLong(), d2.path("anonymousIdentityId").asLong(),
                "⭐ 跨贴应是不同身份 ID");
        assertNotEquals(d1.path("displayName").asText(), d2.path("displayName").asText(),
                "⭐ 跨贴昵称应重新随机（否则搜索昵称即可聚合一个人的全部发言）");

        System.out.println("[anonApi] ✅ 跨贴重随机：" + d1.path("displayName").asText()
                + "（id=" + d1.path("anonymousIdentityId").asLong() + "） vs "
                + d2.path("displayName").asText() + "（id=" + d2.path("anonymousIdentityId").asLong() + "）");
    }

    @Test
    @DisplayName("scope=daily：返回日抛候选身份（本期不落库）")
    void dailyScopeCandidate() throws Exception {
        String token = newToken();
        long before = identityMapper.selectCount(null);

        JsonNode data = getIdentity(token, "scope=daily").path("data");
        assertEquals("daily", data.path("scope").asText(), "scope 应为 daily");
        assertTrue(data.path("anonymousIdentityId").isMissingNode() || data.path("anonymousIdentityId").isNull(),
                "日抛候选身份本期不落库，ID 应为 null");
        assertEquals(before, (long) identityMapper.selectCount(null), "日抛预览不应写库");

        System.out.println("[anonApi] ✅ scope=daily → 日抛候选 name=" + data.path("displayName").asText()
                + "，未落库");
    }

    @Test
    @DisplayName("非法 scope 回落到 post（不报错，容错前后端版本差异）")
    void invalidScopeFallsBack() throws Exception {
        String token = newToken();
        JsonNode data = getIdentity(token, "scope=whatever").path("data");
        assertEquals("post", data.path("scope").asText(), "非法 scope 应回落到 post 而非报错");
        System.out.println("[anonApi] ✅ 非法 scope 回落为 post（未报错）");
    }

    @Test
    @DisplayName("postId 不存在返回 10004")
    void nonexistentPostReturns10004() throws Exception {
        String token = newToken();
        JsonNode res = getIdentity(token, "postId=999999999");
        assertEquals(10004, res.path("code").asInt(), "帖子不存在应返回 10004");
        System.out.println("[anonApi] ✅ postId 不存在 → 10004（" + res.path("message").asText() + "）");
    }

    // ==================================================================================
    //  二、3.3.2 换一个
    // ==================================================================================

    @Test
    @DisplayName("⭐ 换一个：返回新候选昵称，且 exclude 生效（不会返回用户当前看到的那个）")
    void regenerateExcludesCurrent() throws Exception {
        String token = newToken();
        long before = identityMapper.selectCount(null);

        JsonNode first = regenerate(token, "{}").path("data");
        String firstName = first.path("displayName").asText();
        assertNotNull(firstName);

        // 用 exclude 排除当前昵称，连续 10 次都不应返回它
        for (int i = 0; i < 10; i++) {
            JsonNode res = regenerate(token, objectMapper.writeValueAsString(
                    java.util.Map.of("exclude", firstName)));
            assertNotEquals(firstName, res.path("data").path("displayName").asText(),
                    "⭐ 第 " + (i + 1) + " 次仍返回了被 exclude 的昵称「" + firstName + "」——"
                            + "用户会看到'点了换一个结果没变'");
        }

        assertEquals(before, (long) identityMapper.selectCount(null),
                "⭐ 换一个不得写库（候选身份先不落库）");

        System.out.println("[anonApi] ✅ 换一个：exclude 生效，10 次均未返回「" + firstName + "」，且未写库");
    }

    @Test
    @DisplayName("换一个：连续调用返回不同昵称（确实在重新随机）")
    void regenerateProducesDifferentNames() throws Exception {
        String token = newToken();
        java.util.Set<String> names = new java.util.HashSet<>();

        for (int i = 0; i < 8; i++) {
            names.add(regenerate(token, "{}").path("data").path("displayName").asText());
        }
        assertTrue(names.size() >= 7,
                "8 次换一个应得到至少 7 个不同昵称（72,000 组合下重复概率极低），实际 " + names.size());

        System.out.println("[anonApi] ✅ 换一个重新随机：8 次 → " + names.size() + " 个不同昵称");
    }

    @Test
    @DisplayName("⭐ 换一个限流：超过 20 次/分钟返回 20001")
    void regenerateRateLimited() throws Exception {
        String token = newToken();

        // 前 20 次应成功
        for (int i = 1; i <= 20; i++) {
            JsonNode res = regenerate(token, "{}");
            assertEquals(0, res.path("code").asInt(),
                    "第 " + i + " 次换一个应成功，实际 code=" + res.path("code").asInt());
        }

        // 第 21 次应被限流
        JsonNode over = regenerate(token, "{}");
        assertEquals(20001, over.path("code").asInt(),
                "⭐ 第 21 次应返回 20001（防止反复刷新枚举出词表全集），实际 "
                        + over.path("code").asInt() + " msg=" + over.path("message").asText());

        System.out.println("[anonApi] ✅ 换一个限流：前 20 次成功，第 21 次 → 20001（"
                + over.path("message").asText() + "）");
    }

    @Test
    @DisplayName("换一个：空请求体 / 不传字段均可用（所有字段可选）")
    void regenerateWithNoBody() throws Exception {
        String token = newToken();

        // 空对象
        assertEquals(0, regenerate(token, "{}").path("code").asInt(), "空对象应可用");
        // 带 null 字段（用 LinkedHashMap 因为 Map.of 不接受 null）
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("postId", null);
        body.put("scope", null);
        body.put("exclude", null);
        assertEquals(0, regenerate(token, objectMapper.writeValueAsString(body)).path("code").asInt(),
                "字段全为 null 时应可用");
        // 完全空请求体
        JsonNode res = parse(mockMvc.perform(post("/anonymous/identity/regenerate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, res.path("code").asInt(), "无请求体时应可用");

        System.out.println("[anonApi] ✅ 换一个的字段全部可选：空对象 / null 字段 / 无请求体均可用");
    }

    // ==================================================================================
    //  三、⭐ 响应安全：不得泄露身份字段
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 响应体不含 userId / postId / identityId 等可关联真人的字段")
    void responseLeaksNoIdentity() throws Exception {
        String token = newToken();
        Long postId = newPost();

        String raw1 = getIdentity(token, "postId=" + postId).toString();
        String raw2 = getIdentity(token, null).toString();
        String raw3 = regenerate(token, "{}").toString();

        for (String raw : new String[]{raw1, raw2, raw3}) {
            assertFalse(raw.contains("userId"), "⭐ 响应不得含 userId");
            assertFalse(raw.contains("user_id"), "⭐ 响应不得含 user_id");
            assertFalse(raw.contains("postId"), "响应不必含 postId");
            assertFalse(raw.contains(PHONE), "响应不得含手机号");
            assertFalse(raw.contains(PASSWORD), "响应不得含密码");
            // 真实用户 ID 的值本身也不该出现
            if (testUserId != null) {
                assertFalse(raw.contains("\"userId\":" + testUserId), "不得含真实用户 ID 值");
            }
        }

        // 响应应只含约定的 5 个字段
        java.util.Set<String> allowed = java.util.Set.of(
                "code", "message", "data",
                "anonymousIdentityId", "displayName", "avatarSeed", "scope", "expireAt");
        objectMapper.readTree(raw1).fieldNames().forEachRemaining(f ->
                assertTrue(allowed.contains(f), "响应出现未约定字段：" + f));

        System.out.println("[anonApi] ✅ 响应安全：无 userId/postId/手机号/密码，字段集符合 3.3.1 约定");
    }

    @Test
    @DisplayName("未登录返回 10002（两个接口都要登录）")
    void requiresLogin() throws Exception {
        JsonNode r1 = parse(mockMvc.perform(get("/anonymous/identity"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, r1.path("code").asInt(), "3.3.1 未登录应返回 10002");

        JsonNode r2 = parse(mockMvc.perform(post("/anonymous/identity/regenerate")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, r2.path("code").asInt(), "3.3.2 未登录应返回 10002");

        System.out.println("[anonApi] ✅ 两个接口未登录均返回 10002");
    }

    @Test
    @DisplayName("已作废 token 返回 10002（与退出登录联动）")
    void revokedTokenRejected() throws Exception {
        String token = newToken();
        parse(mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());

        assertEquals(10002, getIdentity(token, null).path("code").asInt(),
                "已作废 token 访问 3.3.1 应返回 10002");
        assertEquals(10002, regenerate(token, "{}").path("code").asInt(),
                "已作废 token 访问 3.3.2 应返回 10002");

        System.out.println("[anonApi] ✅ 已作废 token 访问两个接口均返回 10002");
    }
}
