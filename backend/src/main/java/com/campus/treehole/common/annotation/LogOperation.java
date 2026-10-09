package com.campus.treehole.common.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志注解 —— <b>管理端写操作的唯一留痕方式</b>（FR-ADMIN-003，NFR-S-010）。
 *
 * <p><b>⚠️ 本注解命名为 {@code LogOperation} 而不是 {@code OperationLog}，是刻意的</b>：
 * {@code entity.OperationLog} 是日志实体类，两者若同名，
 * <b>在被使用的每个文件里都无法同时 import</b>（single-type-import 冲突），
 * 只能靠全限定名绕开 —— 那是给后来者埋坑。
 * 名字读作"记录这次操作"，与实体"操作日志"区分清晰。
 *
 * <p><b>⭐⭐ 为什么必须用注解而不是在 Service 里手工 {@code insert}</b>：
 * 手工写法有三个必然的长期问题：
 * <ol>
 *   <li><b>会漏</b>：新增一个管理端写操作时，很容易忘记加一行 insert</li>
 *   <li><b>会不一致</b>：不同人写的 insert 里，操作人来源、快照格式、时间口径都可能不同</li>
 *   <li><b>会在事务之外</b>：如果日志写在业务方法之后、且业务方法抛了异常，
 *       手工写法往往连"这次操作失败过"都记不下来</li>
 * </ol>
 * 注解 + 切面把这三件事一次性统一，且<b>新增接口时只要标一个注解</b>。
 * （《项目结构文档.md》第四章硬约束第 3 条：不允许手工 insert operation_log。）
 *
 * <p><b>⚠️ 本注解只标在"管理端写操作"上</b>（{@code @RequireAdmin} / {@code @RequireAuditor} 的方法）。
 * 普通用户的发帖、评论、点赞<b>不记操作日志</b> ——
 * 那是业务数据本身，有自己的表；把用户行为也灌进审计日志只会让日志失去可读性。
 *
 * <p><b>用法</b>：
 * <pre>{@code
 * @LogOperation(action = "EDIT_SCHOOL", target = "school")
 * @RequireAdmin
 * @PutMapping("/admin/schools/{id}/status")
 * public Result<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody SchoolStatusRequest req) {
 *     schoolService.updateStatus(id, req);
 *     return Result.success();
 * }
 * }</pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface LogOperation {

    /**
     * 操作类型，对应 {@code operation_log.action}。
     *
     * <p><b>取值必须来自固定集合</b>（与《数据库设计.md》一致）：
     * {@code BAN_USER} / {@code MUTE_USER} / {@code BLOCK_POST} / {@code LIMIT_POST} /
     * {@code DELETE_COMMENT} / {@code EDIT_WORD} / {@code EDIT_AI_CONFIG} / {@code EDIT_PARAM} /
     * {@code EDIT_SCHOOL}。
     *
     * <p><b>⚠️ 不建议做成枚举类型</b>：{@code operation_log.action} 是 {@code VARCHAR(64)}，
     * 用字符串便于将来扩展而不必改表；把枚举写进注解还会让"数据库里已有历史值、
     * 但枚举里已删除"这类演进变得麻烦。<b>取值纪律靠评审而不是类型系统。</b>
     */
    String action();

    /**
     * 目标类型，对应 {@code operation_log.target_type}。
     *
     * <p>取值：{@code user} / {@code post} / {@code comment} / {@code word} /
     * {@code config} / {@code school}。
     */
    String target();

    /**
     * 是否为 {@code config} 类操作（目标 ID 可为空）。
     *
     * <p>{@code operation_log.target_id} 在 {@code config} 类操作下允许为 {@code NULL}
     * （如"修改 AI 配置"没有具体目标对象）。
     * 默认 {@code false}，即要求能解析出目标 ID。
     */
    boolean configTarget() default false;

    /**
     * 操作理由的 SpEL 表达式，对应 {@code operation_log.reason}（<b>{@code NOT NULL}</b>）。
     *
     * <p><b>⭐ 为什么用 SpEL 而不是"自动取第一个 String 参数"</b>：
     * 自动推断依赖<b>编译期保留参数名</b>（{@code -parameters} 或 debug 信息），
     * 一旦构建配置变化就会静默退化成"未填写理由" ——
     * <b>不报错，只是审计日志里的理由全是空的</b>，本项目实测踩过这个坑。
     * SpEL 显式指定引用哪个参数，构建配置怎么变都不会失效。
     *
     * <p><b>用法</b>（{@code #参数名} 或 {@code #对象.属性}）：
     * <pre>{@code
     * // 请求体里有 reason 字段
     * @LogOperation(action = "EDIT_SCHOOL", target = "school", reason = "#request.reason")
     * public Result<Void> updateStatus(@PathVariable Long id,
     *                                  @RequestBody SchoolStatusRequest request)
     *
     * // 理由本身就是一个 String 参数
     * @LogOperation(action = "EDIT_PARAM", target = "config", reason = "#reason")
     * public Result<Void> editParam(String key, String value, String reason)
     * }</pre>
     *
     * <p>留空时切面会回落到"按参数名推断"，并对推断失败的情况记 warn ——
     * <b>兜底存在，但不建议依赖它</b>。
     */
    String reason() default "";

    /**
     * 目标 ID 的 SpEL 表达式，对应 {@code operation_log.target_id}。
     *
     * <p>留空时切面会自动取 {@code @PathVariable} 的整型参数（覆盖绝大多数场景）。
     * 只有当目标 ID 藏在请求体里、或需要从别的参数推导时才需显式指定，
     * 例：{@code targetId = "#request.postId"}。
     */
    String targetId() default "";
}
