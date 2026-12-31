package com.cqust.campus.ai.retrieval;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 混合检索配置（campus.retrieval.*）：召回规模、RRF 常数与重排模型。 */
@Data
@ConfigurationProperties(prefix = "campus.retrieval")
public class RetrievalProperties {

    /** 单路召回条数：向量 TopN 与 BM25 TopN */
    private int recallSize = 20;

    /** RRF 平滑常数 k，score = Σ 1/(k + rank) */
    private int rrfK = 60;

    /** 融合后进入重排的最大候选数 */
    private int rerankCandidates = 20;

    /** 默认返回条数 */
    private int defaultTopK = 5;

    private Rerank rerank = new Rerank();

    @Data
    public static class Rerank {
        private boolean enabled = true;

        /** 百炼 gte-rerank 原生接口（与 Embedding 共用 DASHSCOPE_API_KEY） */
        private String baseUrl = "https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank";

        private String apiKey;

        private String model = "gte-rerank-v2";

        /** 单文档截断字符数，避免超出模型输入上限 */
        private int maxDocChars = 1000;
    }
}
