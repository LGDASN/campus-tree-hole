package com.campus.treehole.common.result;

import com.campus.treehole.common.exception.ErrorCode;
import lombok.Data;

/**
 * 统一响应结构 {@code {code, message, data}} —— 与《接口文档.md》1.2 节一一对应。
 *
 * <p>前端按 {@code code} 判断成功与否（0 = 成功，其余为错误码）。
 *
 * <p><b>所有 Controller 必须返回本类型，不许直接返回实体或 Map。</b>
 *
 * @param <T> 业务数据类型
 */
@Data
public class Result<T> {

    /** 状态码：0 = 成功，其余见 {@link ErrorCode} */
    private Integer code;

    /** 提示信息：成功固定为 "success"；失败为可直接展示给用户的描述 */
    private String message;

    /** 业务数据：失败时恒为 null */
    private T data;

    private Result(Integer code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    /** 成功（有数据） */
    public static <T> Result<T> success(T data) {
        return new Result<>(ErrorCode.SUCCESS.getCode(), "success", data);
    }

    /** 成功（无数据），如点赞、标记已读 */
    public static <T> Result<T> success() {
        return new Result<>(ErrorCode.SUCCESS.getCode(), "success", null);
    }

    /** 失败（用错误码枚举，message 取枚举文案） */
    public static <T> Result<T> fail(ErrorCode errorCode) {
        return new Result<>(errorCode.getCode(), errorCode.getMessage(), null);
    }

    /** 失败（用错误码枚举 + 自定义文案，用于补充具体原因） */
    public static <T> Result<T> fail(ErrorCode errorCode, String message) {
        return new Result<>(errorCode.getCode(), message, null);
    }
}
