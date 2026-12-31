package com.cqust.campus.security;

import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.SysUserMapper;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 用户加载：支持学号或工号登录；角色与权限标识由快照服务统一构建（与请求期鉴权同源）。
 */
@Service
public class UserDetailsServiceImpl implements UserDetailsService {

    private final SysUserMapper userMapper;
    private final LoginUserSnapshotService snapshotService;

    public UserDetailsServiceImpl(SysUserMapper userMapper, LoginUserSnapshotService snapshotService) {
        this.userMapper = userMapper;
        this.snapshotService = snapshotService;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        SysUser user = userMapper.selectByLoginName(username);
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在");
        }
        LoginUser snapshot = snapshotService.loadFromDb(user.getId());
        if (snapshot == null) {
            throw new DisabledException("账号已停用");
        }
        return snapshot.toBuilder()
                .username(username)
                .password(user.getPasswordHash())
                .build();
    }
}
