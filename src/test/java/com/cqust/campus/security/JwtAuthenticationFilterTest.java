package com.cqust.campus.security;

import com.cqust.campus.service.AuthService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A3/A8：JWT 过滤器按快照加载主体（停用立即失效），SSE 仅接受一次性 ticket，不再接受 URL token。
 */
@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock
    private JwtTokenProvider tokenProvider;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private LoginUserSnapshotService snapshotService;

    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        filter = new JwtAuthenticationFilter(tokenProvider, redisTemplate, snapshotService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private LoginUser activeUser(long id) {
        return LoginUser.builder()
                .id(id).username("ADMIN001").realName("管理员").status(1)
                .roles(List.of("ADMIN")).permCodes(List.of("system:user"))
                .build();
    }

    @Test
    void disabledUserTokenIsRejectedEvenIfWhitelisted() throws Exception {
        when(tokenProvider.extractJtiQuietly("valid-jwt")).thenReturn("jti-1");
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(AuthService.TOKEN_KEY_PREFIX + "jti-1")).thenReturn("7");
        when(snapshotService.load(7L)).thenReturn(null);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.addHeader("Authorization", "Bearer valid-jwt");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void activeUserTokenIsAuthenticated() throws Exception {
        when(tokenProvider.extractJtiQuietly("valid-jwt")).thenReturn("jti-1");
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(AuthService.TOKEN_KEY_PREFIX + "jti-1")).thenReturn("7");
        when(snapshotService.load(7L)).thenReturn(activeUser(7));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.addHeader("Authorization", "Bearer valid-jwt");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        LoginUser principal = (LoginUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertEquals(7L, principal.getId());
        assertEquals("jti-1", principal.getTokenId());
    }

    @Test
    void sseAcceptsOneTimeTicket() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.execute(org.mockito.ArgumentMatchers.any(org.springframework.data.redis.core.script.RedisScript.class),
                org.mockito.ArgumentMatchers.eq(java.util.List.of("sse:ticket:ticket-abc")))).thenReturn("jti-9");
        when(valueOps.get(AuthService.TOKEN_KEY_PREFIX + "jti-9")).thenReturn("7");
        when(snapshotService.load(7L)).thenReturn(activeUser(7));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/chat/stream");
        request.setParameter("ticket", "ticket-abc");
        request.setParameter("sessionId", "1");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(redisTemplate).execute(org.mockito.ArgumentMatchers.any(org.springframework.data.redis.core.script.RedisScript.class),
                org.mockito.ArgumentMatchers.eq(java.util.List.of("sse:ticket:ticket-abc")));
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void sseIgnoresLegacyTokenQueryParam() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/chat/stream");
        request.setParameter("token", "legacy-jwt");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(snapshotService, never()).load(org.mockito.ArgumentMatchers.anyLong());
        verify(tokenProvider, never()).extractJtiQuietly("legacy-jwt");
    }

    @Test
    void ticketOnlyAcceptedOnSsePath() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/users");
        request.setParameter("ticket", "ticket-abc");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(redisTemplate, never()).opsForValue();
    }
}
