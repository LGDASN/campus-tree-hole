package com.campus.treehole.dto.request;

import com.campus.treehole.common.validation.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改密码请求 —— 对应 {@code PUT /user/password}（《接口文档.md》3.1.5）。
 *
 * <p><b>⭐ 密码强度与注册保持一致（8-20 位，含字母与数字）</b>：
 * 接口文档早期版本写的是 8-32 位，与注册（8-20）不一致 —— 那会产生一个真实陷阱：
 * <b>用户能把密码改成 32 位，但这个长度在注册时是不允许的</b>，
 * 于是"密码长度上限"取决于它是怎么设的。已统一为 8-20 并回改文档。
 *
 * <p><b>⭐⭐ 为什么这里的 {@code @Pattern}（含字母与数字）被移到了 Service 层</b>：
 * 注解校验由 {@code @Valid} 在进入 Controller 方法体之前执行，
 * 因此 {@code @Valid} 上的强度约束会<b>抢在原密码比对之前</b>生效 ——
 * "原密码错 + 新密码弱"会返回 {@code 10001} 而不是 {@code 10005}，
 * 攻击者无需知道原密码即可用错误码差异探测密码规则。
 * 文档要求"<b>先验原密码，再校强度</b>"（顺序即安全），
 * 所以强度校验下移到 {@code UserServiceImpl.changePassword} 的原密码比对之后，
 * 规则实现在 {@link PasswordPolicy#validateNewPassword(String)}（与注册同一份）。
 *
 * <p><b>这里保留的 {@code @Size} 只做"长度预筛"</b>：纯字母/纯数字能走到 Service 层再被拒，
 * 顺序仍然是"原密码 → 强度"，不会破坏上述安全顺序。
 * 边界（8/20 接受、7/21 拒绝）在这一层就被覆盖。
 *
 * <p><b>为什么还保留前端校验</b>：前端做即时提示，服务端是最终防线 ——
 * 前端校验只影响体验，绕过它不该有任何后果。
 */
@Data
public class ChangePasswordRequest {

    /**
     * 原密码。
     *
     * <p>不做强度校验 —— 老密码可能是在更宽松的规则下设置的。
     * 这里只校验非空，正确性由 Service 层用 BCrypt 比对判断。
     */
    @NotBlank(message = "请输入原密码")
    @Size(max = 64, message = "原密码过长")
    private String oldPassword;

    /**
     * 新密码。
     *
     * <p>⚠️ <b>这里刻意不写 {@code @Pattern}</b>：强度校验必须排在原密码比对<b>之后</b>，
     * 详见类注释与 {@link PasswordPolicy}。长度预筛保留，保证 7/21 位在注解层就被拒。
     */
    @NotBlank(message = "请输入新密码")
    @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH,
            message = "新密码长度须为 8-20 位")
    private String newPassword;
}
