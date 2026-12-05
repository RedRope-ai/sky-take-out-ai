package com.sky.agent.chat;

import com.sky.agent.client.SkyClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/agent")
public class HealthController {

    private final SkyClient skyClient;

    public HealthController(SkyClient skyClient) {
        this.skyClient = skyClient;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "agent", "UP",
                "downstream", skyClient.downstreamUp() ? "UP" : "DOWN");
    }
}
