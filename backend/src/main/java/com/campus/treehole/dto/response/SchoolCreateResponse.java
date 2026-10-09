package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 新增学校响应 —— 对应 {@code POST /admin/schools}（《接口文档.md》3.12.3）。
 *
 * <p><b>⭐ 本类实现了 {@link OperationLogAspect.Snapshotable}</b>：
 * 返回值会被切面直接用作 {@code operation_log.after_snapshot}。
 * 这样"新增了什么"由业务方法显式决定，而不是靠切面反射猜测 ——
 * <b>日志是最不该出现意外内容的地方</b>。
 *
 * <p><b>⚠️ 快照只含变更字段</b>：{@code {"id":2,"name":"...","enabled":true}} ——
 * 不含任何用户信息、内容全文。日志长期保留，抄了内容全文等于内容"删了还在"。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SchoolCreateResponse implements OperationLogAspect.Snapshotable {

    private Long id;

    private String name;

    /** 新增的学校默认启用 —— 管理端添加后应当立即可用 */
    private Boolean enabled;

    /**
     * 生成操作日志的 {@code after_snapshot}。
     *
     * <p>手写 JSON 而不是用 Jackson：<b>快照内容必须是稳定、可预期的</b>，
     * 用序列化框架会因为将来给本类加字段而静默改变日志内容。
     */
    @Override
    public String toSnapshotJson() {
        return "{\"id\":" + id + ",\"name\":\"" + escape(name) + "\",\"enabled\":" + enabled + "}";
    }

    /**
     * ⭐ 提供目标 ID 供操作日志使用。
     *
     * <p><b>为什么必须由返回值提供</b>："新增"接口<b>没有路径变量</b> ——
     * 新学校的 ID 是插入之后才产生的，切面无法从参数里取到。
     * 没有这个方法，日志会出现"{@code target_id} 为 null"，
     * 于是"这条日志说的是哪个学校"就丢了，而<b>这种缺失不会报错</b>。
     */
    @Override
    public Long toTargetId() {
        return id;
    }

    /** 转义 JSON 字符串中的双引号与反斜杠（学校名可能含这些字符） */
    static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
