package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.dto.LoginRequest;
import com.cqust.campus.domain.vo.LoginResponse;
import com.cqust.campus.domain.vo.UserInfoVO;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.security.JwtTokenProvider;
import com.cqust.campus.security.LoginUser;
import com.cqust.campus.security.LoginUserSnapshotService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 认证服务：登录签发 JWT 并写入 Redis 白名单，登出删除；
 * 修改密码后吊销该用户的其他令牌；SSE 通道签发一次性 ticket。
 */
@Service
public class AuthService {

    /** 登录令牌白名单：jti → userId。 */
    public static final String TOKEN_KEY_PREFIX = "login:token:";
    /** 每个用户名下的令牌 jti 集合，用于改密/停用时批量吊销。 */
    public static final String USER_TOKENS_KEY_PREFIX = "login:user-tokens:";
    /** SSE 一次性 ticket：ticket → jti。 */
    public static final String SSE_TICKET_PREFIX = "sse:ticket:";
    private static final Duration SSE_TICKET_TTL = Duration.ofSeconds(60);
    private static final Pattern STRONG_PASSWORD = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{8,32}$");

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final StringRedisTemplate redisTemplate;
    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final LoginUserSnapshotService snapshotService;

    public AuthService(AuthenticationManager authenticationManager,
                       JwtTokenProvider tokenProvider,
                       StringRedisTemplate redisTemplate,
                       SysUserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       LoginUserSnapshotService snapshotService) {
        this.authenticationManager = authenticationManager;
        this.tokenProvider = tokenProvider;
        this.redisTemplate = redisTemplate;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.snapshotService = snapshotService;
    }

    public LoginResponse login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword()));
        LoginUser user = (LoginUser) authentication.getPrincipal();

        String jti = UUID.randomUUID().toString().replace("-", "");
        String token = tokenProvider.createToken(user, jti);
        long expireSeconds = tokenProvider.getExpireSeconds();
        redisTemplate.opsForValue().set(TOKEN_KEY_PREFIX + jti, String.valueOf(user.getId()),
                Duration.ofSeconds(expireSeconds));
        // 记录用户名下令牌，便于改密/停用时批量吊销
        String userTokensKey = USER_TOKENS_KEY_PREFIX + user.getId();
        redisTemplate.opsForSet().add(userTokensKey, jti);
        redisTemplate.expire(userTokensKey, Duration.ofSeconds(expireSeconds));
        snapshotService.evict(user.getId());
        userMapper.updateLastLogin(user.getId());

        return new LoginResponse(token, "Bearer", expireSeconds, UserInfoVO.from(user));
    }

    public void logout(String token) {
        String jti = tokenProvider.extractJtiQuietly(token);
        if (jti != null) {
            revoke(jti);
        }
    }

    /**
     * 修改密码：校验旧密码与强度，更新后吊销该用户除当前令牌外的全部令牌；返回吊销数量。
     */
    public int changePassword(LoginUser current, String oldPassword, String newPassword) {
        if (oldPassword == null || oldPassword.isBlank() || newPassword == null || newPassword.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请填写原密码与新密码");
        }
        if (!STRONG_PASSWORD.matcher(newPassword).matches()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "新密码需 8-32 位且同时包含字母和数字");
        }
        var user = userMapper.selectById(current.getId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED, "原密码不正确");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "新密码不能与原密码相同");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);
        snapshotService.invalidateAll();
        return revokeOtherTokens(current.getId(), current.getTokenId());
    }

    /**
     * 吊销某用户全部令牌（保留 jti 为 keep 的那个）；返回吊销数量。
     */
    public int revokeOtherTokens(Long userId, String keepJti) {
        String userTokensKey = USER_TOKENS_KEY_PREFIX + userId;
        int revoked = 0;
        for (String jti : redisTemplate.opsForSet().members(userTokensKey)) {
            if (jti != null && !jti.equals(keepJti)) {
                revoke(jti);
                revoked++;
            }
        }
        return revoked;
    }

    /** 为 SSE 流式接口签发一次性 ticket（60 秒有效，用后即焚）。 */
    public String issueSseTicket(LoginUser current) {
        if (current.getTokenId() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        String ticket = UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue().set(SSE_TICKET_PREFIX + ticket, current.getTokenId(), SSE_TICKET_TTL);
        return ticket;
    }

    private void revoke(String jti) {
        String userId = redisTemplate.opsForValue().get(TOKEN_KEY_PREFIX + jti);
        redisTemplate.delete(TOKEN_KEY_PREFIX + jti);
        if (userId != null) {
            redisTemplate.opsForSet().remove(USER_TOKENS_KEY_PREFIX + userId, jti);
        }
    }
}
