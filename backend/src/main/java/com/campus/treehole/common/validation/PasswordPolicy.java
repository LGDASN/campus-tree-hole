package com.campus.treehole.common.validation;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;

/**
 * 密码强度规则 —— <b>全项目唯一实现</b>（8-20 位，须同时包含字母与数字）。
 *
 * <p><b>⭐ 为什么要有这个类（而不是各处写 {@code @Pattern}）</b>：
 * 本项目的密码校验必须出现在<b>两个层次</b>，但规则只能有一份：
 * <ul>
 *   <li><b>注解层</b>（{@code @Size} + {@code @Pattern}）—— 注册接口用。
 *       校验发生在进入 Controller 方法体之前，返回 {@code 10001}，文案由注解的 message 给出</li>
 *   <li><b>业务层</b>（本类的 {@link #validateNewPassword}）—— 修改密码接口用。
 *       见下方"为什么改密不能只用注解"</li>
 * </ul>
 * 若把规则复制成两份（一份 {@code @Pattern} 正则、一份 Java 代码），
 * 改长度上限时必然漏改一处 —— 那正是"注册允许 8-20、改密允许 8-32"这个历史坑的成因
 * （《接口文档.md》3.1.5 记录了这次修正）。
 *
 * <p><b>⭐⭐ 为什么修改密码必须在业务层校验强度（本类的存在理由）</b>：
 * {@code ChangePasswordRequest} 上的 {@code @Valid} 在进入 Service <b>之前</b>执行，
 * 因此"原密码错误 + 新密码强度不足"这种请求会在 {@code @Valid} 阶段就被拒绝，
 * 返回 {@code 10001}（参数错误）而<b>不是</b> {@code 10005}（原密码错误）。
 * 文档要求"<b>先验原密码，再校强度</b>"（顺序即安全），
 * 否则攻击者无需知道原密码，就能用错误码差异探测"新密码规则是什么"。
 * 结论：改密接口把强度校验从注解层<b>下移到业务层</b>，排在原密码比对之后。
 *
 * <p><b>合规文案</b>：{@code 8-20} 与注册完全一致（见《需求规约书.md》FR-ACC-001、
 * 《接口文档.md》3.1.1 / 3.1.5）。早期的 8-32 已废止。
 */
public final class PasswordPolicy {

    /** 长度下限（与注册一致） */
    public static final int MIN_LENGTH = 8;

    /** 长度上限（与注册一致；文档早期的 32 已废止） */
    public static final int MAX_LENGTH = 20;

    /**
     * 强度正则 —— 与 {@code RegisterRequest} 的 {@code @Pattern} <b>逐字一致</b>。
     *
     * <p>{@code (?=.*[A-Za-z])} 至少一个字母，{@code (?=.*\d)} 至少一个数字，
     * {@code \S{8,20}} 不含空白且长度 8-20（长度由正则本身兜住，
     * 这样即使有人只改注解上的 {@code @Size} 也不会出现"正则放行超长"）。
     */
    public static final String PATTERN = "^(?=.*[A-Za-z])(?=.*\\d)\\S{" + MIN_LENGTH + "," + MAX_LENGTH + "}$";

    private PasswordPolicy() {
    }

    /**
     * 校验新密码强度，不合规直接抛 {@code 10001}。
     *
     * <p><b>调用时机是安全设计的一部分</b>：只允许在<b>原密码校验通过之后</b>调用。
     *
     * @param newPassword 待校验的密码（null / 空由本方法兜住，调用方不必先判空 ——
     *                    注解层的 {@code @NotBlank} 已拦一层，这里是业务层的第二道防线）
     * @throws BizException {@code 10001} 长度不在 8-20 之间，或未同时包含字母与数字
     */
    public static void validateNewPassword(String newPassword) {
        if (newPassword == null || newPassword.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请输入新密码");
        }
        if (newPassword.length() < MIN_LENGTH || newPassword.length() > MAX_LENGTH) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "新密码长度须为 " + MIN_LENGTH + "-" + MAX_LENGTH + " 位");
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < newPassword.length(); i++) {
            char c = newPassword.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            } else if (Character.isWhitespace(c)) {
                // 与注册的 \S 口径一致：不允许空白字符
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "新密码不能包含空格等空白字符（须为 " + MIN_LENGTH + "-" + MAX_LENGTH + " 位且含字母与数字）");
            }
        }
        if (!hasLetter || !hasDigit) {
            throw new BizException(ErrorCode.PARAM_ERROR, "新密码必须同时包含字母和数字");
        }
    }
}
