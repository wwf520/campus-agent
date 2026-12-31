package com.cqust.campus;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 智办校园 · 高校学生事务智能办理平台（后端入口）。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CampusAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(CampusAgentApplication.class, args);
    }
}
