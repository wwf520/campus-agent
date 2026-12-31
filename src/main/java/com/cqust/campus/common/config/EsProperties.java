package com.cqust.campus.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Elasticsearch 配置（campus.es.*）。
 */
@Data
@ConfigurationProperties(prefix = "campus.es")
public class EsProperties {

    private String uri = "http://127.0.0.1:9200";
    private String chunkIndex = "campus_kb_chunk";
}
