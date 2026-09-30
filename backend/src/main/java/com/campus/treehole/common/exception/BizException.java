package com.campus.treehole.common.exception;

import lombok.Getter;

/**
 * 业务异常 —— Service 层抛出，由全局异常处理器统一转成 {@code Result}。
 *
 * <p><b>用法约定（《开发流程文档.md》4.2）：Service 层抛本异常，
 * Controller 层不许写 try-catch</b>，统一由 {@link GlobalExceptionHandler} 兜底。
 *
 * <p>示例：
 * <pre>{@code
 * throw new BizException(ErrorCode.LOGIN_FAILED);
 * throw new BizException(ErrorCode.PARAM_ERROR, "该手机号已注册，请直接登录");
 * }</pre>
 */
@Getter
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    /** 用枚举默认文案 */
    public BizException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    /** 用自定义文案覆盖枚举默认文案（用于补充"具体哪里错了"） */
    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
