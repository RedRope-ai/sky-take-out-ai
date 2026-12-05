package com.sky.agent.config;

import com.sky.agent.rag.KnowledgeBase;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
@EnableConfigurationProperties(AgentProperties.class)
public class AiClientConfig {

    public static final String ADMIN_CLIENT = "adminChatClient";

    @Bean
    public ChatModel deepseekChatModel(AgentProperties properties) {
        AgentProperties.Model cfg = properties.getDeepseek();
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(trimSlash(cfg.getBaseUrl()))
                .apiKey(blankAsMissing(cfg.getApiKey()))
                .completionsPath(cfg.getCompletionsPath())
                .embeddingsPath("/v1/embeddings")
                .restClientBuilder(timedRestClient())
                .build();
        return OpenAiChatModel.builder()
                .openAiApi(api)
                .retryTemplate(callOnce())
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(cfg.getModel())
                        .temperature(0.2)
                        .build())
                .build();
    }

    @Bean
    public EmbeddingModel zhipuEmbeddingModel(AgentProperties properties) {
        AgentProperties.Model cfg = properties.getZhipu();
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(trimSlash(cfg.getBaseUrl()))
                .apiKey(blankAsMissing(cfg.getApiKey()))
                .completionsPath("/v1/chat/completions")
                .embeddingsPath(cfg.getEmbeddingsPath())
                .restClientBuilder(timedRestClient())
                .build();
        return new OpenAiEmbeddingModel(api, MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder().model(cfg.getModel()).build(), callOnce());
    }

    @Bean
    public ChatMemory chatMemory() {
        return MessageWindowChatMemory.builder().maxMessages(20).build();
    }

    @Bean(name = ADMIN_CLIENT)
    public ChatClient adminChatClient(ChatModel deepseekChatModel,
                                      ChatMemory chatMemory,
                                      KnowledgeBase knowledgeBase,
                                      com.sky.agent.tool.admin.AdminReportTools adminReportTools,
                                      com.sky.agent.tool.admin.AdminOrderTools adminOrderTools,
                                      com.sky.agent.tool.admin.AdminExportTools adminExportTools) {
        return ChatClient.builder(deepseekChatModel)
                .defaultSystem(PromptTexts.ADMIN)
                .defaultTools(adminReportTools, adminOrderTools, adminExportTools)
                .defaultAdvisors(
                        MessageChatMemoryAdvisor.builder(chatMemory).build(),
                        QuestionAnswerAdvisor.builder(knowledgeBase)
                                .searchRequest(SearchRequest.builder()
                                        .topK(3)
                                        .similarityThreshold(0.45)
                                        .filterExpression("kb == 'admin'")
                                        .build())
                                .build())
                .build();
    }

    private static RestClient.Builder timedRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(4));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return RestClient.builder().requestFactory(factory);
    }

    private static RetryTemplate callOnce() {
        return RetryTemplate.builder().maxAttempts(1).build();
    }

    private static String trimSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String blankAsMissing(String key) {
        return key == null || key.isBlank() ? "missing" : key;
    }
}
