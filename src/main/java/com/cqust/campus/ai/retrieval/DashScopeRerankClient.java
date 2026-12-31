package com.cqust.campus.ai.retrieval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 百炼 gte-rerank-v2 重排（报告 §2.3.3 重排模型）。
 * 未配置 Key 或接口失败时返回空列表，检索链路自动回退 RRF 顺序，不阻断主流程。
 */
@Component
public class DashScopeRerankClient implements RerankClient {

    private static final Logger log = LoggerFactory.getLogger(DashScopeRerankClient.class);

    private final RetrievalProperties properties;
    private final RestClient restClient;

    public DashScopeRerankClient(RetrievalProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        this.restClient = builder.build();
    }

    @Override
    public List<RerankResult> rerank(String query, List<String> documents, int topN) {
        RetrievalProperties.Rerank rerank = properties.getRerank();
        if (!rerank.isEnabled() || documents.isEmpty()) {
            return List.of();
        }
        if (rerank.getApiKey() == null || rerank.getApiKey().isBlank()) {
            log.warn("重排未配置 api-key（可在管理端「Agent 配置」或环境变量 DASHSCOPE_API_KEY 中配置），本次跳过重排");
            return List.of();
        }
        try {
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("return_documents", false);
            parameters.put("top_n", Math.min(Math.max(topN, 1), documents.size()));
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", rerank.getModel());
            body.put("input", Map.of("query", query, "documents", documents));
            body.put("parameters", parameters);
            RerankResponse response = restClient.post()
                    .uri(rerank.getBaseUrl())
                    .header("Authorization", "Bearer " + rerank.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(RerankResponse.class);
            if (response == null || response.output() == null || response.output().results() == null) {
                return List.of();
            }
            List<RerankResult> results = new ArrayList<>(response.output().results().size());
            for (RerankResponse.Item item : response.output().results()) {
                double score = item.relevanceScore() == null ? 0.0 : item.relevanceScore();
                results.add(new RerankResult(item.index(), score));
            }
            results.sort((a, b) -> Double.compare(b.score(), a.score()));
            return results;
        } catch (Exception e) {
            log.warn("重排服务调用失败，回退 RRF 顺序: {}", e.getMessage());
            return List.of();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RerankResponse(Output output) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record Output(List<Item> results) {
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        record Item(int index, @JsonProperty("relevance_score") Double relevanceScore) {
        }
    }
}
