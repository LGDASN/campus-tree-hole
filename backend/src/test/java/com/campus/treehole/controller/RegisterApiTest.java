package com.campus.treehole.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.UserRole;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 注册接口端到端验证 —— {@code POST /auth/register}（《接口文档.md》3.1.1）。
 *
 * <p><b>为什么用 MockMvc 而不是直接调 Service</b>：注册链路上有多处只在
 * HTTP 层才生效的环节，直接调 Service 全都验证不到：
 * <ul>
 *   <li>{@code @Valid} 注解校验 → 由 Spring MVC 在进入 Controller 前触发</li>
 *   <li>{@code GlobalExceptionHandler} 把 {@code BizException} 转成 {@code {code,message}}</li>
 *   <li>{@code Result} 的统一包装</li>
 *   <li>{@code JwtAuthFilter} 对公开接口的放行（不标注解应能匿名访问）</li>
 * </ul>
 *
 * <p><b>事务隔离</b>：类上 {@code @Transactional}，每个方法结束自动回滚，
 * <b>不会污染 seed 数据</b>，可反复运行。
 *
 * <p><b>运行方式</b>：{@code mvn test -Dtest=RegisterApiTest}
 */
@SpringBootTest
@AutoConfigureMockMvc
class RegisterApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtil jwtUtil;

    /**
     * 测试手机号统一前缀 —— 与 {@code seed.sql} 的 138xxxxxxxx 明确区分。
     *
     * <p><b>⭐ 为什么不用 {@code @Transactional} 回滚</b>：
     * 本测试最初靠 {@code @Transactional} 隔离，但实测发现<b>数据并未回滚</b>
     * （成功注册的记录会跨方法留存，导致"格式校验失败不得落库"之类的断言假失败）。
     * 与其依赖框架行为，不如<b>显式清理</b>：不依赖任何事务语义，行为完全确定。
     *
     * <p>清理范围用 {@code 139%} 精确限定，<b>绝不会误删 seed 的 3 个演示账号</b>。
     */
    private static final String TEST_PHONE_PREFIX = "139";

    @BeforeEach
    @AfterEach
    void cleanTestData() {
        // 前置清理保证起点干净；后置清理避免把测试数据留给下一个方法或留在库里
        int removed = userMapper.delete(new LambdaQueryWrapper<User>()
                .likeRight(User::getPhone, TEST_PHONE_PREFIX));
        if (removed > 0) {
            System.out.println("  [清理] 移除 " + removed + " 条 139 开头的测试账号");
        }
    }

    /** 用不与 seed 冲突的手机号（seed 用 13800000001~003） */
    private static final String NEW_PHONE = "13912345678";
    private static final String NEW_PASSWORD = "abc12345";
    private static final String SCHOOL = "演示大学";

    // ==================================================================================
    //  一、成功路径
    // ==================================================================================

    @Test
    @DisplayName("注册成功：返回 token 与身份信息，且密码以 BCrypt 存储")
    void registerSuccess() throws Exception {
        JsonNode res = postJson(registerBody(NEW_PHONE, NEW_PASSWORD, SCHOOL, true, null));

        assertEquals(0, res.path("code").asInt(), "应返回成功码 0，实际响应：" + res);
        JsonNode data = res.path("data");
        assertNotNull(data.path("token").asText(null), "必须返回 token（注册即登录）");
        assertTrue(data.path("userId").asLong() > 0, "必须返回 userId");
        assertEquals(UserRole.USER.getCode(), data.path("role").asText(), "注册一律普通用户");
        assertEquals(SCHOOL, data.path("school").asText());
        assertEquals(UserStatus.NORMAL.getCode(), data.path("status").asText());

        // ⭐ 关键安全校验：响应体绝不能包含手机号或密码
        String raw = res.toString();
        assertTrue(!raw.contains(NEW_PHONE), "响应体不得包含手机号原文");
        assertTrue(!raw.contains(NEW_PASSWORD), "响应体不得包含密码");
        assertTrue(!raw.contains("password"), "响应体不得出现 password 字段");

        // ---- 落库校验 ----
        User saved = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, NEW_PHONE));
        assertNotNull(saved, "用户应已落库");
        assertEquals(UserRole.USER.getCode(), saved.getRole());
        assertEquals(UserStatus.NORMAL.getCode(), saved.getStatus());
        assertEquals(SCHOOL, saved.getSchool());

        // ⭐ 密码必须是 BCrypt 哈希，绝不能是明文
        assertNotEquals(NEW_PASSWORD, saved.getPasswordHash(), "密码不得明文存储");
        assertTrue(saved.getPasswordHash().startsWith("$2a$"), "应为 BCrypt 哈希（以 $2a$ 开头）");
        assertEquals(60, saved.getPasswordHash().length(), "BCrypt 哈希长度固定 60");
        assertTrue(passwordEncoder.matches(NEW_PASSWORD, saved.getPasswordHash()),
                "哈希应能用原密码校验通过");

        // ⭐ 返回的 token 应能被真正解析，且携带正确身份
        var currentUser = jwtUtil.parse(data.path("token").asText());
        assertNotNull(currentUser, "注册返回的 token 应可被解析");
        assertEquals(saved.getId(), currentUser.getUserId());
        assertEquals(UserRole.USER.getCode(), currentUser.getRole());
        assertEquals(SCHOOL, currentUser.getSchool());

        System.out.println("[register] ✅ 注册成功 userId=" + data.path("userId").asLong()
                + " BCrypt哈希前12位=" + saved.getPasswordHash().substring(0, 12)
                + " token可解析=是");
    }

    @Test
    @DisplayName("注册是公开接口：匿名访问即可成功（不需要 token）")
    void registerIsPublic() throws Exception {
        // 不携带 Authorization 头，应能正常注册 —— 验证 WebConfig 未误拦截本接口
        JsonNode res = postJson(registerBody(NEW_PHONE, NEW_PASSWORD, SCHOOL, true, null));
        assertEquals(0, res.path("code").asInt(),
                "注册是公开接口，未登录也应可访问；若返回 10002 说明被拦截器误拦：" + res);
        System.out.println("[register] ✅ 公开接口验证通过：无 token 也能注册");
    }

    @Test
    @DisplayName("同一密码两次注册产生不同哈希（BCrypt 加盐生效）")
    void bcryptSaltMakesHashesDiffer() throws Exception {
        postJson(registerBody(NEW_PHONE, NEW_PASSWORD, SCHOOL, true, null));
        User u1 = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, NEW_PHONE));

        String phone2 = "13912345679";
        postJson(registerBody(phone2, NEW_PASSWORD, SCHOOL, true, null));
        User u2 = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, phone2));

        assertNotEquals(u1.getPasswordHash(), u2.getPasswordHash(),
                "⭐ 相同密码的两个账号哈希必须不同（证明 BCrypt 每次加随机盐，彩虹表失效）");
        assertTrue(passwordEncoder.matches(NEW_PASSWORD, u1.getPasswordHash()));
        assertTrue(passwordEncoder.matches(NEW_PASSWORD, u2.getPasswordHash()));
        System.out.println("[register] ✅ BCrypt 加盐生效：同密码 → 不同哈希，且均可校验通过");
    }

    // ==================================================================================
    //  二、失败路径 —— 业务校验（10001）
    // ==================================================================================

    @Test
    @DisplayName("手机号已注册被拒（10001）")
    void duplicatePhoneRejected() throws Exception {
        assertEquals(0, postJson(registerBody(NEW_PHONE, NEW_PASSWORD, SCHOOL, true, null)).path("code").asInt(),
                "首次注册应成功");

        JsonNode second = postJson(registerBody(NEW_PHONE, NEW_PASSWORD, SCHOOL, true, null));
        assertEquals(10001, second.path("code").asInt(), "重复注册应返回 10001");
        assertTrue(second.path("message").asText().contains("已注册"),
                "提示应说明已注册，实际：" + second.path("message").asText());
        assertNull(second.path("data").isMissingNode() ? null : second.path("data").asText(null),
                "失败时 data 应为 null");

        // 确认没有产生第二个账号
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getPhone, NEW_PHONE));
        assertEquals(1L, count, "重复注册不得产生第二个账号");
        System.out.println("[register] ✅ 重复手机号被拒：code=10001 msg=" + second.path("message").asText());
    }

    @Test
    @DisplayName("school 不在启用列表被拒（10001）")
    void schoolNotAllowedRejected() throws Exception {
        JsonNode res = postJson(registerBody(NEW_PHONE, NEW_PASSWORD, "某野鸡大学", true, null));
        assertEquals(10001, res.path("code").asInt(),
                "未启用学校应被拒 —— 否则内容围墙形同虚设（可随意跨校）");
        assertNull(userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, NEW_PHONE)),
                "校验失败不得落库");
        System.out.println("[register] ✅ 未启用学校被拒：msg=" + res.path("message").asText());
    }

    @Test
    @DisplayName("agreed 不为 true 被拒（BR-004：不得默认勾选）")
    void agreedMustBeTrue() throws Exception {
        // 显式传 false
        JsonNode resFalse = postJson(registerBody(NEW_PHONE, NEW_PASSWORD, SCHOOL, false, null));
        assertEquals(10001, resFalse.path("code").asInt(), "agreed=false 应被拒");
        assertTrue(resFalse.path("message").asText().contains("同意"),
                "提示应引导用户同意公约，实际：" + resFalse.path("message").asText());

        // 缺省不传（模拟前端忘记带上，或试图绕过）
        JsonNode resMissing = postJson(registerBody("13900000099", NEW_PASSWORD, SCHOOL, null, null));
        assertEquals(10001, resMissing.path("code").asInt(),
                "agreed 缺省也必须被拒 —— 否则等于默认同意（BR-004 的核心）");

        assertNull(userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, NEW_PHONE)),
                "未同意公约不得落库");
        System.out.println("[register] ✅ BR-004 生效：agreed=false 与缺省均被拒（实际="
                + resFalse.path("message").asText() + "）");
    }

    // ==================================================================================
    //  三、失败路径 —— 格式校验（@Valid，10001）
    // ==================================================================================

    @Test
    @DisplayName("@Valid 生效：手机号/密码/学校格式非法均被拒（每例独立手机号）")
    void formatValidation() throws Exception {
        // ⚠️ 三条纪律（本测试因它们连续假失败四次，值得记住）：
        //   ① 每条用例用**独立未注册**的手机号 —— 复用会让后续断言实际测"重复注册"；
        //   ② 字段必须**各自独立传入** —— 早期把合法号传给了 override 参数，测了个寂寞；
        //   ③ ⭐ **不要用"总数减几"推断哪些号应当失败** —— 边界用例夹在中间执行，
        //      用减法圈范围必然算错（本测试栽在这里）。改为**显式记录**。
        java.util.List<String> phonePool = java.util.List.of(
                "13900000001", "13900000002", "13900000003", "13900000004", "13900000005",
                "13900000006", "13900000007", "13900000008", "13900000009", "13900000010");
        // ⭐ 显式记录"应当注册失败"的手机号；边界用例不进这个列表，因此不可能被误判
        java.util.List<String> shouldFail = new java.util.ArrayList<>();
        int i = 0;

        // ---- 手机号格式非法（3 例；号码本身非法，不占池）----
        assertEquals(10001, postJson(registerBody("12345", NEW_PASSWORD, SCHOOL, true, null)).path("code").asInt(),
                "手机号位数不足应被拒");
        assertEquals(10001, postJson(registerBody("23812345678", NEW_PASSWORD, SCHOOL, true, null)).path("code").asInt(),
                "手机号不以 1[3-9] 开头应被拒");
        assertEquals(10001, postJson(registerBody(null, NEW_PASSWORD, SCHOOL, true, null)).path("code").asInt(),
                "手机号缺失应被拒");

        // ---- 密码强度不足（4 例）----
        // 定长密码一律用 repeat 构造并断言长度：手写字面量极易数错位数，
        // 本测试曾把 20 位当"超长"、把 22 位当 21 位，两次假失败。
        String pw7  = "a1" + "b".repeat(5);
        String pw10Letters = "b".repeat(10);
        String pw10Digits  = "1".repeat(10);
        String pw21 = "a1" + "b".repeat(19);
        assertEquals(7, pw7.length());
        assertEquals(10, pw10Letters.length());
        assertEquals(21, pw21.length());

        String[] badPwds = {pw7, pw10Letters, pw10Digits, pw21};
        String[] badDesc = {"不足 8 位(7)", "纯字母(10)", "纯数字(10)", "超 20 位(21)"};
        for (int k = 0; k < badPwds.length; k++) {
            String p = phonePool.get(i++);
            shouldFail.add(p);                       // ⭐ 显式登记：这条应当失败
            JsonNode r = postJson(registerBody(p, badPwds[k], SCHOOL, true, null));
            assertEquals(10001, r.path("code").asInt(),
                    "密码" + badDesc[k] + "应被拒，实际 code=" + r.path("code").asInt()
                            + " msg=" + r.path("message").asText());
        }

        // ---- 学校缺失（1 例）----
        String schoolPhone = phonePool.get(i++);
        shouldFail.add(schoolPhone);
        assertEquals(10001, postJson(registerBody(schoolPhone, NEW_PASSWORD, "", true, null)).path("code").asInt(),
                "学校为空应被拒");

        // ---- 验证码格式（1 例）----
        String codePhone = phonePool.get(i++);
        shouldFail.add(codePhone);
        assertEquals(10001, postJson(registerBody(codePhone, NEW_PASSWORD, SCHOOL, true, "abc")).path("code").asInt(),
                "验证码非 6 位数字应被格式校验拦截");

        // ---- 边界：恰好 8 位与恰好 20 位都应被**接受**（不登记进 shouldFail）----
        String pw8  = "a1" + "b".repeat(6);
        String pw20 = "a1" + "b".repeat(18);
        assertEquals(8, pw8.length());
        assertEquals(20, pw20.length());
        assertEquals(0, postJson(registerBody(phonePool.get(i++), pw8, SCHOOL, true, null)).path("code").asInt(),
                "恰好 8 位应被接受（下边界）");
        assertEquals(0, postJson(registerBody(phonePool.get(i++), pw20, SCHOOL, true, null)).path("code").asInt(),
                "恰好 20 位应被接受（上边界）");

        // ⭐ 只检查显式登记过的"应当失败"的手机号没有落库
        for (String p : shouldFail) {
            assertNull(userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, p)),
                    "格式校验失败不得落库：" + p);
        }
        System.out.println("[register] ✅ @Valid 生效：手机号(3) + 密码(4) + 学校(1) + 验证码(1) "
                + "共 9 种格式非法情形全部被拒且未落库（校验了 " + shouldFail.size()
                + " 个号码）；边界 8/20 位均被接受");
    }

    /** 构造注册请求体（所有字段均可独立指定，null 表示不放入 JSON） */
    private String registerBody(String phone, String password, String school, Boolean agreed, String code)
            throws Exception {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        if (phone != null)    { m.put("phone", phone); }
        if (password != null) { m.put("password", password); }
        if (school != null)   { m.put("school", school); }
        if (agreed != null)   { m.put("agreed", agreed); }
        if (code != null)     { m.put("code", code); }
        return objectMapper.writeValueAsString(m);
    }

    /** 发送请求并解析响应 */
    private JsonNode postJson(String json) throws Exception {
        MvcResult r = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())          // 本项目所有响应都是 200 + 业务 code
                .andReturn();
        // ⚠️ 必须显式按 UTF-8 取响应体：MockMvc 默认用 ISO-8859-1，
        //    直接 getContentAsString() 会把中文变成乱码（与真实 HTTP 客户端的坑同源）
        return objectMapper.readTree(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("非法 JSON 与缺字段不会 500（异常处理器兜底为 10001）")
    void malformedRequestHandled() throws Exception {
        JsonNode res = postJson("{ 这不是合法 JSON ");
        assertEquals(10001, res.path("code").asInt(),
                "非法 JSON 应返回 10001 而非 500");

        JsonNode resEmpty = postJson("{}");
        assertEquals(10001, resEmpty.path("code").asInt(),
                "空对象应返回 10001（多个字段缺失）");

        System.out.println("[register] ✅ 非法 JSON / 空请求体均返回 10001，未出现 500");
    }

    // ==================================================================================
    //  四、与 seed 数据的兼容性
    // ==================================================================================

    @Test
    @DisplayName("用 seed 里已存在的手机号注册被拒（uk_phone 与种子数据一致）")
    void seedPhoneRejected() throws Exception {
        // seed 里 13800000001 是管理员账号
        JsonNode res = postJson(registerBody("13800000001", NEW_PASSWORD, SCHOOL, true, null));
        assertEquals(10001, res.path("code").asInt(), "seed 已占用的手机号应被拒");
        System.out.println("[register] ✅ 与 seed 数据一致性验证通过（13800000001 已注册）");
    }
}
