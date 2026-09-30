package com.campus.treehole.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * "可选字段 + 格式校验"约束 —— <b>null 或空白视为未提供（放行）；一旦有值就必须匹配正则</b>。
 *
 * <p><b>⭐ 为什么需要它（Jakarta 内置注解表达不了这个语义）</b>：
 *
 * <table border="1">
 *   <caption>内置注解对"可选字段"的表现</caption>
 *   <tr><th>注解</th><th>null</th><th>空字符串 ""</th><th>适合"可选字段"吗</th></tr>
 *   <tr><td>{@code @Pattern}</td><td>✅ 放行</td><td>❌ <b>执行正则、通常不通过</b></td>
 *       <td><b>不适合</b> —— 前端表单把未填字段序列化成 {@code ""} 是常态，
 *           会把"没填"误报成"格式错误"</td></tr>
 *   <tr><td>{@code @NotBlank}</td><td>❌ 拒绝</td><td>❌ 拒绝</td><td>不适合（那是必填）</td></tr>
 * </table>
 *
 * <p>本项目就踩过这个坑：注册接口的 {@code code}（短信验证码）标注"暂不校验、可缺省"，
 * 但前端传 {@code "code": ""} 时被 {@code @Pattern} 拒绝，返回
 * "验证码为 6 位数字" —— <b>提示还误导了用户</b>（他明明没填）。
 *
 * <p><b>用法</b>：
 * <pre>{@code
 * @NullOrPattern(regexp = "^\\d{6}$", message = "验证码为 6 位数字")
 * private String code;
 * }</pre>
 * 语义：不传 / {@code null} / 空串 / 纯空白 → 合法；传了实际内容 → 必须匹配正则。
 *
 * <p><b>何时该用它</b>：字段本身可选，但填了就不能乱填。典型场景：
 * 验证码、补充说明、备注、可选的联系方式等。
 * <b>必填字段不要用它</b> —— 那时应该用 {@code @NotBlank} + {@code @Pattern} 组合。
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = NullOrPatternValidator.class)
public @interface NullOrPattern {

    /** 有值时须匹配的正则 */
    String regexp();

    /** 校验失败时的提示文案 */
    String message() default "格式不正确";

    /** Bean Validation 规范要求的属性组 */
    Class<?>[] groups() default {};

    /** Bean Validation 规范要求的载荷 */
    Class<? extends Payload>[] payload() default {};
}
