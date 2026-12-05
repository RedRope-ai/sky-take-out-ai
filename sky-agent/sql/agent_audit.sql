CREATE DATABASE IF NOT EXISTS sky_agent DEFAULT CHARACTER SET utf8mb4;

USE sky_agent;

CREATE TABLE IF NOT EXISTS agent_audit_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  trace_id VARCHAR(64) NOT NULL,
  session_id VARCHAR(128),
  role VARCHAR(16) NOT NULL,
  user_id BIGINT,
  tool_name VARCHAR(64) NOT NULL,
  request_params TEXT,
  result_summary VARCHAR(500),
  success TINYINT NOT NULL DEFAULT 1,
  latency_ms INT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_user_time (user_id, created_at),
  KEY idx_tool_time (tool_name, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_intent_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  trace_id VARCHAR(64) NOT NULL,
  session_id VARCHAR(128),
  role VARCHAR(16) NOT NULL,
  user_id BIGINT,
  message_masked VARCHAR(200),
  intent_type VARCHAR(32) NOT NULL,
  intent_name VARCHAR(64) NOT NULL,
  refused TINYINT NOT NULL DEFAULT 0,
  latency_ms INT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_user_time (user_id, created_at),
  KEY idx_intent_time (intent_type, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
