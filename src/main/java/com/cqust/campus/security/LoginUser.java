package com.cqust.campus.security;

import lombok.Builder;
import lombok.Data;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 登录用户主体：承载学籍槽位、角色与权限标识，供鉴权与审计使用。
 * 请求期的主体由 {@link LoginUserSnapshotService} 从 Redis 快照/数据库构建，
 * 角色、权限与账号状态变更后下一次请求即生效（不依赖 JWT 里的快照）。
 */
@Data
@Builder(toBuilder = true)
public class LoginUser implements UserDetails {

    private Long id;
    private String username;
    private String password;
    private String realName;
    private Integer status;
    private Long orgId;
    private String grade;
    private Integer difficultyLevel;
    private List<String> roles;
    /** 启用角色名称（多角色展示用）。 */
    private List<String> roleNames;
    /** 权限标识并集（sys_menu.perm_code），供 hasAuthority 判定。 */
    private List<String> permCodes;

    /** 当前令牌 jti（登录后由过滤器写入）。 */
    private String tokenId;

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (roles != null) {
            roles.forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role)));
        }
        if (permCodes != null) {
            permCodes.forEach(perm -> authorities.add(new SimpleGrantedAuthority(perm)));
        }
        return authorities;
    }

    public boolean hasRole(String roleCode) {
        return roles != null && roles.contains(roleCode);
    }

    public boolean hasPerm(String permCode) {
        return permCodes != null && permCodes.contains(permCode);
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return status != null && status == 1;
    }
}
