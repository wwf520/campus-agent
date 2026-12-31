package com.cqust.campus.security;

import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * JWT 签发/解析单元测试（不依赖 Spring 容器）。
 */
class JwtTokenProviderTest {

    private JwtTokenProvider provider() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret("campus-agent-dev-secret-please-change-0123456789abcdef");
        properties.setIssuer("campus-agent");
        properties.setExpireMinutes(60);
        return new JwtTokenProvider(properties);
    }

    @Test
    void createAndParseToken() {
        JwtTokenProvider tokenProvider = provider();
        LoginUser user = LoginUser.builder()
                .id(1L)
                .username("ADMIN001")
                .realName("系统管理员")
                .roles(List.of("ADMIN"))
                .status(1)
                .build();

        String token = tokenProvider.createToken(user, "jti-test-1");
        assertNotNull(token);

        Claims claims = tokenProvider.parse(token);
        assertEquals("1", claims.getSubject());
        assertEquals("jti-test-1", claims.getId());
        assertEquals("ADMIN001", claims.get("username", String.class));
        assertEquals(3600L, tokenProvider.getExpireSeconds());
    }
}
