package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登录请求 —— 对应 {@code POST /auth/login}（《接口文档.md》3.1.2）。
 *
 * <p><b>⭐ 本类的校验刻意比注册宽松</b>：只校验"非空 + 长度"，
 * <b>不校验手机号格式</b>。
 *
 * <p>原因是安全考虑：若对登录的手机号做格式校验，格式不合法的请求会在
 * 进入 Service **之前**就被拦下并返回 {@code 10001 手机号格式不正确} ——
 * 这本身没什么问题，但会让"错误的手机号"与"未注册的手机号"返回**不同的错误码**，
 * 攻击者据此可以区分"这个号格式对但没注册"与"格式都不对"。
 *
 * <p>登录接口的错误响应应当**尽量单一**：只要是认证失败，无论是格式问题、
 * 未注册、还是密码错误，一律 {@code 10005}。这样攻击者无法从错误码差异中
 * 获得任何信息。**防账号枚举的关键不只是文案，还包括错误码本身。**
 */
@Data
public class LoginRequest {

    /** 手机号（不做格式校验，原因见类注释） */
    @NotBlank(message = "请输入手机号")
    @Size(max = 20, message = "手机号过长")
    private String phone;

    /** 密码（明文，HTTPS 传输，服务端与 BCrypt 哈希比对） */
    @NotBlank(message = "请输入密码")
    @Size(max = 64, message = "密码过长")
    private String password;
}
