package com.cqust.campus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqust.campus.domain.entity.SysMenu;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 菜单 Mapper：按用户角色查询可见菜单与权限标识。
 */
public interface SysMenuMapper extends BaseMapper<SysMenu> {

    @Select("select distinct m.* from sys_menu m " +
            "join sys_role_menu rm on rm.menu_id = m.id " +
            "join sys_user_role ur on ur.role_id = rm.role_id " +
            "join sys_role r on r.id = ur.role_id and r.status = 1 " +
            "where ur.user_id = #{userId} and m.status = 1 and m.visible = 1 " +
            "order by m.sort_no asc")
    List<SysMenu> selectEnabledByUserId(@Param("userId") Long userId);

    /** 用户所有启用角色可见菜单的权限标识并集（去重、去空）。 */
    @Select("select distinct m.perm_code from sys_menu m " +
            "join sys_role_menu rm on rm.menu_id = m.id " +
            "join sys_user_role ur on ur.role_id = rm.role_id " +
            "join sys_role r on r.id = ur.role_id and r.status = 1 " +
            "where ur.user_id = #{userId} and m.status = 1 " +
            "and m.perm_code is not null and m.perm_code <> ''")
    List<String> selectPermCodesByUserId(@Param("userId") Long userId);

    /** 系统内全部启用的权限标识（内置 ADMIN 角色自动拥有全部权限）。 */
    @Select("select distinct perm_code from sys_menu " +
            "where status = 1 and perm_code is not null and perm_code <> ''")
    List<String> selectAllPermCodes();
}
