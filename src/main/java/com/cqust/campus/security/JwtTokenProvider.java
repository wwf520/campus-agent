package com.cqust.campus.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.List;

/**
 * JWT 签发与解析（报告 §2.3.2：Spring Security 6 + JWT）。
 */
@Component
public class JwtTokenProvider {

    private final JwtProperties properties;
    private final SecretKey secretKey;

    public JwtTokenProvider(JwtProperties properties) {
        this.properties = properties;
        this.secretKey = Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String createToken(LoginUser user, String jti) {
        Date now = new Date();
        Date expiration = new Date(now.getTime() + Duration.ofMinutes(properties.getExpireMinutes()).toMillis());
        return Jwts.builder()
                .id(jti)
                .issuer(properties.getIssuer())
                .subject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("realName", user.getRealName())
                .claim("roles", user.getRoles() == null ? List.of() : user.getRoles())
                .issuedAt(now)
                .expiration(expiration)
                .signWith(secretKey)
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .requireIssuer(properties.getIssuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public String extractJtiQuietly(String token) {
        try {
            return parse(token).getId();
        } catch (Exception e) {
            return null;
        }
    }

    public long getExpireSeconds() {
        return properties.getExpireMinutes() * 60L;
    }
}
