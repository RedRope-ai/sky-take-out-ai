package com.sky.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "agent")
public class AgentProperties {

    private String skyBaseUrl;
    private String vectorStorePath;
    private String kbDir;
    private int idempotencyMinutes = 5;
    /** 本机演示页用的登录代理。生产设为 false。 */
    private boolean devLoginEnabled = false;
    private Model deepseek = new Model();
    private Model zhipu = new Model();
    private Jwt jwt = new Jwt();

    @Data
    public static class Model {
        private String baseUrl;
        private String apiKey;
        private String model;
        private String completionsPath;
        private String embeddingsPath;
    }

    @Data
    public static class Jwt {
        private String adminSecret;
    }

    public boolean deepseekReady() {
        return deepseek != null && deepseek.getApiKey() != null && !deepseek.getApiKey().isBlank();
    }

    public boolean zhipuReady() {
        return zhipu != null && zhipu.getApiKey() != null && !zhipu.getApiKey().isBlank();
    }
}
