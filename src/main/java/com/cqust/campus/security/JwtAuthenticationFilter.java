package com.cqust.campus.security;

import com.cqust.campus.service.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * JWT 过滤器：解析令牌并校验 Redis 白名单，登录主体按用户从快照服务加载
 * （角色、权限、账号状态每次请求都是最新的）。
 * SSE 通道（EventSource 无法带请求头）使用一次性短期 ticket 换取认证，不再接受 URL 里的 token。
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /** 仅这些路径允许用 ticket 查询参数认证。 */
    public static final String SSE_TICKET_PATH = "/api/v1/chat/stream";
    public static final String SSE_TICKET_PREFIX = "sse:ticket:";
    /** 原子 GET+DEL：兼容 Redis 6.0（不支持 6.2 才有的 GETDEL 命令）。 */
    private static final DefaultRedisScript<String> CONSUME_TICKET_SCRIPT = new DefaultRedisScript<>(
            "local v = redis.call('GET', KEYS[1]) if v then redis.call('DEL', KEYS[1]) end return v",
            String.class);

    private final JwtTokenProvider tokenProvider;
    private final StringRedisTemplate redisTemplate;
    private final LoginUserSnapshotService snapshotService;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
                                   StringRedisTemplate redisTemplate,
                                   LoginUserSnapshotService snapshotService) {
        this.tokenProvider = tokenProvider;
        this.redisTemplate = redisTemplate;
        this.snapshotService = snapshotService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = bearerToken(request);
        String jti = null;
        if (StringUtils.hasText(token)) {
            jti = tokenProvider.extractJtiQuietly(token);
        } else if (request.getRequestURI().startsWith(SSE_TICKET_PATH)) {
            jti = consumeSseTicket(request.getParameter("ticket"));
        }
        if (jti != null) {
            authenticate(jti, request);
        }
        filterChain.doFilter(request, response);
    }

    /** 白名单校验 + 快照加载；停用/删除的账号即使令牌未过期也立即失效。 */
    private void authenticate(String jti, HttpServletRequest request) {
        try {
            String userId = redisTemplate.opsForValue().get(AuthService.TOKEN_KEY_PREFIX + jti);
            if (userId == null) {
                return;
            }
            LoginUser loginUser = snapshotService.load(Long.valueOf(userId));
            if (loginUser == null) {
                SecurityContextHolder.clearContext();
                return;
            }
            loginUser.setTokenId(jti);
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(loginUser, null, loginUser.getAuthorities());
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (Exception e) {
            SecurityContextHolder.clearContext();
        }
    }

    /** 一次性 ticket：取出即删除，60 秒内只能用一次，且只对 SSE 路径有效。 */
    private String consumeSseTicket(String ticket) {
        if (!StringUtils.hasText(ticket) || ticket.length() > 64) {
            return null;
        }
        try {
            String key = SSE_TICKET_PREFIX + ticket.trim();
            String jti = redisTemplate.execute(CONSUME_TICKET_SCRIPT, List.of(key));
            return StringUtils.hasText(jti) ? jti : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }
}
