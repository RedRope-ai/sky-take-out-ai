package com.sky.agent.chat;

import java.util.List;

public record ChatData(String answer, String sessionId, String traceId, List<String> sources, List<ChatAction> actions) {

    public ChatData(String answer, String sessionId, String traceId, List<String> sources) {
        this(answer, sessionId, traceId, sources, List.of());
    }
}
