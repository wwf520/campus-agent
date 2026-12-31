package com.cqust.campus.ai;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 配置（campus.ai.*）：OpenAI 兼容接口下切换 DeepSeek / 通义千问 / Ollama。
 */
@Data
@ConfigurationProperties(prefix = "campus.ai")
public class AiProperties {

    /** deepseek | qwen | ollama */
    private String provider = "deepseek";

    private Provider deepseek = new Provider();
    private Provider qwen = new Provider();
    private Provider ollama = new Provider();
    private Embedding embedding = new Embedding();

    public String activeProviderName() {
        String name = provider == null ? "deepseek" : provider.trim().toLowerCase();
        return switch (name) {
            case "qwen", "ollama" -> name;
            default -> "deepseek";
        };
    }

    public Provider activeProvider() {
        return switch (activeProviderName()) {
            case "qwen" -> qwen;
            case "ollama" -> ollama;
            default -> deepseek;
        };
    }

    @Data
    public static class Provider {
        private String baseUrl;
        private String apiKey;
        private String chatModel;
        private Double temperature = 0.2;
    }

    @Data
    public static class Embedding {
        private String baseUrl;
        private String apiKey;
        private String model = "bge-m3";
        /** 维度须与 kb_chunk_vector.embedding 一致：text-embedding-v4 默认 1024，vision-flash 默认 768。 */
        private int dimension = 1024;
    }
}
