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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ⭐⭐ 通知列表与未读数的验证 —— {@code GET /notifications}（3.7.1）、
 * {@code GET /notifications/unread-count}（3.7.2）。
 *
 * <h2>本类守的四条线</h2>
 * <ol>
 *   <li><b>⭐⭐⭐ 通知里没有任何对方身份</b>（连匿名昵称都不给）</li>
 *   <li><b>⭐⭐⭐ 只看得到自己的通知</b>（横向越权防护）</li>
 *   <li><b>⭐⭐ 未读数正确</b>，且与列表的 {@code isRead} 一致</li>
 *   <li><b>⭐ 类型筛选、分页、参数校验</b></li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private static final String P = "139";
    private static final String PHONE_A = "13990000241";
    private static final String PHONE_B = "13990000242";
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
            jdbcTemplate.update("DELETE FROM report WHERE reporter_id = ?", u.getId());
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

    /** 直接造一条通知（写入方在任务 11 才实现，这里只需验证读接口） */
    private Long insertNotification(Long userId, String type, String title, String content,
                                    boolean isRead) {
        jdbcTemplate.update(
                "INSERT INTO notification (user_id, type, title, content, target_type, target_id, is_read) "
                        + "VALUES (?, ?, ?, ?, 'post', 1024, ?)",
                userId, type, title, content, isRead);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM notification WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, userId);
    }

    private JsonNode list(String token, String... kv) throws Exception {
        var req = get("/notifications");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            req = req.param(kv[i], kv[i + 1]);
        }
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode unread(String token) throws Exception {
        var req = get("/notifications/unread-count");
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return parse(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode findItem(JsonNode res, Long id) {
        for (JsonNode n : res.path("data").path("list")) {
            if (n.path("notificationId").asLong() == id) {
                return n;
            }
        }
        return null;
    }

    // ==================================================================================
    //  ⭐⭐⭐ 零身份泄露
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 通知出参不含任何对方身份字段（连 nickName/avatarSeed 都没有）")
    void notificationHasNoSenderIdentity() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        // ⭐ 模拟真实的聚合通知文案：只有"有人"，没有"谁"
        Long id = insertNotification(uid, "like", "5 人赞了你的树洞", "", false);
        insertNotification(uid, "comment", "有人回复了你的树洞", "", true);

        JsonNode res = list(token, "size", "50");
        JsonNode item = findItem(res, id);
        assertNotNull(item, "应能查到通知：" + res);

        List<String> names = new ArrayList<>();
        item.fieldNames().forEachRemaining(names::add);
        for (String f : names) {
            String lower = f.toLowerCase();
            assertFalse(lower.contains("sender") || lower.contains("displayname")
                            || lower.contains("nickname") || lower.contains("identity")
                            || lower.contains("avatar") || lower.contains("userid"),
                    "⭐⭐⭐ 通知出参**绝不能含任何对方身份字段** —— "
                            + "通知的天然形态就是「谁对谁做了什么」，因此它最容易泄露身份。"
                            + "实际字段：" + names);
        }

        // ⭐ 文案本身也不能出现昵称
        String raw = item.toString();
        assertFalse(raw.contains("橘猫") || raw.contains("保温杯"),
                "⭐⭐ 文案里不该出现任何昵称 —— 写「有人回复了你的树洞」，"
                        + "不是「今晚的橘猫回复了你」。实际：" + raw);
        assertTrue(item.path("title").asText().contains("人"),
                "⭐ 标题应说明「有多少人/有人」，但不说是谁。实际：" + item.path("title").asText());

        System.out.println("[noti] ✅ 零身份泄露：字段=" + names + "，标题=" + item.path("title").asText());
    }

    @Test
    @DisplayName("⭐⭐⭐ 只看得到自己的通知（横向越权防护）")
    void onlySeesOwnNotifications() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long uidA = userIdOf(tokenA);
        Long uidB = userIdOf(tokenB);

        Long idA = insertNotification(uidA, "like", "5 人赞了你的树洞", "", false);
        Long idB = insertNotification(uidB, "like", "3 人赞了你的树洞", "", false);

        JsonNode aList = list(tokenA, "size", "50");
        assertNotNull(findItem(aList, idA), "A 应看到自己的通知");
        assertEquals(null, findItem(aList, idB),
                "⭐⭐⭐ A **不能**看到 B 的通知 —— user_id 来自登录态、绝不接受客户端传入。"
                        + "否则任何人都能翻别人的通知，等于看到「谁在什么时候干了什么」");

        JsonNode bList = list(tokenB, "size", "50");
        assertNotNull(findItem(bList, idB));
        assertEquals(null, findItem(bList, idA));

        System.out.println("[noti] ✅ 越权防护：各自只能看到自己的通知");
    }

    // ==================================================================================
    //  ⭐⭐ 未读数
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 未读数正确，且与列表 isRead 一致")
    void unreadCountIsCorrect() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);

        assertEquals(0, unread(token).path("data").path("unreadCount").asLong(),
                "⭐ 没有通知时未读数应为 0（而不是 null/报错）");

        insertNotification(uid, "like", "5 人赞了你的树洞", "", false);
        insertNotification(uid, "comment", "有人回复了你的树洞", "", false);
        insertNotification(uid, "audit", "你的内容已被屏蔽", "原因：包含人身攻击内容", true);

        assertEquals(2, unread(token).path("data").path("unreadCount").asLong(),
                "⭐⭐ 未读数应只统计 isRead=false 的（3 条里 1 条已读 → 2）");

        // ⭐ 与列表里的 isRead 对得上
        int unreadInList = 0;
        for (JsonNode n : list(token, "size", "50").path("data").path("list")) {
            if (!n.path("isRead").asBoolean()) {
                unreadInList++;
            }
        }
        assertEquals(2, unreadInList,
                "⭐⭐ 未读数与列表的 isRead 必须一致 —— 否则会出现"
                        + "「角标显示 2，翻列表只看到 1 条未读」这种自相矛盾");

        System.out.println("[noti] ✅ 未读数：3 条里 2 条未读，与列表一致");
    }

    @Test
    @DisplayName("⭐⭐ 只看得到自己的未读数")
    void unreadCountIsScopedToUser() throws Exception {
        String tokenA = register(PHONE_A);
        String tokenB = register(PHONE_B);
        Long uidA = userIdOf(tokenA);

        insertNotification(uidA, "like", "5 人赞了你的树洞", "", false);

        assertEquals(1, unread(tokenA).path("data").path("unreadCount").asLong(), "A 有 1 条未读");
        assertEquals(0, unread(tokenB).path("data").path("unreadCount").asLong(),
                "⭐⭐ B 的未读数不受 A 影响 —— 铃铛角标只统计自己的");

        System.out.println("[noti] ✅ 未读数按用户隔离");
    }

    // ==================================================================================
    //  ⭐ 筛选与分页
    // ==================================================================================

    @Test
    @DisplayName("⭐ 按类型筛选；非法类型 → 10001")
    void typeFilterWorks() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);

        Long like = insertNotification(uid, "like", "5 人赞了你的树洞", "", false);
        Long audit = insertNotification(uid, "audit", "你的内容已被屏蔽", "原因：包含人身攻击内容", true);

        JsonNode likeOnly = list(token, "type", "like", "size", "50");
        assertNotNull(findItem(likeOnly, like), "type=like 应含点赞通知");
        assertEquals(null, findItem(likeOnly, audit), "type=like 不该含审核通知");

        JsonNode auditOnly = list(token, "type", "audit", "size", "50");
        assertNotNull(findItem(auditOnly, audit));
        assertEquals(null, findItem(auditOnly, like));

        assertEquals(10001, list(token, "type", "unknown").path("code").asInt(),
                "⭐⭐ 非法类型必须报错 —— 静默忽略会让用户以为「我的通知里就这些」");
        assertEquals(10001, list(token, "size", "51").path("code").asInt(), "size 超 50 应被拒");

        System.out.println("[noti] ✅ 筛选：type 生效，非法值 10001");
    }

    @Test
    @DisplayName("⭐ 按时间倒序 + 游标分页不重不漏")
    void orderingAndPagination() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            ids.add(insertNotification(uid, "system", "系统通知 " + i, "", true));
        }

        JsonNode all = list(token, "size", "50");
        JsonNode data = all.path("data").path("list");
        // ⭐ 倒序：最后插入的排最前
        assertEquals(ids.get(2), data.get(0).path("notificationId").asLong(),
                "⭐ 通知应按时间**倒序**（最新的在最前）");

        JsonNode page1 = list(token, "size", "1");
        assertEquals(1, page1.path("data").path("list").size(), "size=1 应返回 1 条");
        assertTrue(page1.path("data").path("hasMore").asBoolean(), "应有更多");
        long cursor = page1.path("data").path("nextCursor").asLong();
        assertTrue(cursor > 0, "应返回 nextCursor");

        JsonNode page2 = list(token, "size", "1", "cursor", String.valueOf(cursor));
        long id1 = page1.path("data").path("list").get(0).path("notificationId").asLong();
        long id2 = page2.path("data").path("list").get(0).path("notificationId").asLong();
        assertFalse(id1 == id2, "⭐ 第二页不该重复第一页的记录");

        System.out.println("[noti] ✅ 排序与分页：倒序、cursor 正常、不重复");
    }

    @Test
    @DisplayName("⭐⭐ 未登录 → 10002")
    void requiresLogin() throws Exception {
        assertEquals(10002, list(null).path("code").asInt(), "⭐ 通知必须登录");
        assertEquals(10002, unread(null).path("code").asInt(), "⭐ 未读数也必须登录");
        System.out.println("[noti] ✅ 未登录 10002（列表 + 未读数）");
    }

    @Test
    @DisplayName("⭐ 审核类通知必须带理由（FR-NOTI-003）")
    void auditNotificationCarriesReason() throws Exception {
        String token = register(PHONE_A);
        Long uid = userIdOf(token);
        Long id = insertNotification(uid, "audit", "你的内容已被屏蔽",
                "原因：包含人身攻击内容。如有异议可提交申诉。", false);

        JsonNode item = findItem(list(token, "size", "50"), id);
        String content = item.path("content").asText();
        assertTrue(content.contains("原因"),
                "⭐⭐ 审核类通知**必须带理由**（FR-NOTI-003）—— "
                        + "不写理由的处置是治理机制里最伤用户信任的做法。实际：" + content);

        // ⭐ 点赞类通知正文为空
        Long likeId = insertNotification(uid, "like", "5 人赞了你的树洞", "", false);
        JsonNode likeItem = findItem(list(token, "size", "50"), likeId);
        assertTrue(likeItem.path("content").asText().isEmpty(),
                "⭐ 点赞/收藏类通知的正文应为空串（聚合通知只需标题），实际："
                        + likeItem.path("content").asText());

        System.out.println("[noti] ✅ 审核通知带理由；点赞通知正文为空");
    }
}
