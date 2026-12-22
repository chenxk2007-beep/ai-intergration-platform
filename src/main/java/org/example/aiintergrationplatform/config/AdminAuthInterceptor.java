package org.example.aiintergrationplatform.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 管理员接口鉴权（静态 Token 版）：
 *   /api/v1/admin/** 的请求必须带请求头 X-Admin-Token，且等于配置的 admin.token
 *   缺失 → 401 缺少管理员凭证，请在请求头 X-Admin-Token 中携带
 *   错误 → 401 管理员凭证无效
 *
 * Token 配置：application.yaml 的 admin.token（默认 admin-dev-token，环境变量 ADMIN_TOKEN 可覆盖）
 */
@Component
public class AdminAuthInterceptor implements HandlerInterceptor {

    public static final String ADMIN_TOKEN_HEADER = "X-Admin-Token";

    private final String adminToken;

    public AdminAuthInterceptor(@Value("${admin.token:admin-dev-token}") String adminToken) {
        this.adminToken = adminToken;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true; // CORS 预检放行
        }
        String token = request.getHeader(ADMIN_TOKEN_HEADER);
        if (token == null || token.isBlank()) {
            write401(response, "缺少管理员凭证，请在请求头 X-Admin-Token 中携带");
            return false;
        }
        if (!adminToken.equals(token.trim())) {
            write401(response, "管理员凭证无效");
            return false;
        }
        return true;
    }

    private void write401(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"code\":401,\"message\":\"" + message + "\",\"data\":null}");
    }
}
