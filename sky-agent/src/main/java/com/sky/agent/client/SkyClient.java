package com.sky.agent.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.sky.agent.auth.AgentContext;
import com.sky.agent.auth.AgentPrincipal;
import com.sky.agent.config.AgentProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SkyClient {

    private final RestClient restClient;

    public SkyClient(AgentProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.restClient = RestClient.builder()
                .baseUrl(properties.getSkyBaseUrl())
                .requestFactory(factory)
                .build();
    }

    public JsonNode get(String path, Map<String, ?> query) {
        AgentPrincipal principal = AgentContext.require();
        try {
            JsonNode root = restClient.get()
                    .uri(builder -> {
                        builder.path(path);
                        if (query != null) {
                            query.forEach((key, value) -> {
                                if (value != null && !value.toString().isBlank()) {
                                    builder.queryParam(key, value);
                                }
                            });
                        }
                        return builder.build();
                    })
                    .header("token", principal.token())
                    .retrieve()
                    .onStatus(status -> status.value() == 401, (req, res) -> {
                        throw new SkyCallException("登录状态失效");
                    })
                    .onStatus(status -> status.value() == 403, (req, res) -> {
                        throw new SkyCallException("无权限");
                    })
                    .onStatus(status -> status.is5xxServerError(), (req, res) -> {
                        throw new SkyCallException("业务系统暂时不可用");
                    })
                    .body(JsonNode.class);
            if (root == null) {
                throw new SkyCallException("业务系统暂时不可用");
            }
            if (root.path("code").asInt(0) != 1) {
                String msg = root.path("msg").asText("业务系统返回失败");
                throw new SkyCallException(msg);
            }
            return root.get("data");
        } catch (SkyCallException ex) {
            throw ex;
        } catch (ResourceAccessException ex) {
            throw new SkyCallException("业务系统暂时不可用");
        }
    }

    public byte[] download(String path, Map<String, ?> query) {
        AgentPrincipal principal = AgentContext.require();
        try {
            return restClient.get()
                    .uri(builder -> {
                        builder.path(path);
                        if (query != null) {
                            query.forEach((key, value) -> {
                                if (value != null && !value.toString().isBlank()) {
                                    builder.queryParam(key, value);
                                }
                            });
                        }
                        return builder.build();
                    })
                    .header("token", principal.token())
                    .exchange((request, response) -> {
                        byte[] body = response.getBody().readAllBytes();
                        int status = response.getStatusCode().value();
                        if (status == 401) {
                            throw new SkyCallException("登录状态失效");
                        }
                        if (status == 403) {
                            throw new SkyCallException("无权限");
                        }
                        if (status >= 400) {
                            throw new SkyCallException(errorMessage(body));
                        }
                        return body;
                    });
        } catch (SkyCallException ex) {
            throw ex;
        } catch (ResourceAccessException ex) {
            throw new SkyCallException("业务系统暂时不可用");
        } catch (RuntimeException ex) {
            if (ex.getCause() instanceof SkyCallException sky) {
                throw sky;
            }
            throw new SkyCallException("业务系统暂时不可用");
        }
    }

    private static String errorMessage(byte[] body) {
        String text = new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("\"msg\"\\s*:\\s*\"([^\"]*)\"").matcher(text);
        if (matcher.find() && !matcher.group(1).isBlank()) {
            return matcher.group(1);
        }
        return "业务系统暂时不可用";
    }

    public boolean downstreamUp() {
        try {
            restClient.get().uri("/user/shop/status").retrieve().toBodilessEntity();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
