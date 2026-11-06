package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 标记已读的验证 —— {@code PUT /notifications/{id}/read}（3.7.3）、
 * {@code PUT /notifications/read-all}（3.7.4）。
 *
 * <h2>本类守的四条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 归属校验</b>：不能把别人的通知标为已读（T-ANON-022）</li>
 *   <li><b>⭐⭐ 幂等</b>：重复标记成功，且**不刷新首次已读时间**</li>
 *   <li><b>⭐⭐ read-all 一条 UPDATE</b>：返回真实影响行数，且只动自己的</li>
 *   <li><b>⭐ 标记后未读数归零</b>（与 3.7.2 一致）</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationReadApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000261";
    private static final String PHONE_B = "13990000262";
    private static final String PASSWORD = "abc12345";
    private static final String SCHOOL = "测试隔离大学";

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("UPDATE school SET enabled = 1 WHERE name = ?", SCHOOL);
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, P));
        for (User u : users) {
            jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE user_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM audit_task WHERE assignee_id = ?", u.getId());
            jdbcTemplate.update("DELETE FROM upload_record WHERE user_id = ?", u.getId());
        }
        userMapper.delete(new LambdaQueryWrapper<User>().likeRight(User::getPhone, P));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    private JsonNode parse(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String register(String phone) throws Exception {
        JsonNode reg = parse(mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "password", PASSWORD, "school", SCHOOL, "agreed", true))))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, reg.path("code").asInt(), "注册失败：" + reg);
        return reg.path("data").path("token").asText();
    }

    private Long userIdOf(String token) throws Exception {
        return parse(mockMvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("userId").asLong();
    }

    private Long insertNotification(Long userId, String type, String title, boolean isRead) {
        jdbcTemplate.update(
                "INSERT INTO notification (user_id, type, title, content, target_type, target_id, is_read) "
                        + "VALUES (?, ?, ?, '', 'post', 1024, ?)",
                userId, type, title, isRead);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM notification WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, userId);
    }

    private JsonNode markRead(String token, Long id) throws Exception {
        var req = put("/notifications/" + id + "/read");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode markAllRead(String token) throws Exception {
        var req = put("/notifications/read-all");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private long unreadCount(String token) throws Exception {
        return parse(mockMvc.perform(get("/notifications/unread-count")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).path("data").path("unreadCount").asLong();
    }

    private Map<String, Object> row(Long id) {
        return jdbcTemplate.queryForMap(
                "SELECT is_read, read_at FROM notification WHERE id = ?", id);
    }

    // ==================================================================================
    //  ⭐⭐⭐ 归属校验
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 不能把别人的通知标为已读（横向越权，T-ANON-022）")
    void cannotMarkOthersNotification() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long uidB = userIdOf(tokenB);
        Long bNotification = insertNotification(uidB, "like", "5 人赞了你的树洞", false);

        JsonNode res = markRead(tokenA, bNotification);
        assertEquals(10003, res.path("code").asInt(),
                "⭐⭐⭐ 不能把别人的通知标为已读 —— 否则用户可以遍历 ID 修改他人数据。"
                        + "这是自动化安全测试的必测项（T-ANON-022）。实际：" + res.path("message").asText());

        // ⭐ B 的通知必须仍然是未读
        assertEquals(Boolean.FALSE, row(bNotification).get("is_read"),
                "⭐⭐ 越权请求不得产生任何副作用");

        // ⭐ B 自己标则成功
        assertEquals(0, markRead(tokenB, bNotification).path("code").asInt(), "B 自己标记应成功");

        System.out.println("[noti-read] ✅ 越权防护：A 标 B 的通知 → 10003，且 B 的通知仍未读");
    }

    @Test
    @DisplayName("⭐⭐ 通知不存在 → 10004（而不是 10003）")
    void notFoundWhenMissing() throws Exception {
        String token = register(PHONE_A);
        assertEquals(10004, markRead(token, 999999999L).path("code").asInt(),
                "⭐⭐ 不存在的通知应返回 10004 —— **先判存在、再判归属**，"
                        + "顺序反了会把「通知不存在」误报成「无权限」，"
                        + "用户看到「你没有权限」会以为是自己账号的问题");
        System.out.println("[noti-read] ✅ 不存在 → 10004");
    }

    // ==================================================================================
    //  ⭐⭐ 幂等
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 幂等：重复标记成功，且不刷新首次已读时间")
    void markReadIsIdempotent() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long id = insertNotification(uid, "comment", "有人回复了你的树洞", false);

        assertEquals(0, markRead(token, id).path("code").asInt(), "首次标记应成功");
        assertEquals(Boolean.TRUE, row(id).get("is_read"), "应变为已读");
        Object firstReadAt = row(id).get("read_at");
        assertNotNull(firstReadAt, "⭐ read_at 应被写入（没有它就无法回答「什么时候读的」）");

        Thread.sleep(50);

        assertEquals(0, markRead(token, id).path("code").asInt(),
                "⭐⭐ 重复标记已读必须返回成功 —— 前端可能因网络重试、或用户连点，"
                        + "报错只会让人困惑");
        assertEquals(firstReadAt, row(id).get("read_at"),
                "⭐⭐ 重复标记**不应刷新 read_at** —— read_at 是「首次已读时间」，"
                        + "被反复刷新就无法回答「这条通知是什么时候被看到的」");

        System.out.println("[noti-read] ✅ 幂等：二次标记成功，read_at 未变");
    }

    // ==================================================================================
    //  ⭐⭐ read-all
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ read-all：返回真实影响行数，只动自己的，未读数归零")
    void readAllWorks() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long uidA = userIdOf(tokenA);
        Long uidB = userIdOf(tokenB);

        // A 有 3 条未读 + 1 条已读
        insertNotification(uidA, "like", "5 人赞了你的树洞", false);
        insertNotification(uidA, "comment", "有人回复了你的树洞", false);
        insertNotification(uidA, "audit", "你的内容已被屏蔽", false);
        Long alreadyRead = insertNotification(uidA, "system", "系统公告", true);
        // B 有 2 条未读
        Long b1 = insertNotification(uidB, "like", "3 人赞了你的树洞", false);
        Long b2 = insertNotification(uidB, "comment", "有人回复了你的树洞", false);

        Object firstReadAtBefore = row(alreadyRead).get("read_at");

        JsonNode res = markAllRead(tokenA);
        assertEquals(0, res.path("code").asInt(), "应成功：" + res);
        assertEquals(3, res.path("data").path("updatedCount").asInt(),
                "⭐⭐ updatedCount 应是**真实影响行数**（A 的 3 条未读），"
                        + "让前端能提示「已清理 3 条未读」。实际："
                        + res.path("data").path("updatedCount").asInt());

        // ⭐ A 的未读全部清零
        assertEquals(0, unreadCount(tokenA), "⭐ 标记后 A 的未读数应为 0（与 3.7.2 一致）");

        // ⭐ B 完全不受影响
        assertEquals(Boolean.FALSE, row(b1).get("is_read"),
                "⭐⭐ read-all **只动自己的** —— 否则就是一次批量越权");
        assertEquals(Boolean.FALSE, row(b2).get("is_read"));
        assertEquals(2, unreadCount(tokenB), "⭐ B 的未读数仍为 2");

        // ⭐ 原本已读的那条不被重复写（read_at 保持）
        assertEquals(firstReadAtBefore, row(alreadyRead).get("read_at"),
                "⭐ 原本已读的通知不该被再次写入（条件里带了 is_read=0）");

        System.out.println("[noti-read] ✅ read-all：A 清 3 条，B 不受影响");
    }

    @Test
    @DisplayName("⭐ 没有未读时 read-all 返回 0（不报错）")
    void readAllWhenNothingUnread() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);

        assertEquals(0, markAllRead(token).path("data").path("updatedCount").asInt(),
                "⭐ 没有未读时应返回 0 而不是报错 —— 用户重复点「全部已读」不该看到错误");

        insertNotification(uid, "like", "5 人赞了你的树洞", true);
        assertEquals(0, markAllRead(token).path("data").path("updatedCount").asInt(),
                "⭐ 全部已读时同样返回 0");

        System.out.println("[noti-read] ✅ read-all 无未读 → 0");
    }

    @Test
    @DisplayName("⭐ read-all 不因通知条数多而变慢（一条 UPDATE）")
    void readAllIsSingleUpdate() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        // ⭐ 造 50 条未读，验证一次调用就全清（若实现是循环单条，这里会明显变慢）
        for (int i = 1; i <= 50; i++) {
            insertNotification(uid, "like", "有人赞了你的树洞", false);
        }
        long start = System.currentTimeMillis();
        JsonNode res = markAllRead(token);
        long cost = System.currentTimeMillis() - start;

        assertEquals(50, res.path("data").path("updatedCount").asInt(), "50 条应全部被标记");
        assertEquals(0, unreadCount(token), "未读数应为 0");
        assertTrue(cost < 2000,
                "⭐⭐ 一条 UPDATE 处理 50 条应在毫秒级完成（不能循环单条更新 —— "
                        + "那是 50 次数据库往返）。实际耗时：" + cost + "ms");

        System.out.println("[noti-read] ✅ read-all：50 条一次清完，" + cost + "ms");
    }

    // ==================================================================================
    //  ⭐ 权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 未登录 → 10002")
    void requiresLogin() throws Exception {
        assertEquals(10002, markRead(null, 1L).path("code").asInt(), "⭐ 标记已读必须登录");
        assertEquals(10002, markAllRead(null).path("code").asInt(), "⭐ read-all 必须登录");
        System.out.println("[noti-read] ✅ 未登录 10002（两个接口）");
    }

    @Test
    @DisplayName("⭐ 审核类通知也能标已读（但不可关闭）")
    void auditNotificationCanBeMarkedRead() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long id = insertNotification(uid, "audit", "你的内容已被屏蔽", false);

        assertEquals(0, markRead(token, id).path("code").asInt(), "应成功");
        assertEquals(Boolean.TRUE, row(id).get("is_read"),
                "⭐ 审核类通知**不能关闭**（合规要求必须送达），但**已读是另一件事** —— "
                        + "用户可以知道它存在、只是不想看角标");

        assertFalse(String.valueOf(row(id).get("is_read")).isEmpty());
        System.out.println("[noti-read] ✅ 审核通知可标已读");
    }
}
