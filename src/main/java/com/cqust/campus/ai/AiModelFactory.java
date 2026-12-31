package com.cqust.campus.ai;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.stereotype.Component;

/**
 * 模型工厂：按配置装配 LangChain4j 模型（报告 §2.3.3）。
 * 惰性构造，未配置 API Key 时不影响应用启动，调用处获得明确的配置错误。
 */
@Component
public class AiModelFactory {

    private final AiProperties properties;

    public AiModelFactory(AiProperties properties) {
        this.properties = properties;
    }

    public ChatModel chatModel() {
        AiProperties.Provider provider = properties.activeProvider();
        String prefix = "campus.ai." + properties.activeProviderName();
        requireText(provider.getBaseUrl(), prefix + ".base-url");
        requireText(provider.getApiKey(), prefix + ".api-key");
        requireText(provider.getChatModel(), prefix + ".chat-model");
        return OpenAiChatModel.builder()
                .baseUrl(provider.getBaseUrl())
                .apiKey(provider.getApiKey())
                .modelName(provider.getChatModel())
                .temperature(provider.getTemperature())
                .build();
    }

    /** SSE 流式对话模型（OpenAI 兼容流式接口，供 SseEmitter 逐字推送）。 */
    public StreamingChatModel streamingChatModel() {
        AiProperties.Provider provider = properties.activeProvider();
        String prefix = "campus.ai." + properties.activeProviderName();
        requireText(provider.getBaseUrl(), prefix + ".base-url");
        requireText(provider.getApiKey(), prefix + ".api-key");
        requireText(provider.getChatModel(), prefix + ".chat-model");
        return OpenAiStreamingChatModel.builder()
                .baseUrl(provider.getBaseUrl())
                .apiKey(provider.getApiKey())
                .modelName(provider.getChatModel())
                .temperature(provider.getTemperature())
                .build();
    }

    public EmbeddingModel embeddingModel() {
        AiProperties.Embedding embedding = properties.getEmbedding();
        if (embedding.getDimension() <= 0) {
            throw new IllegalStateException("Embedding 向量维度必须为正数，当前配置为 " + embedding.getDimension());
        }
        requireText(embedding.getBaseUrl(), "campus.ai.embedding.base-url");
        requireText(embedding.getApiKey(), "campus.ai.embedding.api-key");
        requireText(embedding.getModel(), "campus.ai.embedding.model");
        return OpenAiEmbeddingModel.builder()
                .baseUrl(embedding.getBaseUrl())
                .apiKey(embedding.getApiKey())
                .modelName(embedding.getModel())
                .dimensions(embedding.getDimension())
                .build();
    }

    public String activeProviderName() {
        return properties.activeProviderName();
    }

    public String embeddingModelName() {
        return properties.getEmbedding().getModel();
    }

    public int embeddingDimension() {
        return properties.getEmbedding().getDimension();
    }

    private static void requireText(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("AI 配置缺失：" + key + "（请在管理端「Agent 配置」中完善）");
        }
    }
}
