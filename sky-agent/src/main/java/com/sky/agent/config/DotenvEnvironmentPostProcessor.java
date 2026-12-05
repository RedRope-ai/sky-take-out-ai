package com.sky.agent.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从工作目录的 .env 补齐尚未设置的环境变量。已有环境变量优先，文件内容不会写回系统。
 */
public class DotenvEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getPropertySources().contains("skyAgentDotenv")) {
            return;
        }
        Path path = Path.of(System.getProperty("user.dir", "."), ".env");
        if (!Files.isRegularFile(path)) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("读取 .env 失败: " + path, ex);
        }
        Map<String, Object> values = new LinkedHashMap<>();
        parseLines(lines).forEach((key, value) -> {
            String existing = System.getenv(key);
            if (existing != null && !existing.isBlank()) {
                return;
            }
            values.put(key, value);
        });
        if (!values.isEmpty()) {
            environment.getPropertySources().addLast(new MapPropertySource("skyAgentDotenv", values));
        }
    }

    public static Map<String, String> parseLines(List<String> lines) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String raw : lines) {
            String text = raw.trim();
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1).trim();
            }
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            if (text.startsWith("export ")) {
                text = text.substring(7).trim();
            }
            int pos = text.indexOf('=');
            if (pos < 1) {
                continue;
            }
            String key = text.substring(0, pos).trim();
            String value = text.substring(pos + 1).trim();
            if (!key.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                continue;
            }
            if (value.length() >= 2
                    && ((value.startsWith("\"") && value.endsWith("\""))
                    || (value.startsWith("'") && value.endsWith("'")))) {
                value = value.substring(1, value.length() - 1);
            }
            values.put(key, value);
        }
        return values;
    }
}
