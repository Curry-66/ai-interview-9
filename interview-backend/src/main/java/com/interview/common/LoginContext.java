package com.interview.common;

/** 请求线程内的登录上下文（拦截器写入，业务代码只读） */
public final class LoginContext {
    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    private LoginContext() {}

    public static void set(LoginUser user) { HOLDER.set(user); }

    /** 必然非 null——拦截器已保证除白名单外全部登录才放行 */
    public static LoginUser get() { return HOLDER.get(); }

    public static Long userId() { return HOLDER.get().getUserId(); }

    public static void clear() { HOLDER.remove(); }
}
