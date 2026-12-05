package com.sky.agent.chat;

import com.sky.agent.audit.AuditService;
import com.sky.agent.auth.AgentContext;
import com.sky.agent.auth.AgentPrincipal;
import com.sky.agent.config.AgentProperties;
import com.sky.agent.config.AiClientConfig;
import com.sky.agent.client.SkyCallException;
import com.sky.agent.export.AdminExportService;
import com.sky.agent.export.ExportCapture;
import com.sky.agent.export.ExportFileStore;
import com.sky.agent.export.ExportIntent;
import com.sky.agent.idem.IdempotencyStore;
import com.sky.agent.intent.IntentService;
import com.sky.agent.rag.KnowledgeBase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ChatAppService {

    private static final Logger log = LoggerFactory.getLogger(ChatAppService.class);

    private final AgentProperties properties;
    private final ChatClient adminChatClient;
    private final IntentService intentService;
    private final KnowledgeBase knowledgeBase;
    private final IdempotencyStore idempotencyStore;
    private final AdminExportService adminExportService;
    private final ExportFileStore exportFileStore;
    private final AuditService auditService;
    private final ConcurrentHashMap<String, Boolean> pendingExport = new ConcurrentHashMap<>();

    public ChatAppService(AgentProperties properties,
                          @Qualifier(AiClientConfig.ADMIN_CLIENT) ChatClient adminChatClient,
                          IntentService intentService,
                          KnowledgeBase knowledgeBase,
                          IdempotencyStore idempotencyStore,
                          AdminExportService adminExportService,
                          ExportFileStore exportFileStore,
                          AuditService auditService) {
        this.properties = properties;
        this.adminChatClient = adminChatClient;
        this.intentService = intentService;
        this.knowledgeBase = knowledgeBase;
        this.idempotencyStore = idempotencyStore;
        this.adminExportService = adminExportService;
        this.exportFileStore = exportFileStore;
        this.auditService = auditService;
    }

    public ChatData chat(ChatRequest request, String requestId) {
        AgentPrincipal principal = AgentContext.require();
        String sessionId = request.sessionId() == null || request.sessionId().isBlank()
                ? UUID.randomUUID().toString() : request.sessionId();
        AgentContext.set(principal.withSession(sessionId));
        principal = AgentContext.require();

        try (IdempotencyStore.LockHandle handle = idempotencyStore.lock(principal.role(), principal.userId(), requestId)) {
            synchronized (handle.mutex()) {
                var cached = idempotencyStore.get(principal.role(), principal.userId(), requestId);
                if (cached.isPresent()) {
                    return cached.get();
                }
                return answer(request, requestId, principal, sessionId);
            }
        }
    }

    private ChatData answer(ChatRequest request, String requestId, AgentPrincipal principal, String sessionId) {
        long started = System.currentTimeMillis();
        IntentService.Decision intent = intentService.recognize(request.message());
        String pendingKey = principal.role() + ":" + principal.userId() + ":" + sessionId;
        ExportIntent.Decision decision = ExportIntent.parse(request.message(), LocalDate.now());
        if (decision.kind() == ExportIntent.Kind.NONE && pendingExport.containsKey(pendingKey)) {
            decision = ExportIntent.parseFollowUp(request.message(), LocalDate.now());
        }
        if (decision.kind() == ExportIntent.Kind.ASK) {
            pendingExport.put(pendingKey, Boolean.TRUE);
            return finish(principal, requestId, new ChatData(decision.message(), sessionId, principal.traceId(), List.of()),
                    request.message(), intent, started);
        }
        pendingExport.remove(pendingKey);
        if (decision.kind() == ExportIntent.Kind.READY) {
            return finish(principal, requestId, exportNow(principal, sessionId, decision),
                    request.message(), intent, started);
        }
        if (!properties.deepseekReady()) {
            throw new IllegalArgumentException("未配置 DEEPSEEK_API_KEY");
        }

        ExportCapture.clear();
        String conversationId = principal.role() + ":" + principal.userId() + ":" + sessionId;
        String answer;
        try {
            answer = adminChatClient.prompt()
                    .user(buildUserPrompt(request.message(), intent))
                    .advisors(advisor -> advisor.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .call()
                    .content();
        } catch (Exception ex) {
            Throwable root = ex;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            log.warn("模型调用失败 intent={} type={} cause={}", intent.kind(),
                    ex.getClass().getSimpleName(), root.getClass().getSimpleName());
            answer = intent.kind() == IntentService.Kind.SUPPORTED
                    ? "这次没能完成回答，请稍后重试。"
                    : fallbackWhenModelDown(intent.kind());
        }
        if (answer == null || answer.isBlank()) {
            answer = "我暂时没有查到结果，请换个说法再试一次。";
        }
        answer = AnswerText.clean(answer);
        ExportFileStore.Ticket ticket = ExportCapture.take();
        List<ChatAction> actions = List.of();
        if (ticket != null) {
            actions = List.of(exportFileStore.action(ticket));
            if (!answer.contains(ticket.fileName())) {
                answer = answer + "\n报表已生成，可以下载 " + ticket.fileName();
            }
        }
        List<String> sources = List.of();
        try {
            sources = knowledgeBase.sources("admin", request.message());
        } catch (Exception ex) {
            log.warn("检索来源失败：{}", ex.getClass().getSimpleName());
        }
        return finish(principal, requestId, new ChatData(answer, sessionId, principal.traceId(), sources, actions),
                request.message(), intent, started);
    }

    private String buildUserPrompt(String message, IntentService.Decision intent) {
        String date = "当前日期：" + LocalDate.now() + "。回答中的日期必须使用这一天，禁止改成其他月份。";
        return switch (intent.kind()) {
            case SUPPORTED -> date + "\n已识别意图：" + intent.name()
                    + "。这是查询，不是接单、拒单或派送操作。信息已经足够，直接调用工具并给出数字，禁止反问要不要查、需要看看吗、要我现在查一下吗。\n"
                    + toolHint(intent.name()) + "\n用户问题：" + message;
            case UNSUPPORTED -> date + "\n已识别意图：unsupported（业务相关但助手操作不了的事）。规则层已判定这个操作做不到，不要调用任何工具。请委婉说明这个操作需要用户到页面上完成，同时引导用户问你能帮的事。\n用户原话：" + message;
            case OFF_TOPIC -> date + "\n已识别意图：off_topic（与外卖经营无关的问题）。不要调用任何工具。请礼貌说明这个不在你的服务范围内，然后引导回业务。\n用户原话：" + message;
        };
    }

    /** 非查询问题不依赖模型数字。模型暂时连不上时仍给出引导，避免只剩一句重试。 */
    private static String fallbackWhenModelDown(IntentService.Kind kind) {
        if (kind == IntentService.Kind.UNSUPPORTED) {
            return "这个操作我这边做不了，需要你在页面上自己完成。我可以帮你查营业额、订单和待接单数量，也可以导出报表。";
        }
        return "这个问题不在我的服务范围内。你可以问我今天的营业额、订单情况，或者让我导出报表。";
    }

    private static String toolHint(String name) {
        return switch (name) {
            case "查询待接单数量" -> "调用 getOrderOverview，只回答 waitingOrders，称为待接单。不要用 getBusinessData 的有效订单或完成率。";
            case "查询待派送数量" -> "调用 getOrderOverview，只回答 deliveredOrders。";
            case "查询有效订单", "查询经营数据", "查询营业额" -> "调用 getBusinessData。订单总数和有效订单用 validOrderCount，完成率用 orderCompletionRate，营业额用 turnover。不要把这些数字说成待接单。";
            case "确认上一问并直接查询" -> "用户是在确认上一问。若上一问是待接单、未接的单或接单数量，调用 getOrderOverview 并只回答 waitingOrders；若上一问是有效订单、完成率或营业额，调用 getBusinessData。不要再确认。";
            default -> "按意图选择工具。待接单用 getOrderOverview.waitingOrders；有效订单和完成率用 getBusinessData。";
        };
    }

    private ChatData exportNow(AgentPrincipal principal, String sessionId, ExportIntent.Decision decision) {
        try {
            ExportFileStore.Ticket ticket = adminExportService.export(decision.begin(), decision.end());
            String answer = "已生成 " + decision.begin() + " 至 " + decision.end() + " 的运营数据报表。";
            return new ChatData(answer, sessionId, principal.traceId(), List.of(), List.of(exportFileStore.action(ticket)));
        } catch (SkyCallException ex) {
            return new ChatData(ex.getMessage(), sessionId, principal.traceId(), List.of());
        }
    }

    private ChatData finish(AgentPrincipal principal, String requestId, ChatData data,
                            String message, IntentService.Decision intent, long started) {
        auditService.saveIntent(
                principal.traceId(),
                principal.sessionId(),
                principal.role(),
                principal.userId(),
                message,
                intent.kind().name(),
                intent.name(),
                intent.refused(),
                (int) (System.currentTimeMillis() - started));
        idempotencyStore.put(principal.role(), principal.userId(), requestId, data);
        return data;
    }
}
