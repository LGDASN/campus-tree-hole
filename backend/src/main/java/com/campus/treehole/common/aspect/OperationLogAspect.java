package com.campus.treehole.common.aspect;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.entity.OperationLog;
import com.campus.treehole.security.CurrentUser;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.PathVariable;

import java.lang.reflect.Parameter;

/**
 * 操作日志切面 —— 处理 {@link LogOperation} 注解（FR-ADMIN-003，NFR-S-010）。
 *
 * <p><b>⭐⭐ 为什么用环绕通知（{@code @Around}）而不是后置通知</b>：
 * <ul>
 *   <li><b>只有成功才记</b>：业务方法抛异常（如"不允许停用最后一所学校"）说明操作<b>没有发生</b>，
 *       记一条"停用了某校"的日志是错的 —— 那会让审计记录与事实不符。
 *       环绕通知可以精确区分"正常返回"与"抛异常"。</li>
 *   <li><b>能拿到返回值做快照</b>：如新增学校返回 {@code {id, name, enabled}}，
 *       直接作为 {@code after_snapshot} 比再查一次库简单可靠。</li>
 * </ul>
 *
 * <p><b>⚠️ 本切面只处理标注了注解的方法</b>，对普通用户接口（发帖、评论、点赞）零开销。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperationLogAspect {


    private final OperationLogService operationLogService;

    /**
     * 环绕通知：业务方法正常返回后写一条操作日志。
     *
     * <p><b>执行顺序</b>：
     * <ol>
     *   <li>先执行原方法（{@code pjp.proceed()}）</li>
     *   <li>正常返回 → 组装并写入日志</li>
     *   <li><b>抛异常 → 不写日志</b>（操作没发生），异常原样抛出</li>
     * </ol>
     *
     * <p><b>⚠️ 日志写入在业务方法之后、但仍在同一线程</b>：
     * 若业务方法在事务中，日志写入也在这个事务里 ——
     * 业务回滚时日志一起回滚，这与"操作没发生就不该有日志"是一致的。
     */
    @Around("@annotation(logOperation)")
    public Object around(ProceedingJoinPoint pjp, LogOperation logOperation) throws Throwable {
        // ---- 1. 先执行原方法。抛异常时不写日志，异常原样向上抛 ----
        Object result = pjp.proceed();

        // ---- 2. 组装日志 ----
        try {
            CurrentUser operator = UserContext.get();
            if (operator == null) {
                // 标注解的方法都应有 @RequireAdmin / @RequireAuditor，
                // 走到这里说明注解用错了地方（标在了公开接口上）。
                log.error("⭐ @LogOperation 标在了未登录可访问的方法上，无法记录操作人：{}",
                        pjp.getSignature().toShortString());
                return result;
            }

            MethodSignature sig = (MethodSignature) pjp.getSignature();

            OperationLog entry = new OperationLog();
            entry.setOperatorId(operator.getUserId());
            // ⭐ 留痕"操作当时的角色"：角色变更后历史记录不改，
            //    否则"这个人当年是管理员"这件事会被后来降权抹掉
            entry.setOperatorRole(operator.getRole());
            entry.setAction(logOperation.action());
            entry.setTargetType(logOperation.target());
            entry.setTargetId(resolveTargetId(pjp, sig, logOperation, result));
            entry.setReason(resolveReason(pjp, sig, logOperation));
            entry.setAfterSnapshot(toSnapshot(result));

            operationLogService.record(entry);
        } catch (Exception e) {
            // ⭐ 组装日志本身出错也不能影响业务结果（业务方法已经成功执行了）。
            //    这与 OperationLogService.record 的"失败不抛异常"是同一个原则。
            log.error("⭐ 组装操作日志失败（不影响业务操作）：{}", pjp.getSignature().toShortString(), e);
        }

        return result;
    }

    // ==================================================================================
    //  取值辅助
    // ==================================================================================

    /**
     * 解析目标 ID。
     *
     * <p><b>解析顺序</b>：
     * <ol>
     *   <li>注解里显式写的 {@code targetId} SpEL（最可靠）</li>
     *   <li>{@code @PathVariable} 的整型参数（覆盖 {@code /admin/schools/{id}/status} 这类）</li>
     *   <li>参数名为 {@code id} 的整型参数（兜底）</li>
     *   <li>都取不到 → {@code null} 并记 warn</li>
     * </ol>
     *
     * <p><b>⚠️ 第 ④ 步为什么要记 warn</b>：{@code target_id} 为空时日志照样写入，
     * 只是<b>失去了"这条日志说的是哪个对象"</b>。这种缺失不会报错，
     * 只会让审计时查不到东西 —— <b>必须留下痕迹，否则没人会发现</b>。
     * （本项目实测出现过：日志写进去了，但 target_id 为空，只能靠这条 warn 定位。）
     */
    private Long resolveTargetId(ProceedingJoinPoint pjp, MethodSignature sig,
                                 LogOperation ann, Object result) {
        // ① 显式 SpEL
        if (!ann.targetId().isBlank()) {
            Object v = readExpressionValue(pjp.getArgs(), sig.getMethod().getParameters(), ann.targetId());
            if (v instanceof Number n) {
                return n.longValue();
            }
            if (v != null) {
                try {
                    return Long.parseLong(String.valueOf(v));
                } catch (NumberFormatException e) {
                    log.warn("⭐ @LogOperation 的 targetId 表达式求值结果不是数字：expr={}, value={}",
                            ann.targetId(), v);
                }
            }
        }

        Parameter[] params = sig.getMethod().getParameters();
        Object[] args = pjp.getArgs();

        // ② @PathVariable 的整型参数
        for (int i = 0; i < params.length && i < args.length; i++) {
            if (params[i].isAnnotationPresent(PathVariable.class) && args[i] instanceof Number n) {
                return n.longValue();
            }
        }
        // ③ 名称为 id 的整型参数
        for (int i = 0; i < params.length && i < args.length; i++) {
            if ("id".equals(params[i].getName()) && args[i] instanceof Number n) {
                return n.longValue();
            }
        }

        // ④ ⭐ 回落到返回值自己提供的目标 ID
        //    这是"新增"类操作唯一的来源 —— 被创建对象的 ID 在执行后才产生，
        //    参数里根本没有。见 Snapshotable.toTargetId() 的说明。
        if (result instanceof Snapshotable s) {
            Long fromResult = s.toTargetId();
            if (fromResult != null) {
                return fromResult;
            }
        }

        if (!ann.configTarget()) {
            log.warn("⭐ 未能从 {} 解析出目标 ID，本次日志的 target_id 将为空 —— "
                            + "请在注解里写 targetId = \"#xxx\"，或让返回值实现 Snapshotable.toTargetId()",
                    sig.toShortString());
        }
        return null;
    }

    /**
     * 解析操作理由。
     *
     * <p><b>解析顺序</b>：① 注解里的 {@code reason} SpEL（推荐）→
     * ② 名为 {@code reason} 的 String 参数 → ③ 第一个非空 String 参数（兜底，记 warn）。
     *
     * <p><b>⭐ 为什么以 SpEL 为主</b>：自动推断依赖"编译期保留参数名"，
     * 构建配置一变就会静默退化成"未填写理由"——<b>不报错，只是审计日志里的理由全空</b>。
     * 本项目实测踩过这个坑，因此把显式表达式作为推荐路径。
     *
     * <p><b>⚠️ 兜底路径也记 warn</b>：兜底一旦取错，理由会张冠李戴 ——
     * 那比空理由更危险（看起来有理由，但说的是别的事）。
     * 留下痕迹，评审时能发现"这个注解没写 reason 表达式"。
     */
    private String resolveReason(ProceedingJoinPoint pjp, MethodSignature sig, LogOperation ann) {
        Parameter[] params = sig.getMethod().getParameters();

        // ① 注解里显式写的表达式（推荐路径，见 readExpressionValue 的说明）
        if (!ann.reason().isBlank()) {
            String v = readExpressionValue(pjp.getArgs(), params, ann.reason());
            if (v != null && !v.isBlank()) {
                return v;
            }
            log.warn("⭐ @LogOperation 的 reason 表达式未取到值：expr={}（方法 {}）",
                    ann.reason(), sig.toShortString());
            return null;
        }

        Object[] args = pjp.getArgs();

        // ② 参数名恰为 reason 的 String
        for (int i = 0; i < params.length && i < args.length; i++) {
            if ("reason".equals(params[i].getName()) && args[i] instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        // ③ 回落到第一个非空 String 参数
        for (int i = 0; i < params.length && i < args.length; i++) {
            if (args[i] instanceof String s && !s.isBlank()) {
                log.warn("⭐ @LogOperation 未写 reason 表达式，已回落到第一个 String 参数：{}"
                                + "（方法 {}）—— 建议改为 reason = \"#参数名.xxx\"，"
                                + "避免以后调整参数顺序时理由张冠李戴",
                        s, sig.toShortString());
                return s;
            }
        }

        log.warn("⭐ 未能从 {} 的参数中解析出操作理由，日志理由将为空 —— "
                        + "请在注解里写 reason = \"#request.reason\"（数据库要求 reason 非空）",
                sig.toShortString());
        return null;
    }

    /**
     * 用方法参数求值 {@code #参数名.属性} 形式的表达式。
     *
     * <p><b>⭐⭐ 为什么用"参数名 + getter 反射"而不是 Spring SpEL（本项目的实际取舍）</b>：
     * SpEL 的 {@code StandardEvaluationContext} / {@code SpelExpressionParser}
     * 需要 {@code spring-expression} 依赖。本项目实测该依赖<b>已在依赖树中（compile 作用域）、
     * jar 完好、javac 单独带该 jar 能正常编译</b>，
     * 但 Maven 构建时 javac 对<b>该文件里任何外部 jar 的符号</b>都报"找不到符号"
     * （换成 {@code spring-context} 的 {@code ApplicationContext} 同样失败，
     * 说明不是依赖本身的问题）。<b>这是构建环境问题，不是代码问题。</b>
     *
     * <p>而 SpEL 在这里只需要两个能力：<b>按参数名取参数</b> + <b>调一个 getter</b>。
     * 手写下面这几十行即可满足，且<b>不引入任何新的编译期依赖</b> ——
     * 对一个"必须能编译通过"的环境来说，这是更稳妥的选择。
     *
     * <p>表达式语法：{@code #参数名} 或 {@code #参数名.属性}（属性对应 {@code getXxx()}）。
     * 例：{@code "#request.reason"} → 取名为 {@code request} 的参数，再调 {@code getReason()}。
     */
    private String readExpressionValue(Object[] args, Parameter[] params, String expression) {
        String expr = expression.trim();
        if (!expr.startsWith("#")) {
            log.warn("⭐ reason 表达式应以 # 开头（如 \"#request.reason\"），实际：{}", expression);
            return null;
        }

        String[] parts = expr.substring(1).split("\\.");
        if (parts.length == 0 || parts[0].isBlank()) {
            return null;
        }

        // ---- 取参数（依赖编译期保留参数名）----
        Object current = null;
        for (int i = 0; i < params.length && i < args.length; i++) {
            if (parts[0].equals(params[i].getName())) {
                current = args[i];
                break;
            }
        }
        if (current == null) {
            log.warn("⭐ reason 表达式引用的参数不存在：{}（该方法的参数名为 {}）",
                    parts[0], java.util.Arrays.stream(params).map(Parameter::getName).toList());
            return null;
        }

        // ---- 逐级取属性 ----
        for (int i = 1; i < parts.length; i++) {
            current = invokeGetter(current, parts[i]);
            if (current == null) {
                return null;
            }
        }
        return String.valueOf(current);
    }

    /**
     * 调用 {@code getXxx()} 取属性。
     *
     * <p><b>⭐ 只支持 getter、不直读字段</b>：强制走 getter 能让"日志里记到的值"
     * 与业务代码看到的一致 —— 若某个 getter 做了脱敏，
     * <b>日志里也是脱敏后的值，这正是我们想要的：日志不该绕过 DTO 的脱敏逻辑。</b>
     */
    private Object invokeGetter(Object target, String property) {
        if (target == null || property.isBlank()) {
            return null;
        }
        String getter = "get" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
        try {
            return target.getClass().getMethod(getter).invoke(target);
        } catch (NoSuchMethodException e) {
            log.warn("⭐ {} 上没有 {}() 方法，无法从日志表达式中取值",
                    target.getClass().getSimpleName(), getter);
            return null;
        } catch (Exception e) {
            log.warn("⭐ 调用 {}() 失败：{}", getter, e.getMessage());
            return null;
        }
    }

    /**
     * 把返回值转成 {@code after_snapshot}。
     *
     * <p><b>⭐ 为什么 Controller 返回 {@code Result<T>} 也能取到快照</b>：
     * {@code Result} 自身实现了 {@link Snapshotable} 并<b>委托给负载</b>，
     * 因此 {@code Result.success(某个快照对象)} 会自动把负载的快照带出来。
     * 没有这层委托，切面拿到的只是外层包装，{@code instanceof} 判断会失败、
     * 快照静默为 {@code null}（本项目实测踩过）。
     *
     * <p><b>⚠️ 为什么不反射序列化任意对象</b>：那会写出 Java 对象格式（不是合法 JSON），
     * 且可能<b>把敏感字段（手机号、token）写进长期保留的日志表</b>。
     * 本项目的约定是：需要记快照的方法返回一个实现了 {@link Snapshotable} 的对象，
     * <b>"写什么进日志"由业务方法显式决定</b> —— 日志是最不该出现意外内容的地方。
     */
    private String toSnapshot(Object result) {
        if (result instanceof Snapshotable s) {
            return s.toSnapshotJson();
        }
        // 未实现快照接口（如 Result<Void>）→ 不记快照。这是正常情况，不是错误。
        return null;
    }

    /**
     * 可生成日志快照的返回值。
     *
     * <p><b>实现要求</b>：只包含<b>变更的字段</b>（如 {@code {"enabled": true}}），
     * <b>绝不包含</b>内容全文、手机号、token 等 ——
     * 日志长期保留，抄了内容全文等于内容"删了还在"，与 TTL 销毁机制直接冲突。
     */
    public interface Snapshotable {

        /** 返回快照 JSON 字符串；返回 {@code null} 表示本次不记快照 */
        String toSnapshotJson();

        /**
         * 本次操作的目标 ID（可返回 {@code null}）。
         *
         * <p><b>⭐⭐ 为什么目标 ID 要由返回值提供（本项目实测踩过的坑）</b>：
         * "新增"类操作<b>没有路径变量</b> —— 被创建对象的 ID 是方法执行完才产生的，
         * 因此切面无法从参数里取到它。实测结果就是：
         * <b>日志写进去了、理由与快照都对，唯独 {@code target_id} 为 {@code null}</b>，
         * 于是"这条日志说的是哪个对象"就丢了 —— 而这种缺失不会报错，只会让审计时查不到。
         *
         * <p>返回值本来就知道自己是谁，由它给出是最可靠的来源。
         * 切面仅在<b>参数里取不到 ID 时</b>才回落到这里。
         *
         * <p>默认实现返回 {@code null}：不想参与"目标 ID 推断"的返回值不必覆写它。
         */
        default Long toTargetId() {
            return null;
        }
    }
}
