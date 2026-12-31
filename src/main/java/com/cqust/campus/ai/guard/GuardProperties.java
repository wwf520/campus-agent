package com.cqust.campus.ai.guard;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 拒答阈值配置（campus.guard.*，P2-08）。 */
@Data
@ConfigurationProperties(prefix = "campus.guard")
public class GuardProperties {

    private boolean enabled = true;

    /** 重排可用时的最低 top1 相关性分数 */
    private double minRerankScore = 0.05;

    /** 无重排时的最低向量相似度 */
    private double minVectorScore = 0.35;

    /** 无重排时的最低 BM25 分数 */
    private double minBm25Score = 3.0;
}
