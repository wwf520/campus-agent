package com.cqust.campus.common.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Elasticsearch 客户端配置（8.x 官方 Java Client，HTTP 连接）。
 */
@Configuration
public class EsConfig {

    @Bean(destroyMethod = "close")
    public RestClientTransport esTransport(EsProperties properties, ObjectMapper objectMapper) {
        RestClient restClient = RestClient.builder(HttpHost.create(properties.getUri())).build();
        return new RestClientTransport(restClient, new JacksonJsonpMapper(objectMapper));
    }

    @Bean
    public ElasticsearchClient elasticsearchClient(RestClientTransport esTransport) {
        return new ElasticsearchClient(esTransport);
    }
}
