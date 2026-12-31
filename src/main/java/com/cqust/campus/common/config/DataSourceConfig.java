package com.cqust.campus.common.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 双数据源配置：
 * - MySQL（业务主库，@Primary，供 MyBatis-Plus 与事务使用）
 * - PostgreSQL（pgvector 向量库，仅供向量读写）
 * 显式声明 @Primary 防止 Spring Boot 自动配置因多数据源而回退。
 */
@Configuration
public class DataSourceConfig {

    @Bean(name = "dataSource")
    @Primary
    public HikariDataSource mysqlDataSource(Environment env) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(env.getProperty("spring.datasource.url"));
        config.setUsername(env.getProperty("spring.datasource.username"));
        config.setPassword(env.getProperty("spring.datasource.password"));
        config.setDriverClassName(env.getProperty("spring.datasource.driver-class-name",
                "com.mysql.cj.jdbc.Driver"));
        config.setPoolName("mysql-pool");
        return new HikariDataSource(config);
    }

    @Bean(name = "pgDataSource")
    public HikariDataSource pgDataSource(PgProperties properties) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:postgresql://" + properties.getHost() + ":" + properties.getPort()
                + "/" + properties.getDatabase());
        config.setUsername(properties.getUsername());
        config.setPassword(properties.getPassword());
        config.setDriverClassName("org.postgresql.Driver");
        config.setMaximumPoolSize(properties.getPoolSize());
        config.setPoolName("pg-vector-pool");
        // PG 暂不可用时不阻塞应用启动，首次向量读写时再建连
        config.setInitializationFailTimeout(-1);
        return new HikariDataSource(config);
    }

    @Bean(name = "pgJdbcTemplate")
    public JdbcTemplate pgJdbcTemplate(@Qualifier("pgDataSource") HikariDataSource pgDataSource) {
        return new JdbcTemplate(pgDataSource);
    }
}
