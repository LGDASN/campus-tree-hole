package com.campus.treehole.security;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;

/**
 * 当前登录用户的 ThreadLocal 容器。
 *
 * <p><b>⭐ 必须成对使用 set / clear</b>：{@link JwtAuthFilter} 在请求进入时 set，
 * 在 {@code finally} 块中 clear。若忘记 clear，Tomcat 复用线程时会把上一个请求的登录态
 * 带给下一个请求 —— 这是<b>最严重的越权漏洞</b>（A 用户看到 B 用户的数据）。
 * 因此 clear 必须写在 finally 里，保证任何异常路径都不会漏。
 */
public final class UserContext {

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    /** 设置当前登录用户（由 JwtAuthFilter 调用） */
    public static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    /** 获取当前登录用户；未登录返回 null */
    public static CurrentUser get() {
        return HOLDER.get();
    }

    /**
     * 获取当前登录用户；未登录抛 10002。
     *
     * <p>用于"业务上必然已登录"的场景（Controller 已标 {@code @RequireLogin}），
     * Service 里可直接取，省去判空。
     */
    public static CurrentUser require() {
        CurrentUser user = HOLDER.get();
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return user;
    }

    /** 获取当前用户 ID；未登录抛 10002 */
    public static Long requireUserId() {
        return require().getUserId();
    }

    /** 获取当前用户学校（内容围墙用）；未登录抛 10002 */
    public static String requireSchool() {
        return require().getSchool();
    }

    /** 是否已登录（用于"登录可选"的接口，如首页未登录浏览） */
    public static boolean isLogin() {
        return HOLDER.get() != null;
    }

    /** 当前用户 ID；未登录返回 null（用于登录可选场景） */
    public static Long getUserIdOrNull() {
        CurrentUser user = HOLDER.get();
        return user == null ? null : user.getUserId();
    }

    /**
     * 清理。{@link JwtAuthFilter} 必须在 finally 中调用。
     *
     * <p>用 remove() 而不是 set(null)：remove 能真正释放 ThreadLocalMap 中的 Entry，
     * 避免线程池场景下长期占用内存。
     */
    public static void clear() {
        HOLDER.remove();
    }
}
