package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.entity.User;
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
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 隐私与通知偏好设置端到端验证 —— {@code PUT /user/privacy}（《接口文档.md》3.1.9）。
 *
 * <p><b>⭐ 本测试的重点有两条，都是"写错了不报错、只是行为悄悄不对"的类型</b>：
 * <ol>
 *   <li><b>审核类通知不可关闭</b>（{@code FR-NOTI-005}）：传 {@code false} 也必须保持开启。
 *       这条若写错，只会表现为"用户关掉了审核通知"，功能照样跑 —— 但违反了平台必要告知责任。</li>
 *   <li><b>部分更新语义</b>：未传的字段保持原值。
 *       这条若写错（按"未传即 false"处理），前端只想关点赞通知时会连带把收藏、评论也关掉 ——
 *       <b>用户没做过的操作却产生了效果</b>，是让人最困惑的一类 bug。</li>
 * </ol>
 *
 * <p>因此每个用例都<b>直接读数据库断言落库值</b>，而不是只看接口返回 {@code code=0}。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PrivacyApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private CacheUtil cacheUtil;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE = "13966660001";
    private static final String PASSWORD = "abc12345";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
        String d = MaskUtil.digestPhone(PHONE);
        cacheUtil.delete(CacheKeys.loginFail(d));
        cacheUtil.delete(CacheKeys.loginLock(d));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private String newToken() throws Exception {
        JsonNode r = postJson("/auth/register", objectMapper.writeValueAsString(java.util.Map.of(
                "phone", PHONE, "password", PASSWORD, "school", "演示大学", "agreed", true)));
        assertEquals(0, r.path("code").asInt(), "测试账号创建失败：" + r);
        return r.path("data").path("token").asText();
    }

    private JsonNode postJson(String path, String json) throws Exception {
        return parse(mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    /**
     * 调用偏好设置接口。
     *
     * <p><b>⚠️ 用 LinkedHashMap 而不是 {@code Map.of()}</b>：{@code Map.of()} 不接受 null 值，
     * 而"未传某个字段"的用例需要传 null。
     * null 值会被序列化成 JSON 的 {@code null}，与"字段不存在"在反序列化后同样是 {@code null}，
     * 正是要测的"未传"语义。
     */
    private JsonNode updatePrivacy(String token, Boolean like, Boolean favorite,
                                   Boolean comment, Boolean audit) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (like != null) body.put("likeNotify", like);
        if (favorite != null) body.put("favoriteNotify", favorite);
        if (comment != null) body.put("commentNotify", comment);
        if (audit != null) body.put("auditNotify", audit);
        return parse(mockMvc.perform(put("/user/privacy")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    /** 显式传 JSON 原文（用于测空对象、未知字段等边界） */
    private JsonNode updatePrivacyRaw(String token, String json) throws Exception {
        return parse(mockMvc.perform(put("/user/privacy")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode parse(MvcResult r) throws Exception {
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 直接读库拿三个偏好的真实值 */
    private User dbUser() {
        return userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, PHONE));
    }

    private void assertFlags(int like, int favorite, int comment, String msg) {
        User u = dbUser();
        assertNotNull(u, "账号应存在");
        assertEquals(like, u.getLikeNotify(), msg + " → likeNotify");
        assertEquals(favorite, u.getFavoriteNotify(), msg + " → favoriteNotify");
        assertEquals(comment, u.getCommentNotify(), msg + " → commentNotify");
    }

    // ==================================================================================
    //  一、默认值与正常关闭/开启
    // ==================================================================================

    @Test
    @DisplayName("新账号三个偏好默认全为开启（1/1/1）")
    void defaultsAreAllOn() throws Exception {
        newToken();
        assertFlags(1, 1, 1, "注册后默认值");
        System.out.println("[privacy] ✅ 新账号默认 1/1/1（全部开启）");
    }

    @Test
    @DisplayName("关闭点赞/收藏/评论通知均能落库")
    void canTurnOffEach() throws Exception {
        String token = newToken();

        assertEquals(0, updatePrivacy(token, false, false, false, null).path("code").asInt());
        assertFlags(0, 0, 0, "三个都关");
        System.out.println("[privacy] ✅ 三个开关都能关闭并落库：0/0/0");

        // 再开回来
        assertEquals(0, updatePrivacy(token, true, true, true, null).path("code").asInt());
        assertFlags(1, 1, 1, "三个都开");
        System.out.println("[privacy] ✅ 三个开关都能重新开启：1/1/1（关闭不是单向的）");
    }

    @Test
    @DisplayName("只关点赞，收藏与评论不受影响（单项操作精确生效）")
    void singleFieldToggle() throws Exception {
        String token = newToken();
        assertEquals(0, updatePrivacy(token, false, null, null, null).path("code").asInt());
        assertFlags(0, 1, 1, "只传 likeNotify=false");
        System.out.println("[privacy] ✅ 单项操作精确：只传 likeNotify=false → 0/1/1");
    }

    // ==================================================================================
    //  二、⭐ 部分更新语义（未传 = 不改）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 未传的字段保持原值，不被重置为默认值")
    void omittedFieldsKeepCurrentValue() throws Exception {
        String token = newToken();

        // 先全部关掉
        assertEquals(0, updatePrivacy(token, false, false, false, null).path("code").asInt());
        assertFlags(0, 0, 0, "先全部关闭");

        // ⭐ 只传 likeNotify=true，其余不传 —— 它们应保持 false，而不是被"补成 true"
        assertEquals(0, updatePrivacy(token, true, null, null, null).path("code").asInt());
        assertFlags(1, 0, 0,
                "⭐ 只改点赞；收藏与评论应保持 false（若被重置为 true，说明实现了'未传即默认值'的错误语义）");

        System.out.println("[privacy] ✅ 部分更新语义正确：全部关闭后只开启点赞 → 1/0/0（其余保持关闭）");
    }

    @Test
    @DisplayName("⭐ 空对象不改变任何值（也不报错）")
    void emptyObjectChangesNothing() throws Exception {
        String token = newToken();
        // 先做个非默认状态，才能看出"有没有被重置"
        assertEquals(0, updatePrivacy(token, false, true, false, null).path("code").asInt());
        assertFlags(0, 1, 0, "初始化为 0/1/0");

        JsonNode res = updatePrivacyRaw(token, "{}");
        assertEquals(0, res.path("code").asInt(), "空对象应返回成功而非报错");
        assertFlags(0, 1, 0, "⭐ 空对象不应改动任何值");
        System.out.println("[privacy] ✅ 空对象 {} 返回成功且未改动任何值（仍为 0/1/0）");
    }

    @Test
    @DisplayName("⭐ 显式传 null 等同于未传（不改值）")
    void explicitNullMeansNoChange() throws Exception {
        String token = newToken();
        assertEquals(0, updatePrivacy(token, false, false, false, null).path("code").asInt());

        JsonNode res = updatePrivacyRaw(token,
                "{\"likeNotify\":null,\"favoriteNotify\":null,\"commentNotify\":null}");
        assertEquals(0, res.path("code").asInt());
        assertFlags(0, 0, 0, "⭐ 显式 null 不应把值改成 false 之外的任何东西（这里本已全 false）");

        // 反向验证：先全开，再传 null，应保持全开
        assertEquals(0, updatePrivacy(token, true, true, true, null).path("code").asInt());
        assertEquals(0, updatePrivacyRaw(token, "{\"likeNotify\":null}").path("code").asInt());
        assertFlags(1, 1, 1, "⭐ 显式 null 应保持原值（全开）");
        System.out.println("[privacy] ✅ 显式 null 与未传等价，均不改动原值");
    }

    // ==================================================================================
    //  三、⭐⭐ 审核类通知不可关闭（FR-NOTI-005，本接口的核心约束）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 审核通知传 false 也不生效；且不影响其他字段（FR-NOTI-005）")
    void auditNotifyCannotBeDisabled() throws Exception {
        String token = newToken();

        // 单独传 auditNotify=false
        JsonNode res = updatePrivacy(token, null, null, null, false);
        assertEquals(0, res.path("code").asInt(),
                "传 auditNotify=false 应返回成功（接受但忽略），而不是报错");
        assertFlags(1, 1, 1, "⭐ 只传 auditNotify=false 时不应有任何变化");

        // ⭐ 数据库里根本没有 audit_notify 列 —— 从数据模型上就不给它被关闭的可能
        //    （这里通过"三个偏好值均为默认 1"间接验证；列本身的存在性由 schema 决定）
        System.out.println("[privacy] ✅ 只传 auditNotify=false → 成功但无任何变化（1/1/1）");
    }

    @Test
    @DisplayName("⭐ 同时传 auditNotify=false 与其他关闭项：其他生效，审核项无效（但审核项本就不可关）")
    void auditFalseWithOthers() throws Exception {
        String token = newToken();

        // 同时传 false：三个可改项都关掉，auditNotify 传 false 应被忽略
        JsonNode res = updatePrivacy(token, false, false, false, false);
        assertEquals(0, res.path("code").asInt());
        assertFlags(0, 0, 0, "三个可改项应都关闭");

        // 审核通知依然"开启"—— 这一点通过"接口层不返回 auditNotify 状态"来体现，
        // 而真正保证是：user 表没有 audit_notify 列，无处可存"关闭"这个状态。
        System.out.println("[privacy] ✅ auditNotify=false 与三项关闭同时发送：三项生效（0/0/0），审核项被忽略");
    }

    @Test
    @DisplayName("⭐ 审核通知恒真：user 表不存在可用于关闭它的列（数据模型层验证）")
    void noAuditNotifyColumnExists() {
        // 用 JDBC 直接查表结构，确认"物理上没有可关闭审核通知的存储位置"。
        // 这比"代码里传 false 改回 true"更强：任何代码路径都不可能把审核通知关掉。
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' "
                        + "AND COLUMN_NAME LIKE '%audit%'", Integer.class);
        assertEquals(0, cnt,
                "⭐ user 表不应存在 audit_notify 之类的列 —— 审核通知不可关闭应由数据模型保证，"
                        + "而不是靠业务代码'传 false 改回 true'（后者一旦有别的写库路径就会破防）");

        // 同时确认三个可改列确实存在
        Integer flags = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' "
                        + "AND COLUMN_NAME IN ('like_notify','favorite_notify','comment_notify')", Integer.class);
        assertEquals(3, flags, "三个可改偏好列都应存在");

        System.out.println("[privacy] ✅ 数据模型层验证：user 表 0 个 audit 相关列、3 个可改偏好列");
    }

    // ==================================================================================
    //  四、鉴权与边界
    // ==================================================================================

    @Test
    @DisplayName("未登录返回 10002")
    void requiresLogin() throws Exception {
        JsonNode res = parse(mockMvc.perform(put("/user/privacy")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"likeNotify\":false}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(10002, res.path("code").asInt(), "未登录应返回 10002");
        System.out.println("[privacy] ✅ 未登录返回 10002");
    }

    @Test
    @DisplayName("已作废 token 返回 10002（与退出登录联动）")
    void revokedTokenRejected() throws Exception {
        String token = newToken();
        parse(mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn());

        JsonNode res = updatePrivacy(token, false, null, null, null);
        assertEquals(10002, res.path("code").asInt(), "已作废 token 应返回 10002");
        assertFlags(1, 1, 1, "已作废 token 的请求不得产生任何写入");
        System.out.println("[privacy] ✅ 已作废 token 返回 10002，且未写入任何变化");
    }

    @Test
    @DisplayName("响应为 Result<Void>：data 为 null，且不含偏好明细")
    void returnsNoData() throws Exception {
        String token = newToken();
        JsonNode res = updatePrivacy(token, false, null, null, null);
        assertEquals(0, res.path("code").asInt());
        assertEquals("success", res.path("message").asText());
        assertTrue(res.path("data").isMissingNode() || res.path("data").isNull(),
                "响应的 data 应为 null，实际：" + res.path("data"));
        System.out.println("[privacy] ✅ 响应为 {code:0, message:success, data:null}");
    }

    @Test
    @DisplayName("未知字段被忽略，不导致报错（前向兼容）")
    void unknownFieldsIgnored() throws Exception {
        String token = newToken();
        JsonNode res = updatePrivacyRaw(token,
                "{\"likeNotify\":false,\"someFutureField\":\"x\",\"anotherOne\":123}");
        assertEquals(0, res.path("code").asInt(), "未知字段不应导致失败（前端/后端版本不一致时仍可用）");
        assertFlags(0, 1, 1, "已知字段应正常生效");
        System.out.println("[privacy] ✅ 未知字段被忽略，已知字段正常生效（0/1/1）");
    }

    @Test
    @DisplayName("⭐ 只影响自己：改完不影响其他账号的偏好")
    void doesNotAffectOtherAccounts() throws Exception {
        String token = newToken();
        assertEquals(0, updatePrivacy(token, false, false, false, null).path("code").asInt());

        // seed 用户的偏好应保持默认 1/1/1
        User seed = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, "13800000001"));
        assertNotNull(seed, "seed 管理员应存在");
        assertEquals(1, seed.getLikeNotify(), "⭐ 改自己的偏好不应影响其他账号（按 userId 更新时条件写错会在此暴露）");
        assertEquals(1, seed.getFavoriteNotify());
        assertEquals(1, seed.getCommentNotify());

        System.out.println("[privacy] ✅ 只影响自己：seed 账号偏好仍为 1/1/1");
    }

    @Test
    @DisplayName("与 /user/me 联动：改偏好不影响基本资料与计数")
    void doesNotAffectOtherUserFields() throws Exception {
        String token = newToken();
        JsonNode before = parse(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data");

        assertEquals(0, updatePrivacy(token, false, false, false, null).path("code").asInt());

        JsonNode after = parse(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data");

        assertEquals(before.path("userId").asLong(), after.path("userId").asLong());
        assertEquals(before.path("phone").asText(), after.path("phone").asText());
        assertEquals(before.path("school").asText(), after.path("school").asText());
        assertEquals(before.path("role").asText(), after.path("role").asText());
        assertEquals(before.path("status").asText(), after.path("status").asText());
        assertEquals(before.path("postCount").asLong(), after.path("postCount").asLong());

        System.out.println("[privacy] ✅ 改偏好不影响基本资料与计数（部分更新只动目标列）");
    }
}
