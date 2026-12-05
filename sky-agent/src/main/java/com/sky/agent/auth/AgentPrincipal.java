package com.sky.agent.auth;

public record AgentPrincipal(String role, Long userId, String token, String sessionId, String traceId) {

    public static final String ADMIN = "ADMIN";

    public AgentPrincipal withSession(String sessionId) {
        return new AgentPrincipal(role, userId, token, sessionId, traceId);
    }
}
