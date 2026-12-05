package com.sky.agent.audit;

import com.sky.agent.auth.AgentContext;
import com.sky.agent.auth.AgentPrincipal;
import com.sky.agent.tool.ToolResults;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Aspect
@Component
public class ToolAuditAspect {

    private final AuditService auditService;

    public ToolAuditAspect(AuditService auditService) {
        this.auditService = auditService;
    }

    @Around("@annotation(tool)")
    public Object around(ProceedingJoinPoint joinPoint, Tool tool) throws Throwable {
        long start = System.currentTimeMillis();
        AgentPrincipal principal = AgentContext.get();
        boolean success = true;
        Object result = null;
        try {
            result = joinPoint.proceed();
            success = !ToolResults.isFailure(result);
            return result;
        } catch (Throwable ex) {
            success = false;
            result = ex.getMessage();
            throw ex;
        } finally {
            String name = tool.name() == null || tool.name().isBlank() ? joinPoint.getSignature().getName() : tool.name();
            auditService.save(
                    principal == null ? null : principal.traceId(),
                    principal == null ? null : principal.sessionId(),
                    principal == null ? null : principal.role(),
                    principal == null ? null : principal.userId(),
                    name,
                    Arrays.toString(joinPoint.getArgs()),
                    String.valueOf(result),
                    success,
                    (int) (System.currentTimeMillis() - start));
        }
    }
}
