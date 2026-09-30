package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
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
 * <p><b>为什么用两次校验（服务端 + 前端）</b>：前端做即时提示，服务端是最终防线 ——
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

    /** 新密码：8-20 位，须同时包含字母与数字（与注册一致） */
    @NotBlank(message = "请输入新密码")
    @Size(min = 8, max = 20, message = "新密码长度须为 8-20 位")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d)\\S{8,20}$",
            message = "新密码必须同时包含字母和数字")
    private String newPassword;
}
