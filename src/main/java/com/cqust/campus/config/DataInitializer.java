package com.cqust.campus.config;

import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.SysUserRole;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.SysUserRoleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 开发环境账号初始化（仅当用户表为空时执行）。
 */
@Component
@Profile("!prod")
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PasswordEncoder passwordEncoder;

    @Value("${campus.admin-init.enabled:true}")
    private boolean enabled;

    public DataInitializer(SysUserMapper userMapper, SysRoleMapper roleMapper,
                           SysUserRoleMapper userRoleMapper, PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || userMapper.selectCount(null) > 0) {
            return;
        }
        Long adminRoleId = roleMapper.selectIdByCode("ADMIN");
        Long studentRoleId = roleMapper.selectIdByCode("STUDENT");

        SysUser admin = new SysUser();
        admin.setWorkNo("ADMIN001");
        admin.setPasswordHash(passwordEncoder.encode("Admin@2026"));
        admin.setRealName("系统管理员");
        admin.setStatus(1);
        userMapper.insert(admin);
        bindRole(admin.getId(), adminRoleId);

        SysUser student = new SysUser();
        student.setStudentNo("2025520537");
        student.setPasswordHash(passwordEncoder.encode("Student@2026"));
        student.setRealName("李文锐");
        student.setMajor("计算机科学与技术");
        student.setGrade("2023");
        student.setDifficultyLevel(3);
        student.setStudentStatus("在读");
        student.setStatus(1);
        userMapper.insert(student);
        bindRole(student.getId(), studentRoleId);

        log.warn("已初始化开发账号：ADMIN001/Admin@2026，2025520537/Student@2026，请及时修改密码");
    }

    private void bindRole(Long userId, Long roleId) {
        if (roleId == null) {
            log.warn("角色未找到，跳过角色绑定 userId={}", userId);
            return;
        }
        SysUserRole userRole = new SysUserRole();
        userRole.setUserId(userId);
        userRole.setRoleId(roleId);
        userRoleMapper.insert(userRole);
    }
}
