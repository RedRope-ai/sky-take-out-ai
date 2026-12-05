package com.sky.agent.chat;

import com.sky.agent.common.ApiResult;
import com.sky.agent.rag.KnowledgeBase;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/agent/admin")
public class AdminChatController {

    private final ChatAppService chatAppService;
    private final KnowledgeBase knowledgeBase;

    public AdminChatController(ChatAppService chatAppService, KnowledgeBase knowledgeBase) {
        this.chatAppService = chatAppService;
        this.knowledgeBase = knowledgeBase;
    }

    @PostMapping("/chat")
    public ApiResult<ChatData> chat(@Valid @RequestBody ChatRequest request,
                                    @RequestHeader(value = "X-Request-Id", required = false) String requestId) {
        return ApiResult.ok(chatAppService.chat(request, requestId));
    }

    @PostMapping("/kb/refresh")
    public ApiResult<Map<String, Integer>> refresh() {
        int chunks = knowledgeBase.refresh();
        return ApiResult.ok(Map.of("chunks", chunks));
    }
}
