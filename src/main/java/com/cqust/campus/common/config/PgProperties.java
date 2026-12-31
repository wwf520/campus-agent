package com.cqust.campus.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * PostgreSQL/pgvector 连接配置（campus.pg.*）。
 */
@Data
@ConfigurationProperties(prefix = "campus.pg")
public class PgProperties {

    private String host = "localhost";
    private int port = 5432;
    private String database = "campus_agent";
    private String username = "postgres";
    private String password = "123456";
    private int poolSize = 5;
}
