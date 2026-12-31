package com.cqust.campus.security;

import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.SysMenuMapper;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A3：登录快照服务——停用账号即时失效、ADMIN 自动全权限、版本号变更触发快照重建。
 */
@ExtendWith(MockitoExtension.class)
class LoginUserSnapshotServiceTest {

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysMenuMapper menuMapper;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOps;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private LoginUserSnapshotService service;

    @BeforeEach
    void setUp() {
        service = new LoginUserSnapshotService(userMapper, roleMapper, menuMapper, redisTemplate, objectMapper);
    }

    private SysUser user(long id, int status) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setStudentNo("2025520537");
        user.setRealName("李文锐");
        user.setStatus(status);
        user.setOrgId(1L);
        user.setGrade("2023");
        user.setDifficultyLevel(3);
        return user;
    }

    @Test
    void loadFromDbReturnsNullWhenDisabled() {
        when(userMapper.selectById(7L)).thenReturn(user(7, 0));
        assertNull(service.loadFromDb(7L));
        verify(roleMapper, never()).selectRoleCodesByUserId(any());
    }

    @Test
    void loadFromDbCollectsRolePermCodes() {
        when(userMapper.selectById(7L)).thenReturn(user(7, 1));
        when(roleMapper.selectRoleCodesByUserId(7L)).thenReturn(List.of("STAFF"));
        when(menuMapper.selectPermCodesByUserId(7L)).thenReturn(List.of("chat:view", "feedback:view"));

        LoginUser loginUser = service.loadFromDb(7L);
        assertNotNull(loginUser);
        assertEquals(List.of("STAFF"), loginUser.getRoles());
        assertEquals(List.of("chat:view", "feedback:view"), loginUser.getPermCodes());
        assertEquals(3, loginUser.getDifficultyLevel());
    }

    @Test
    void adminGetsAllPermCodes() {
        when(userMapper.selectById(1L)).thenReturn(user(1, 1));
        when(roleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("ADMIN"));
        when(menuMapper.selectAllPermCodes()).thenReturn(List.of("system:user", "process:manage"));

        LoginUser loginUser = service.loadFromDb(1L);
        assertEquals(List.of("system:user", "process:manage"), loginUser.getPermCodes());
        verify(menuMapper, never()).selectPermCodesByUserId(any());
    }

    @Test
    void staleVersionSnapshotTriggersReload() throws Exception {
        LoginUserSnapshotService.Snapshot old = new LoginUserSnapshotService.Snapshot(
                1, 7L, "2025520537", "李文锐", 1, 1L, "2023", 3,
                List.of("STUDENT"), List.of("学生"), List.of("chat:view"));
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(LoginUserSnapshotService.VERSION_KEY)).thenReturn("2");
        when(valueOps.get("login:user:7")).thenReturn(objectMapper.writeValueAsString(old));
        when(userMapper.selectById(7L)).thenReturn(user(7, 1));
        when(roleMapper.selectRoleCodesByUserId(7L)).thenReturn(List.of("STUDENT", "STAFF"));
        when(menuMapper.selectPermCodesByUserId(7L)).thenReturn(List.of("chat:view", "counselor:student"));

        LoginUser loginUser = service.load(7L);
        assertNotNull(loginUser);
        assertEquals(List.of("STUDENT", "STAFF"), loginUser.getRoles());
        assertTrue(loginUser.getPermCodes().contains("counselor:student"));
        verify(valueOps).set(eq("login:user:7"), anyString(), any(Duration.class));
    }

    @Test
    void cachedSnapshotWithCurrentVersionIsReused() throws Exception {
        LoginUserSnapshotService.Snapshot snapshot = new LoginUserSnapshotService.Snapshot(
                5, 7L, "2025520537", "李文锐", 1, 1L, "2023", 3,
                List.of("STUDENT"), List.of("学生"), List.of("chat:view"));
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(LoginUserSnapshotService.VERSION_KEY)).thenReturn("5");
        when(valueOps.get("login:user:7")).thenReturn(objectMapper.writeValueAsString(snapshot));

        LoginUser loginUser = service.load(7L);
        assertNotNull(loginUser);
        assertEquals(List.of("STUDENT"), loginUser.getRoles());
        verify(userMapper, never()).selectById(any());
    }

    @Test
    void versionCanBeReadSafelyWithoutRedisKeys() {
        // Redis 中无版本号时按 0 处理，不应抛出异常
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(LoginUserSnapshotService.VERSION_KEY)).thenReturn(null);
        when(valueOps.get("login:user:8")).thenReturn(null);
        when(userMapper.selectById(8L)).thenReturn(user(8, 0));

        assertNull(service.load(8L));
    }
}
