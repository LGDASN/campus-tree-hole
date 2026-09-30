package com.campus.treehole.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.regex.Pattern;

/**
 * {@link NullOrPattern} 的校验器。
 *
 * <p><b>校验逻辑只有三步</b>：
 * <ol>
 *   <li>{@code null} → <b>合法</b>（字段未提供）</li>
 *   <li>去首尾空白后为空 → <b>合法</b>（视为未提供）</li>
 *   <li>否则 → 必须匹配正则</li>
 * </ol>
 *
 * <p><b>性能说明</b>：{@link Pattern} 在 {@link #initialize} 阶段<b>编译一次并缓存</b>，
 * 而不是每次 {@link #isValid} 都重新编译 —— 后者在校验高频接口时是明显的浪费。
 */
public class NullOrPatternValidator implements ConstraintValidator<NullOrPattern, String> {

    /** 编译后的正则（由 initialize 注入，isValid 只做匹配） */
    private Pattern pattern;

    @Override
    public void initialize(NullOrPattern annotation) {
        // 词条/正则来自注解，编译一次即可；这里的正则由开发者写死，不会是用户输入
        this.pattern = Pattern.compile(annotation.regexp());
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        // null 或空白 = 未提供，放行
        if (value == null || value.isBlank()) {
            return true;
        }
        return pattern.matcher(value).matches();
    }
}
