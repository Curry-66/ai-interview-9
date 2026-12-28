package com.interview.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录墙 + 角色拦截（基线第 3 节红线）：
 * - 除白名单（register/login）外全部需要 Bearer Token；
 * - /admin/** 需要服务端凭据中的 role=ADMIN，练习者一律 403。
 * 身份只从凭据解析，接口层一律忽略请求体里的 userId/role。
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final TokenStore tokenStore;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // EventSource（SSE）无法携带 Authorization 头，仅追问流允许 ?token= 兜底；
        // 其他接口仍只认 Authorization 头，避免把长期凭据扩散到普通请求 URL/日志。
        String token = null;
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            token = auth.substring(7).trim();
        } else if (request.getRequestURI().endsWith("/follow-up/stream")) {
            token = request.getParameter("token");
        }
        if (token == null || token.isBlank()) {
            throw BizException.unauthorized("未登录或凭据缺失");
        }
        LoginUser user = tokenStore.resolve(token);
        if (user == null) {
            throw BizException.unauthorized("凭据无效或已过期，请重新登录");
        }
        if (request.getRequestURI().startsWith("/api/v1/admin/") && !"ADMIN".equals(user.getRole())) {
            throw BizException.forbidden("需要管理员权限");
        }
        LoginContext.set(user);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        LoginContext.clear();
    }
}
