package com.sky.agent.auth;

import com.sky.agent.config.AgentProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * 与苍穹外卖 JwtUtil 使用同一套 jjwt 0.9.1 解析。
 * 现有密钥短于 32 字节，jjwt 0.12 会因弱密钥拒绝校验，因此这里保持 0.9.1。
 */
@Service
public class JwtService {

    private final AgentProperties properties;

    public JwtService(AgentProperties properties) {
        this.properties = properties;
    }

    public Long parseEmpId(String token) {
        Claims claims = parse(properties.getJwt().getAdminSecret(), token);
        Object value = claims.get("empId");
        if (value == null) {
            throw new AuthException(403, "无权限");
        }
        return Long.valueOf(value.toString());
    }

    private Claims parse(String secret, String token) {
        if (secret == null || secret.isBlank()) {
            throw new AuthException(401, "服务未配置 JWT 密钥");
        }
        if (token == null || token.isBlank()) {
            throw new AuthException(401, "未登录或令牌无效");
        }
        try {
            return Jwts.parser()
                    .setSigningKey(secret.getBytes(StandardCharsets.UTF_8))
                    .parseClaimsJws(token)
                    .getBody();
        } catch (AuthException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AuthException(401, "未登录或令牌无效");
        }
    }
}
