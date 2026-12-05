package com.sky.agent.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sky.agent.common.ApiResult;
import com.sky.agent.config.AgentProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本机演示页用的登录代理。只转发苍穹外卖已有的登录接口，不签发新的令牌。
 */
@RestController
@RequestMapping("/agent/dev")
@ConditionalOnProperty(prefix = "agent", name = "dev-login-enabled", havingValue = "true", matchIfMissing = false)
public class DevLoginController {

    private final RestClient sky;

    public DevLoginController(AgentProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.sky = RestClient.builder()
                .baseUrl(properties.getSkyBaseUrl())
                .requestFactory(factory)
                .build();
    }

    @PostMapping("/admin-token")
    public ApiResult<Map<String, Object>> adminToken(@RequestBody Map<String, String> request) {
        String username = request == null ? "" : request.getOrDefault("username", "").trim();
        String password = request == null ? "" : request.getOrDefault("password", "");
        if (username.isEmpty() || password.isEmpty()) {
            throw new IllegalArgumentException("请填写账号和密码");
        }
        JsonNode data = call("/admin/employee/login", Map.of("username", username, "password", password));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", data.path("token").asText(""));
        body.put("userId", data.path("id").asLong());
        body.put("name", data.path("name").asText(username));
        body.put("header", "token");
        return ApiResult.ok(body);
    }

    private JsonNode call(String path, Object body) {
        try {
            RestClient.RequestBodySpec spec = sky.post().uri(path);
            if (body != null) {
                spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
            }
            JsonNode root = spec.retrieve().body(JsonNode.class);
            if (root == null || root.path("code").asInt(0) != 1 || root.get("data") == null) {
                String msg = root == null ? "登录失败" : root.path("msg").asText("登录失败");
                throw new IllegalArgumentException(msg);
            }
            return root.get("data");
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            throw new IllegalArgumentException("苍穹外卖登录失败（HTTP " + ex.getStatusCode().value() + "）");
        } catch (ResourceAccessException ex) {
            throw new IllegalArgumentException("苍穹外卖暂时连不上，请确认 8080 已启动");
        }
    }
}
