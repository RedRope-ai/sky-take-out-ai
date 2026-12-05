package com.sky.agent.audit;

import com.sky.agent.common.TextMask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final JdbcTemplate jdbcTemplate;

    public AuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void save(String traceId, String sessionId, String role, Long userId, String toolName,
                     String params, String result, boolean success, int latencyMs) {
        try {
            jdbcTemplate.update("""
                    insert into agent_audit_log
                    (trace_id, session_id, role, user_id, tool_name, request_params, result_summary, success, latency_ms)
                    values (?,?,?,?,?,?,?,?,?)
                    """,
                    traceId == null ? "-" : traceId,
                    sessionId,
                    role == null ? "-" : role,
                    userId,
                    toolName,
                    TextMask.cut(params, 2000),
                    TextMask.cut(result, 500),
                    success ? 1 : 0,
                    latencyMs);
        } catch (Exception ex) {
            log.warn("审计写入失败，不影响主流程：{}", ex.getMessage());
        }
    }

    public void saveIntent(String traceId, String sessionId, String role, Long userId, String message,
                           String intentType, String intentName, boolean refused, int latencyMs) {
        try {
            jdbcTemplate.update("""
                    insert into agent_intent_log
                    (trace_id, session_id, role, user_id, message_masked, intent_type, intent_name, refused, latency_ms)
                    values (?,?,?,?,?,?,?,?,?)
                    """,
                    traceId == null ? "-" : traceId,
                    sessionId,
                    role == null ? "-" : role,
                    userId,
                    TextMask.cut(message, 200),
                    intentType,
                    intentName,
                    refused ? 1 : 0,
                    latencyMs);
        } catch (Exception ex) {
            log.warn("意图审计写入失败，不影响主流程：{}", ex.getMessage());
        }
    }
}
