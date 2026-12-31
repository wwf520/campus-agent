package com.cqust.campus.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 登录响应：令牌与用户信息。
 */
@Data
@AllArgsConstructor
public class LoginResponse {

    private String token;
    private String tokenType;
    private long expiresIn;
    private UserInfoVO user;
}
