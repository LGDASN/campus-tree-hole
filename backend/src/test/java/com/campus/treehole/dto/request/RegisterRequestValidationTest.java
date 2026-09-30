package com.campus.treehole.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RegisterRequest} 的注解校验单元测试。
 *
 * <p><b>为什么单独测这一层</b>：接口测试（{@code RegisterApiTest}）里格式非法与业务非法
 * 都返回 {@code 10001}，看不出究竟是<b>哪条约束</b>拦下的。本测试直接调 Bean Validation，
 * 能精确断言"某条约束是否生效"，出错时也能立刻看清是哪一条。
 *
 * <p><b>它实际抓到过一个假 bug</b>：接口测试曾用长度恰好 20 的密码当"超长"用例，
 * 断言失败被误判为校验失效；本测试用精确长度输入，直接暴露出"是测试数据错了"。
 */
@SpringBootTest
class RegisterRequestValidationTest {

    @Autowired
    private Validator validator;

    private Set<String> messages(String phone, String password, String school, Boolean agreed) {
        RegisterRequest r = new RegisterRequest();
        r.setPhone(phone);
        r.setPassword(password);
        r.setSchool(school);
        r.setAgreed(agreed);
        return validator.validate(r).stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.toSet());
    }

    /** 合法请求不应有任何违规 */
    private RegisterRequest valid() {
        RegisterRequest r = new RegisterRequest();
        r.setPhone("13912345678");
        r.setPassword("abc12345");
        r.setSchool("演示大学");
        r.setAgreed(true);
        return r;
    }

    @Test
    @DisplayName("合法请求：零违规")
    void validRequestPasses() {
        assertTrue(validator.validate(valid()).isEmpty(),
                "合法请求不应有违规：" + validator.validate(valid()));
    }

    @Test
    @DisplayName("密码长度边界：7 位拒绝 / 8 位通过 / 20 位通过 / 21 位拒绝")
    void passwordLengthBoundary() {
        // ⚠️ 定长字符串一律用 repeat 构造，不手写 —— 手写时极易数错位数，
        //    本测试就因此连续误判两次（把 20 位当"超长"、把 22 位当 21 位），
        //    白白怀疑了校验代码。下面每处都紧跟一个长度断言兜底。
        String p7  = "a1" + "b".repeat(5);                  // 7 位
        String p8  = "a1" + "b".repeat(6);                  // 8 位
        String p20 = "a1" + "b".repeat(18);                 // 20 位
        String p21 = "a1" + "b".repeat(19);                 // 21 位
        assertEquals(7, p7.length());
        assertEquals(8, p8.length());
        assertEquals(20, p20.length());
        assertEquals(21, p21.length());

        // 7 位（下边界外）—— 必须被拒
        assertTrue(messages("13900000001", p7, "演示大学", true)
                        .contains("密码长度须为 8-20 位"),
                "7 位密码应被 @Size 拒绝");

        // 8 位（下边界）—— 必须通过
        assertTrue(messages("13900000002", p8, "演示大学", true).isEmpty(),
                "8 位密码应通过（含字母+数字）");

        // 20 位（上边界）—— 必须通过
        assertTrue(messages("13900000003", p20, "演示大学", true).isEmpty(),
                "20 位密码应通过（上边界内）");

        // 21 位（上边界外）—— 必须被拒
        assertTrue(messages("13900000004", p21, "演示大学", true)
                        .contains("密码长度须为 8-20 位"),
                "21 位密码应被 @Size 拒绝");
    }

    @Test
    @DisplayName("密码强度：纯字母 / 纯数字 / 含空格 均被拒")
    void passwordStrength() {
        assertTrue(messages("13900000005", "abcdefghij", "演示大学", true)
                        .contains("密码必须同时包含字母和数字"),
                "纯字母应被 @Pattern 拒绝");
        assertTrue(messages("13900000006", "1234567890", "演示大学", true)
                        .contains("密码必须同时包含字母和数字"),
                "纯数字应被 @Pattern 拒绝");
        // 含空格的 8 位以上：\S 不允许空白，应被拒
        assertTrue(!messages("13900000007", "abc 1234", "演示大学", true).isEmpty(),
                "含空格的密码应被拒绝（\\S 不允许空白字符）");
        // 空密码
        assertTrue(messages("13900000008", "", "演示大学", true)
                        .contains("密码不能为空"),
                "空密码应被 @NotBlank 拒绝");
    }

    @Test
    @DisplayName("手机号格式校验")
    void phoneValidation() {
        assertTrue(messages(null, "abc12345", "演示大学", true).contains("手机号不能为空"));
        assertTrue(messages("12345", "abc12345", "演示大学", true).contains("手机号格式不正确"));
        assertTrue(messages("23812345678", "abc12345", "演示大学", true).contains("手机号格式不正确"));
        assertTrue(messages("139123456789", "abc12345", "演示大学", true).contains("手机号格式不正确"));
        assertTrue(messages("1391234567a", "abc12345", "演示大学", true).contains("手机号格式不正确"));
        assertTrue(messages("13912345678", "abc12345", "演示大学", true).isEmpty(), "合法手机号应通过");
    }

    @Test
    @DisplayName("school 与 agreed 校验")
    void agreedAndSchoolValidation() {
        // agreed 为 null → @NotNull 拦下
        assertTrue(messages("13900000009", "abc12345", "演示大学", null)
                        .contains("请先阅读并同意社区公约与隐私政策"),
                "agreed 缺省应被 @NotNull 拦下");
        // agreed = false → 注解层放行（业务层负责拒绝，见 AuthServiceImpl）
        assertTrue(messages("13900000010", "abc12345", "演示大学", false).isEmpty(),
                "agreed=false 在注解层合法，应由 Service 层拒绝（含明确文案）");

        assertTrue(messages("13900000011", "abc12345", null, true).contains("请选择学校"));
        assertTrue(messages("13900000012", "abc12345", "", true).contains("请选择学校"));
    }
}
