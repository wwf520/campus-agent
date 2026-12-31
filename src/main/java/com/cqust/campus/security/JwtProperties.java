package com.cqust.campus.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT 配置（campus.jwt.*）。
 */
@Data
@ConfigurationProperties(prefix = "campus.jwt")
public class JwtProperties {

    /** HMAC 密钥，长度不少于 32 字节。 */
    private String secret;

    private String issuer = "campus-agent";

    private int expireMinutes = 120;
}
