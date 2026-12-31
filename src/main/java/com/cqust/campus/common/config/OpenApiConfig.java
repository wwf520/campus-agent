package com.cqust.campus.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * springdoc-openapi 配置：Swagger UI 与 Bearer 鉴权。
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI campusOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("智办校园 API")
                        .version("v1")
                        .description("高校学生事务智能办理平台 · 报告冻结版技术栈"))
                .components(new Components().addSecuritySchemes("bearerAuth",
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
