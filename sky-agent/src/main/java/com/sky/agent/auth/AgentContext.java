package com.sky.agent.auth;

public final class AgentContext {

    private static final ThreadLocal<AgentPrincipal> HOLDER = new ThreadLocal<>();

    private AgentContext() {
    }

    public static void set(AgentPrincipal principal) {
        HOLDER.set(principal);
    }

    public static AgentPrincipal get() {
        return HOLDER.get();
    }

    public static AgentPrincipal require() {
        AgentPrincipal principal = HOLDER.get();
        if (principal == null) {
            throw new IllegalStateException("缺少登录身份");
        }
        return principal;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
