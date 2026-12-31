package com.cqust.campus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqust.campus.domain.entity.SysUser;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 用户 Mapper。
 */
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("select * from sys_user where (student_no = #{loginName} or work_no = #{loginName}) limit 1")
    SysUser selectByLoginName(@Param("loginName") String loginName);

    @Update("update sys_user set last_login_at = now() where id = #{id}")
    int updateLastLogin(@Param("id") Long id);
}
