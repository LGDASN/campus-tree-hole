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
 * <p>本项目实测踩过这个坑：某个可选字段前端传了空串，被 {@code @Pattern} 拒绝，
 * 返回的却是"格式不正确" —— 用户明明没填，却被告知格式错了。
 *
 * <p><b>用法</b>：
 * <pre>{@code
 * @NullOrPattern(regexp = "^1[3-9]\\d{9}$", message = "联系电话格式不正确")
 * private String contactPhone;   // 可不填；填了必须是合法手机号
 * }</pre>
 * 语义：不传 / {@code null} / 空串 / 纯空白 → 合法；传了实际内容 → 必须匹配正则。
 *
 * <p><b>何时该用它</b>：字段本身可选，但填了就不能乱填。典型场景：
 * 可选的联系方式、补充说明、备注、外部链接等<b>由调用方决定是否提供的字段</b>。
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
