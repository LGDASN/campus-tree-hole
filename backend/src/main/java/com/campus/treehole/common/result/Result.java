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
public class Result<T> implements com.campus.treehole.common.aspect.OperationLogAspect.Snapshotable {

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

    /**
     * 让 {@code Result} 代理负载的快照能力 —— 供 {@code @LogOperation} 切面使用。
     *
     * <p><b>⭐ 为什么需要这一步（本项目实际踩过的坑）</b>：
     * Controller 的返回类型是 {@code Result<SchoolCreateResponse>}，
     * 而 {@code SchoolCreateResponse} 才实现了快照接口。
     * 切面拿到的是<b>外层包装对象</b>，直接 {@code instanceof Snapshotable} 判断会失败，
     * 结果 {@code after_snapshot} 永远是 {@code null} ——
     * <b>而且不会报错</b>，只是审计日志里静默缺了快照。
     *
     * <p>与其让每个 Controller 都记得"返回裸对象"，不如在这里委托一次：
     * <b>只要负载实现了快照接口，无论外面套几层包装都能取到。</b>
     *
     * @return 负载的快照 JSON；负载不支持或为 null 时返回 {@code null}
     */
    public String toSnapshotJson() {
        if (data instanceof com.campus.treehole.common.aspect.OperationLogAspect.Snapshotable s) {
            return s.toSnapshotJson();
        }
        // 非快照负载（如 Result<Void>、Result<List<...>>）不记快照 ——
        // 这是正常情况，不是错误
        return null;
    }

    /**
     * 代理负载的"目标 ID" —— 供 {@code @LogOperation} 切面记录 {@code target_id}。
     *
     * <p><b>⭐ 为什么这层委托是必需的</b>："新增"类接口没有路径变量，
     * 新对象的 ID 只能由返回值提供（见 {@code Snapshotable.toTargetId()}）。
     * 而 Controller 返回的是 {@code Result<T>} 包装，
     * 切面若不透过包装取，就会写出一条 {@code target_id} 为空的日志 ——
     * <b>不报错，只是审计时查不到"这条日志说的是哪个对象"</b>。
     *
     * @return 负载提供的目标 ID；负载不支持或为 null 时返回 {@code null}
     */
    public Long toTargetId() {
        if (data instanceof com.campus.treehole.common.aspect.OperationLogAspect.Snapshotable s) {
            return s.toTargetId();
        }
        return null;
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
