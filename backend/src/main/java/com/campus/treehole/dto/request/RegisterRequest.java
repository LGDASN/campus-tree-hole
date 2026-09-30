package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import com.campus.treehole.common.validation.NullOrPattern;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求 —— 对应 {@code POST /auth/register}（《接口文档.md》3.1.1）。
 *
 * <p><b>⭐ 本类对文档的一处修正：增加了 {@link #password} 字段。</b>
 * 原接口文档的请求体只有 phone / code / school / agreed，但
 * FR-ACC-002 要求"<b>密码</b>登录"，而登录接口确实收 password ——
 * 注册时没有 password，这个账号的密码就无从产生。
 * 已与项目负责人确认：<b>注册时一并设置密码</b>，验证码作为凭证校验保留。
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

    /**
     * 短信验证码（6 位数字）。
     *
     * <p><b>⭐ 本字段可选：不传 / {@code null} / 空串 / 纯空白 均合法；一旦有值就必须是 6 位数字。</b>
     *
     * <p><b>⚠️ 当前版本不校验其内容与时效</b>，原因：项目尚无「发送验证码」接口、
     * 无验证码存储、未申请短信服务商（见《开发流程文档.md》阶段二说明）。
     * 保留字段与格式校验是为了<b>接口契约稳定</b>——前端按最终形态对接，将来补齐时无需改动前端。
     *
     * <p>补做时需要：① 新增发送验证码接口；② 验证码存 Redis（5 分钟 TTL）；
     * ③ 校验错误 5 次锁定 10 分钟（FR-ACC-001）。
     *
     * <p><b>为什么用 {@link NullOrPattern} 而不是 {@code @Pattern}</b>：
     * {@code @Pattern} 只对 {@code null} 放行，对<b>空字符串会执行正则</b> ——
     * 而前端表单把未填字段序列化成 {@code ""} 是常态，
     * 会被误报为"验证码为 6 位数字"（本项目实测踩到过）。
     * {@code NullOrPattern} 把 null 与空白一并视为"未提供"。
     */
    @NullOrPattern(regexp = "^\\d{6}$", message = "验证码为 6 位数字")
    private String code;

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
