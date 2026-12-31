package com.cqust.campus.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * 当前用户信息。
 */
@Data
public class UserInfoVO {

    private Long id;
    private String username;
    private String realName;
    private String grade;
    private Long orgId;
    private List<String> roles;
    /** 启用角色名称（多角色展示用）。 */
    private List<String> roleNames;
    /** 权限标识并集（sys_menu.perm_code），前端据此控制入口显隐。 */
    private List<String> perms;

    public static UserInfoVO from(com.cqust.campus.security.LoginUser user) {
        UserInfoVO vo = new UserInfoVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setRealName(user.getRealName());
        vo.setGrade(user.getGrade());
        vo.setOrgId(user.getOrgId());
        vo.setRoles(user.getRoles() == null ? List.of() : user.getRoles());
        vo.setRoleNames(user.getRoleNames() == null ? List.of() : user.getRoleNames());
        vo.setPerms(user.getPermCodes() == null ? List.of() : user.getPermCodes());
        return vo;
    }
}
