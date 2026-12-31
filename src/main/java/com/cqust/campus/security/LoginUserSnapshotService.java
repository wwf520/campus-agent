package com.cqust.campus.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.SysMenuMapper;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 登录主体快照：每次请求按用户从 Redis 读取角色/权限/账号状态，避免 JWT 里的角色快照过期。
 * 快照带全局版本号 {@code login:rbac:version}；角色、菜单、权限或账号状态任一变更只需版本号 +1，
 * 所有在线用户的快照在下次请求时自动重建，实现"保存即生效"。
 */
@Service
public class LoginUserSnapshotService {

    private static final Logger log = LoggerFactory.getLogger(LoginUserSnapshotService.class);
    /** 全局权限版本号：任何影响鉴权的变更都 +1。 */
    public static final String VERSION_KEY = "login:rbac:version";
    private static final String USER_KEY_PREFIX = "login:user:";
    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(30);

    /** 内置管理员角色编码：自动拥有系统内全部权限标识。 */
    public static final String BUILTIN_ADMIN = "ADMIN";

    public record Snapshot(long version, Long id, String username, String realName, Integer status,
                           Long orgId, String grade, Integer difficultyLevel,
                           List<String> roles, List<String> roleNames, List<String> permCodes) {
    }

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public LoginUserSnapshotService(SysUserMapper userMapper,
                                    SysRoleMapper roleMapper,
                                    SysMenuMapper menuMapper,
                                    StringRedisTemplate redisTemplate,
                                    ObjectMapper objectMapper) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.menuMapper = menuMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 当前有效的登录主体；账号不存在或已停用返回 null（调用方应视为未认证）。
     * Redis 不可用时退化为直接查库，不阻断请求。
     */
    public LoginUser load(Long userId) {
        if (userId == null) {
            return null;
        }
        long version = currentVersion();
        String key = USER_KEY_PREFIX + userId;
        String cached = null;
        try {
            cached = redisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("登录快照读取失败，直接查库 userId={}: {}", userId, e.getMessage());
        }
        if (cached != null) {
            Snapshot snapshot = parse(cached);
            if (snapshot != null && snapshot.version() == version) {
                return toLoginUser(snapshot);
            }
        }
        LoginUser user = loadFromDb(userId);
        if (user == null) {
            return null;
        }
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(
                    new Snapshot(version, user.getId(), user.getUsername(), user.getRealName(), user.getStatus(),
                            user.getOrgId(), user.getGrade(), user.getDifficultyLevel(),
                            user.getRoles(), user.getRoleNames(), user.getPermCodes())), SNAPSHOT_TTL);
        } catch (Exception e) {
            log.warn("登录快照写入失败 userId={}: {}", userId, e.getMessage());
        }
        return user;
    }

    /** 直接从数据库构建登录主体（含启用角色、权限标识）；账号不存在或已停用返回 null。 */
    public LoginUser loadFromDb(Long userId) {
        SysUser user = userId == null ? null : userMapper.selectById(userId);
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            return null;
        }
        List<String> roles = roleMapper.selectRoleCodesByUserId(userId);
        List<String> roleNames = roleMapper.selectRoleNamesByUserId(userId);
        List<String> perms = roles.contains(BUILTIN_ADMIN)
                ? menuMapper.selectAllPermCodes()
                : menuMapper.selectPermCodesByUserId(userId);
        return LoginUser.builder()
                .id(user.getId())
                .username(user.getStudentNo() != null ? user.getStudentNo() : user.getWorkNo())
                .realName(user.getRealName())
                .status(user.getStatus())
                .orgId(user.getOrgId())
                .grade(user.getGrade())
                .difficultyLevel(user.getDifficultyLevel())
                .roles(roles)
                .roleNames(roleNames)
                .permCodes(perms)
                .build();
    }

    /** 角色/菜单/权限/账号状态变更后调用：所有在线用户的快照下次请求即重建。 */
    public void invalidateAll() {
        try {
            redisTemplate.opsForValue().increment(VERSION_KEY);
        } catch (Exception e) {
            log.warn("权限版本号递增失败: {}", e.getMessage());
        }
    }

    /** 单个用户的快照失效（如登录时刷新）。 */
    public void evict(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            redisTemplate.delete(USER_KEY_PREFIX + userId);
        } catch (Exception ignored) {
            // 快照删除失败时快照仍受版本号与 TTL 约束
        }
    }

    private long currentVersion() {
        try {
            String raw = redisTemplate.opsForValue().get(VERSION_KEY);
            return raw == null || raw.isBlank() ? 0 : Long.parseLong(raw.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private Snapshot parse(String json) {
        try {
            return objectMapper.readValue(json, Snapshot.class);
        } catch (Exception e) {
            return null;
        }
    }

    private LoginUser toLoginUser(Snapshot snapshot) {
        return LoginUser.builder()
                .id(snapshot.id())
                .username(snapshot.username())
                .realName(snapshot.realName())
                .status(snapshot.status())
                .orgId(snapshot.orgId())
                .grade(snapshot.grade())
                .difficultyLevel(snapshot.difficultyLevel())
                .roles(snapshot.roles())
                .roleNames(snapshot.roleNames())
                .permCodes(snapshot.permCodes())
                .build();
    }
}
