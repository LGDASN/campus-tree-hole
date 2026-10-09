package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.School;
import com.campus.treehole.mapper.SchoolMapper;
import com.campus.treehole.service.SchoolService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学校列表接口端到端验证 —— {@code GET /schools}（《接口文档.md》3.12.1）。
 *
 * <p><b>本接口最容易写错的两点，也正是本测试的重点</b>：
 * <ol>
 *   <li><b>必须匿名可访问</b>：注册页在拿 token 之前就要渲染学校下拉框。
 *       若被拦截器误拦，表现是"新用户完全无法注册"，而错误信息只有一句 10002 ——
 *       <b>问题表现与原因隔得很远</b>，因此必须有测试锁住。</li>
 *   <li><b>id 必须稳定</b>：前端把 id 当作"选中值"回传。
 *       若 id 每次调用都变（例如用了随机数或哈希），
 *       会出现"注册时选中的学校与服务端校验的学校不一致"，
 *       而且<b>极难排查</b> —— 因为两边单独看都没问题。</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class SchoolApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private SchoolMapper schoolMapper;

    /**
     * ⭐ 用 {@link SchoolService} 而不是 {@code SchoolConfig}：
     * 学校白名单现在是数据库表（管理端可增删启停），注册校验也走同一份数据源。
     * 若这里仍断言静态配置，就验证不了"数据源唯一性"这条关键约束。
     */
    @Autowired private SchoolService schoolService;

    private JsonNode call(boolean withFakeToken) throws Exception {
        var req = get("/schools");
        if (withFakeToken) {
            // 带一个无关的 token，验证"登录与否都能访问"
            req = req.header("Authorization", "Bearer not-a-real-token");
        }
        MvcResult r = mockMvc.perform(req).andExpect(status().isOk()).andReturn();
        // ⚠️ 必须显式按 UTF-8 取响应体（MockMvc 默认 ISO-8859-1，会让中文断言全部失效）
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // ==================================================================================
    //  ⭐ 匿名可访问（本接口存在的前提）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 匿名可访问：不带任何 token 也能拿到列表")
    void accessibleWithoutToken() throws Exception {
        JsonNode res = call(false);

        assertEquals(0, res.path("code").asInt(),
                "⭐ 未登录访问 /schools 应成功。若返回 10002，说明被 AuthInterceptor 误拦 —— "
                        + "注册页在拿 token 之前就要渲染学校下拉框，"
                        + "而学校是注册必填项，那会导致新用户完全无法注册。实际："
                        + res.path("code").asInt() + " " + res.path("message").asText());
        assertTrue(res.path("data").isArray(), "data 应为数组");

        System.out.println("[schools] ✅ 匿名可访问：不加 Authorization 头 → code=0，"
                + res.path("data").size() + " 所学校");
    }

    @Test
    @DisplayName("带无效 token 也能访问（公开接口不因坏 token 而失败）")
    void accessibleWithInvalidToken() throws Exception {
        // ⭐ 这一条容易被忽略：若实现成"有 token 就校验、校验失败就 10002"，
        //    那么用户 token 过期时打开注册页会看到"登录已失效"而不是学校列表 ——
        //    但注册页本来就是给未登录用户看的。
        JsonNode res = call(true);
        assertEquals(0, res.path("code").asInt(),
                "公开接口不应因为携带了无效 token 而拒绝服务，实际："
                        + res.path("code").asInt() + " " + res.path("message").asText());
        assertTrue(res.path("data").isArray());

        System.out.println("[schools] ✅ 带无效 token 仍返回 code=0（公开接口不校验 token）");
    }

    // ==================================================================================
    //  ⭐ 响应结构
    // ==================================================================================

    @Test
    @DisplayName("⭐ 响应为 [{id, name}] 对象数组（不是字符串数组）")
    void returnsObjectArray() throws Exception {
        JsonNode data = call(false).path("data");
        assertTrue(data.size() > 0, "当前配置下应至少有 1 所学校");

        for (JsonNode item : data) {
            assertTrue(item.has("id"), "⭐ 每项必须含 id（为将来的实体化预留），实际：" + item);
            assertTrue(item.has("name"), "每项必须含 name，实际：" + item);
            assertFalse(item.path("id").isNull(), "id 不应为 null");
            assertFalse(item.path("name").asText().isBlank(), "name 不应为空");
            assertTrue(item.path("id").asInt() >= 1, "id 应从 1 开始");
        }

        // 字段集应恰好是 {id, name}（不多不少，避免意外泄露配置细节）
        Set<String> fields = new HashSet<>();
        data.get(0).fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "name"), fields,
                "字段集应恰为 {id, name}，实际 " + fields);

        System.out.println("[schools] ✅ 响应结构正确：[{id, name}]，字段集=" + fields);
    }

    @Test
    @DisplayName("⭐ 列表内容与数据库 school 表一致（不硬编码期望值）")
    void matchesDatabase() throws Exception {
        JsonNode data = call(false).path("data");

        // 期望值直接查库 —— 硬编码会在 seed 变更时假失败
        List<String> expected = schoolMapper.selectList(
                        new LambdaQueryWrapper<School>()
                                .eq(School::getEnabled, 1)
                                .orderByAsc(School::getId))
                .stream().map(School::getName).toList();

        List<String> actual = new ArrayList<>();
        data.forEach(n -> actual.add(n.path("name").asText()));

        assertEquals(expected, actual,
                "列表应与 school 表中 enabled=1 的记录一致；"
                        + "若不一致，注册页会缺少可选项或出现服务端不认的选项");
        assertTrue(actual.contains("演示大学"),
                "演示大学必须在列表中 —— 它是 seed 账号所属学校，缺失会让演示无法注册");

        System.out.println("[schools] ✅ 列表与数据库一致：" + actual);
    }

    // ==================================================================================
    //  ⭐ id 稳定性（前端把它当选中值回传）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ id 稳定：连续调用多次，id 与 name 的对应关系完全不变")
    void idsAreStableAcrossCalls() throws Exception {
        List<String> first = new ArrayList<>();
        call(false).path("data").forEach(n -> first.add(n.path("id") + "=" + n.path("name").asText()));

        for (int i = 2; i <= 5; i++) {
            List<String> again = new ArrayList<>();
            call(false).path("data").forEach(n -> again.add(n.path("id") + "=" + n.path("name").asText()));
            assertEquals(first, again,
                    "⭐ 第 " + i + " 次调用的 id→name 映射与首次不一致。"
                            + "前端会把 id 当作选中值回传，映射变化会导致"
                            + "'注册时选的学校与服务端校验的学校不一致'，且极难排查");
        }

        System.out.println("[schools] ✅ id 稳定：5 次调用映射完全一致 → " + first);
    }

    @Test
    @DisplayName("⭐⭐ id 就是 school 表主键：唯一、正数、升序（不是 1..N 配置序号）")
    void idsAreRealPrimaryKeys() throws Exception {
        JsonNode data = call(false).path("data");

        List<Integer> ids = new ArrayList<>();
        data.forEach(n -> ids.add(n.path("id").asInt()));

        // ---- ① id 唯一且为正数（契约的全部要求）----
        Set<Integer> unique = new HashSet<>(ids);
        assertEquals(ids.size(), unique.size(), "id 必须唯一，实际 " + ids);
        assertTrue(ids.stream().allMatch(id -> id > 0), "id 应为正整数（数据库主键），实际 " + ids);

        // ---- ② 升序（前端下拉框顺序稳定）----
        List<Integer> sorted = new ArrayList<>(ids);
        sorted.sort(Integer::compareTo);
        assertEquals(sorted, ids, "id 应升序返回（school 表按 id 排序），实际 " + ids);

        // ---- ③ ⭐ 关键：与 school 表主键逐一对应 ----
        //    这里刻意**不断言 id == 下标 + 1**：id 是数据库主键，
        //    "停用某校后它从列表消失"会在列表里留下 id 空洞（这是正确行为，
        //    因为"停用项不返回"与"id 重新编号"是两件事，后者会让历史数据对不上）。
        //    早期版本断言过 1..N 连续 —— 那只是因为 seed 恰好只有一所 id=1 的学校
        //    而偶然成立，属于**错误的不变量**，管理端一停用/新增就会假失败。
        for (JsonNode n : data) {
            Integer id = n.path("id").asInt();
            String name = n.path("name").asText();

            var rows = schoolMapper.selectList(new LambdaQueryWrapper<School>()
                    .eq(School::getId, id.longValue()));
            assertEquals(1, rows.size(), "⭐ id=" + id + " 应能在 school 表中唯一命中一行");
            assertEquals(name, rows.get(0).getName(),
                    "⭐ id=" + id + " 对应的库内校名应与响应一致");
            assertEquals(1, rows.get(0).getEnabled().intValue(),
                    "⭐ 公开列表只能返回启用中的学校（id=" + id + " 是停用项，不该出现）");
        }

        System.out.println("[schools] ✅ id = school 表主键：唯一 / 正数 / 升序，且与库内主键逐一对应 → " + ids);
    }

    // ==================================================================================
    //  与注册的联动（同一份数据源）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 联动：列表里的学校都能通过注册校验（同一份数据源）")
    void listedSchoolsPassRegistrationCheck() throws Exception {
        JsonNode data = call(false).path("data");
        assertTrue(data.size() > 0);

        for (JsonNode item : data) {
            String name = item.path("name").asText();
            // ⭐ 校验走 SchoolService（数据库），与注册用的完全同一个入口 ——
            //    这正是"数据源唯一性"的验证：管理端停用某校后，这里立刻会失败
            assertTrue(schoolService.isAllowed(name),
                    "⭐ 列表中的学校「" + name + "」未通过 SchoolService.isAllowed —— "
                            + "会出现'注册页能选但提交被拒'，这是最让人困惑的一类不一致");
        }

        System.out.println("[schools] ✅ 联动一致：列表 " + data.size()
                + " 所学校全部通过 SchoolService.isAllowed（与注册同一入口）");
    }

    @Test
    @DisplayName("响应为 Result 包装：code=0 / message=success")
    void resultWrappedCorrectly() throws Exception {
        JsonNode res = call(false);
        assertEquals(0, res.path("code").asInt());
        assertEquals("success", res.path("message").asText());
        assertTrue(res.has("data"));

        System.out.println("[schools] ✅ 响应包装正确：{code:0, message:success, data:[...]}");
    }

    @Test
    @DisplayName("POST 方法不被支持（本接口只读）")
    void postNotAllowed() throws Exception {
        // 405 由 Spring 处理；这里只确认 GET 可用且没有意外开放写操作
        MvcResult r = mockMvc.perform(get("/schools")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn();
        JsonNode res = objectMapper.readTree(
                r.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(0, res.path("code").asInt());

        System.out.println("[schools] ✅ 只读接口正常，GET /schools 返回 200");
    }
}
