package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求 —— 对应 {@code POST /auth/register}（《接口文档.md》3.1.1）。
 *
 * <p><b>⭐ 本类相对接口文档早期版本的两处调整（均已同步回文档）</b>：
 * <ol>
 *   <li><b>新增 {@link #password}</b> —— 原文档只有 phone / code / school / agreed，
 *       但登录接口（3.1.2）要求密码，注册时不设密码则账号密码无从产生</li>
 *   <li><b>移除 {@code code}（短信验证码）</b> —— 短信服务商需<b>企业主体</b>才能申请
 *       （模板还要备案），本项目为学生个人身份，该链路走不通。
 *       与其留一个永远不生效的字段，不如去掉：
 *       注册 = 手机号 + 密码 + 学校 + 勾选公约，<b>靠密码强度 + 后续的登录失败锁定防刷</b></li>
 * </ol>
 *
 * <p><b>⭐ 校验分层（前后端都要做，但服务端是最终防线）</b>：
 * <ul>
 *   <li>格式类校验（手机号、密码强度、长度）走注解，失败由
 *       {@code GlobalExceptionHandler} 统一转 {@code 10001}</li>
 *   <li>业务类校验（手机号是否已注册、学校是否在启用列表、{@code agreed}）在
 *       {@code AuthServiceImpl} 里做 —— 这些需要查库或读配置，注解表达不了</li>
 * </ul>
 */
@Data
public class RegisterRequest {

    /** 手机号：11 位中国大陆号码 */
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    /**
     * 密码（明文，HTTPS 传输，服务端 BCrypt 加盐哈希后存储）。
     *
     * <p>强度要求：<b>8-20 位，且必须同时包含字母与数字</b>。
     *
     * <p>注意：正则里的 {@code {8,20}} 已经表达了长度约束，
     * {@code @Size} 与之重复。保留 {@code @Size} 是为了给出更直接的"长度须为 8-20 位"文案
     * （正则不匹配时的默认提示对用户不友好）。两者都通过才放行，不冲突。
     */
    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 20, message = "密码长度须为 8-20 位")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d)\\S{8,20}$",
            message = "密码必须同时包含字母和数字")
    private String password;

    /** 学校名称：须在系统已启用学校列表中（决定内容可见范围，BR-002 / FR-ACC-003） */
    @NotBlank(message = "请选择学校")
    @Size(max = 128, message = "学校名称过长")
    private String school;

    /**
     * 是否同意社区公约与隐私政策。
     *
     * <p><b>⭐ 必须显式传 {@code true}</b>（BR-004：公约不得默认勾选）。
     * 用 {@code @NotNull} 而非 {@code @AssertTrue} 是有意的 ——
     * 这样"传了 false"与"没传"都会落到 Service 层的同一个校验里，
     * 返回同一句明确文案，便于前端展示"请先阅读并同意"。
     */
    @NotNull(message = "请先阅读并同意社区公约与隐私政策")
    private Boolean agreed;
}
