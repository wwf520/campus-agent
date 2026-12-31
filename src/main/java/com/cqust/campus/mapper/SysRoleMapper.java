package com.cqust.campus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqust.campus.domain.entity.SysRole;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 角色 Mapper。
 */
public interface SysRoleMapper extends BaseMapper<SysRole> {

    @Select("select r.role_code from sys_role r " +
            "join sys_user_role ur on ur.role_id = r.id " +
            "where ur.user_id = #{userId} and r.status = 1")
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);

    @Select("select r.role_name from sys_role r " +
            "join sys_user_role ur on ur.role_id = r.id " +
            "where ur.user_id = #{userId} and r.status = 1 order by r.id")
    List<String> selectRoleNamesByUserId(@Param("userId") Long userId);

    @Select("select id from sys_role where role_code = #{roleCode} limit 1")
    Long selectIdByCode(@Param("roleCode") String roleCode);
}
