package com.sky.agent.auth;

import com.sky.agent.common.TraceFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.UUID;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtService jwtService;

    public AuthInterceptor(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String traceId = MDC.get(TraceFilter.TRACE_ID);
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
            MDC.put(TraceFilter.TRACE_ID, traceId);
        }
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        try {
            if (uri.startsWith("/agent/admin/")) {
                String token = request.getHeader("token");
                Long empId = jwtService.parseEmpId(token);
                AgentContext.set(new AgentPrincipal(AgentPrincipal.ADMIN, empId, token, null, traceId));
                return true;
            }
            return true;
        } catch (AuthException ex) {
            response.setStatus(ex.getStatus());
            response.setCharacterEncoding("UTF-8");
            response.setContentType("application/json;charset=UTF-8");
            try {
                String body = "{\"code\":0,\"msg\":\"" + ex.getMessage() + "\"}";
                response.getWriter().write(body);
            } catch (Exception ignored) {
                // 响应已提交时忽略
            }
            return false;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AgentContext.clear();
    }
}
