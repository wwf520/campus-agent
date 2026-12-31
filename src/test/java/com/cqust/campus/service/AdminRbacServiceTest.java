package com.cqust.campus.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.SysMenu;
import com.cqust.campus.domain.entity.SysRole;
import com.cqust.campus.domain.entity.SysRoleMenu;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.SysUserRole;
import com.cqust.campus.mapper.SysMenuMapper;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysRoleMenuMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户权限单测：用户分页组装、角色分配校验、菜单树构建与分配。
 */
@ExtendWith(MockitoExtension.class)
class AdminRbacServiceTest {

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private SysMenuMapper menuMapper;
    @Mock
    private SysRoleMenuMapper roleMenuMapper;
    @Mock
    private com.cqust.campus.security.LoginUserSnapshotService snapshotService;
    @Mock
    private AuthService authService;
    @Mock
    private com.cqust.campus.mapper.SysOrgMapper orgMapper;
    @Mock
    private com.cqust.campus.mapper.BizItemStepMapper stepMapper;

    private AdminRbacService service;

    @BeforeEach
    void setUp() {
        service = new AdminRbacService(userMapper, roleMapper, userRoleMapper, menuMapper, roleMenuMapper,
                org.mockito.Mockito.mock(org.springframework.security.crypto.password.PasswordEncoder.class),
                snapshotService, authService, orgMapper, stepMapper);
    }

    private SysUser user(long id, String name) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setStudentNo("20255205" + id);
        user.setRealName(name);
        user.setStatus(1);
        return user;
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageUsersAssemblesRoles() {
        Page<SysUser> page = new Page<>(1, 10);
        page.setRecords(List.of(user(1, "张三")));
        page.setTotal(1);
        when(userMapper.selectPage(any(), any())).thenReturn(page);
        SysUserRole relation = new SysUserRole();
        relation.setUserId(1L);
        relation.setRoleId(3L);
        when(userRoleMapper.selectList(any())).thenReturn(List.of(relation));
        SysRole admin = new SysRole();
        admin.setId(3L);
        admin.setRoleCode("ADMIN");
        admin.setRoleName("系统管理员");
        when(roleMapper.selectBatchIds(any())).thenReturn(List.of(admin));

        Map<String, Object> result = service.pageUsers(null, null, 1, 10);

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals(1, rows.size());
        List<Map<String, Object>> roles = (List<Map<String, Object>>) rows.get(0).get("roles");
        assertEquals("ADMIN", roles.get(0).get("roleCode"));
    }

    @Test
    void assignUserRolesRejectsEmpty() {
        when(userMapper.selectById(1L)).thenReturn(user(1, "张三"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assignUserRoles(1L, List.of()));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        verify(userRoleMapper, never()).delete(any());
    }

    @Test
    void assignUserRolesReplaces() {
        when(userMapper.selectById(1L)).thenReturn(user(1, "张三"));
        SysRole role = new SysRole();
        role.setId(1L);
        role.setRoleCode("STUDENT");
        role.setStatus(1);
        when(roleMapper.selectById(1L)).thenReturn(role);
        when(roleMapper.selectIdByCode("ADMIN")).thenReturn(3L);

        service.assignUserRoles(1L, List.of(1L));

        verify(userRoleMapper).delete(any());
        ArgumentCaptor<SysUserRole> captor = ArgumentCaptor.forClass(SysUserRole.class);
        verify(userRoleMapper).insert(captor.capture());
        assertEquals(1L, captor.getValue().getRoleId());
        org.junit.jupiter.api.Assertions.assertNull(captor.getValue().getOrgId());
    }

    @Test
    void assignRoleMenusReplacesAll() {
        SysRole role = new SysRole();
        role.setId(1L);
        when(roleMapper.selectById(1L)).thenReturn(role);
        SysMenu menu1 = new SysMenu();
        menu1.setId(10L);
        SysMenu menu2 = new SysMenu();
        menu2.setId(11L);
        when(menuMapper.selectBatchIds(any())).thenReturn(List.of(menu1, menu2));

        service.assignRoleMenus(1L, List.of(10L, 11L, 10L));

        verify(roleMenuMapper).delete(any());
        verify(roleMenuMapper, times(2)).insert(any(SysRoleMenu.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void menuTreeBuildsHierarchy() {
        SysMenu parent = new SysMenu();
        parent.setId(1L);
        parent.setParentId(0L);
        parent.setMenuName("咨询与办理");
        parent.setMenuType("M");
        parent.setSortNo(1);
        SysMenu child = new SysMenu();
        child.setId(2L);
        child.setParentId(1L);
        child.setMenuName("智能咨询");
        child.setMenuType("C");
        child.setSortNo(1);
        when(menuMapper.selectList(any())).thenReturn(List.of(parent, child));

        List<Map<String, Object>> tree = service.menuTree();

        assertEquals(1, tree.size());
        List<Map<String, Object>> children = (List<Map<String, Object>>) tree.get(0).get("children");
        assertEquals(1, children.size());
        assertEquals("智能咨询", children.get(0).get("menuName"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateUserParsesEnrollmentYear() {
        when(userMapper.selectById(1L)).thenReturn(user(1, "张三"));

        service.updateUser(1L, Map.of("major", "计算机科学与技术", "enrollmentYear", "2023", "status", "1"));

        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SysUser>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper.class);
        verify(userMapper).update(org.mockito.ArgumentMatchers.isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("enrollment_year"));
        assertTrue(sqlSet.contains("major"));
        java.util.Collection<Object> values = captor.getValue().getParamNameValuePairs().values();
        assertTrue(values.contains(2023));
        assertTrue(values.contains("计算机科学与技术"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateUserClearsDifficultyCounselorAndOrg() {
        SysUser existing = user(1, "张三");
        existing.setDifficultyLevel(3);
        existing.setCounselorId(4L);
        existing.setOrgId(1L);
        when(userMapper.selectById(1L)).thenReturn(existing);

        service.updateUser(1L, Map.of("difficultyLevel", "", "counselorId", "", "orgId", ""));

        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SysUser>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper.class);
        verify(userMapper).update(org.mockito.ArgumentMatchers.isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("difficulty_level"));
        assertTrue(sqlSet.contains("counselor_id"));
        assertTrue(sqlSet.contains("org_id"));
        assertTrue(captor.getValue().getParamNameValuePairs().values().contains(0));
    }

    @Test
    void updateUserRejectsNonStaffCounselor() {
        SysUser existing = user(2, "李文锐");
        existing.setOrgId(1L);
        when(userMapper.selectById(2L)).thenReturn(existing);
        SysUser counselor = user(7, "李老师");
        counselor.setOrgId(1L);
        when(userMapper.selectById(7L)).thenReturn(counselor);
        when(roleMapper.selectIdByCode("STAFF")).thenReturn(2L);
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateUser(2L, Map.of("counselorId", "7")));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("业务教师"));
        verify(userMapper, never()).update(any(), any());
    }

    @Test
    void updateUserRejectsCounselorFromOtherCollege() {
        SysUser existing = user(2, "李文锐");
        existing.setOrgId(1L);
        when(userMapper.selectById(2L)).thenReturn(existing);
        SysUser counselor = user(8, "周老师");
        counselor.setOrgId(2L);
        when(userMapper.selectById(8L)).thenReturn(counselor);
        when(roleMapper.selectIdByCode("STAFF")).thenReturn(2L);
        when(userRoleMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateUser(2L, Map.of("counselorId", "8")));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("同属一个学院"));
        verify(userMapper, never()).update(any(), any());
    }

    @Test
    void updateUserInvalidYearRejected() {
        when(userMapper.selectById(1L)).thenReturn(user(1, "张三"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateUser(1L, Map.of("enrollmentYear", "abc")));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void createUserEncodesPasswordAndAssignsRoles() {
        org.springframework.security.crypto.password.PasswordEncoder encoder =
                org.mockito.Mockito.mock(org.springframework.security.crypto.password.PasswordEncoder.class);
        org.mockito.Mockito.when(encoder.encode("Campus@2026")).thenReturn("$2a$encoded");
        AdminRbacService rbac = new AdminRbacService(userMapper, roleMapper, userRoleMapper,
                menuMapper, roleMenuMapper, encoder, snapshotService, authService, orgMapper, stepMapper);
        when(userMapper.selectCount(any())).thenReturn(0L);
        SysRole role = new SysRole();
        role.setId(1L);
        role.setRoleCode("STUDENT");
        when(roleMapper.selectBatchIds(any())).thenReturn(List.of(role));
        when(userMapper.insert(any(SysUser.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, SysUser.class).setId(11L);
            return 1;
        });

        java.util.Map<String, Object> result = rbac.createUser(java.util.Map.of(
                "studentNo", "2025520999",
                "realName", "测试学生",
                "roleIds", List.of(1)));

        assertEquals(11L, result.get("id"));
        assertEquals("Campus@2026", result.get("initialPassword"));
        org.mockito.ArgumentCaptor<SysUser> captor = org.mockito.ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).insert(captor.capture());
        assertEquals("$2a$encoded", captor.getValue().getPasswordHash());
        verify(userRoleMapper).insert(any(com.cqust.campus.domain.entity.SysUserRole.class));
    }

    @Test
    void createUserRejectsDuplicateStudentNo() {
        when(userMapper.selectCount(any())).thenReturn(1L);
        org.junit.jupiter.api.Assertions.assertThrows(
                com.cqust.campus.common.exception.BusinessException.class,
                () -> service.createUser(java.util.Map.of(
                        "studentNo", "2025520537",
                        "realName", "重复",
                        "roleIds", List.of(1))));
    }

    @Test
    void createUserRejectsNonNumericRoleIdsWithParamError() {
        when(userMapper.selectCount(any())).thenReturn(0L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createUser(Map.of(
                        "studentNo", "2025520888",
                        "realName", "非法角色",
                        "roleIds", List.of("abc"))));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("角色ID"));
    }

    @Test
    void createUserRejectsMissingRole() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        org.junit.jupiter.api.Assertions.assertThrows(
                com.cqust.campus.common.exception.BusinessException.class,
                () -> service.createUser(java.util.Map.of(
                        "studentNo", "2025520888",
                        "realName", "无角色")));
    }

    // ==================== D 阶段：角色/菜单 CRUD、组织范围、自锁保护 ====================

    private SysRole role(long id, String code, String name, int status) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setRoleCode(code);
        role.setRoleName(name);
        role.setStatus(status);
        return role;
    }

    @Test
    void createRoleValidatesCodeAndUniqueness() {
        BusinessException invalid = assertThrows(BusinessException.class,
                () -> service.createRole(Map.of("roleCode", "bad-code", "roleName", "测试")));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), invalid.getCode());

        when(roleMapper.selectCount(any())).thenReturn(1L);
        BusinessException dup = assertThrows(BusinessException.class,
                () -> service.createRole(Map.of("roleCode", "REVIEWER", "roleName", "审核员")));
        assertTrue(dup.getMessage().contains("已存在"));
    }

    @Test
    void createRoleInsertsAndInvalidatesSnapshot() {
        when(roleMapper.selectCount(any())).thenReturn(0L);
        when(roleMapper.insert(any(SysRole.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, SysRole.class).setId(11L);
            return 1;
        });

        Map<String, Object> created = service.createRole(Map.of(
                "roleCode", "college_reviewer", "roleName", "学院初审教师", "remark", "初审"));

        assertEquals(11L, created.get("id"));
        assertEquals("COLLEGE_REVIEWER", created.get("roleCode"));
        assertEquals(1, created.get("status"));
        verify(snapshotService).invalidateAll();
    }

    @Test
    void updateRoleProtectsBuiltinCodeAndAdminStatus() {
        when(roleMapper.selectById(3L)).thenReturn(role(3L, "ADMIN", "系统管理员", 1));
        BusinessException code = assertThrows(BusinessException.class,
                () -> service.updateRole(3L, Map.of("roleCode", "SUPER")));
        assertTrue(code.getMessage().contains("内置角色编码不可修改"));

        BusinessException disable = assertThrows(BusinessException.class,
                () -> service.updateRole(3L, Map.of("status", 0)));
        assertTrue(disable.getMessage().contains("不可停用"));
        verify(roleMapper, never()).updateById(any(SysRole.class));
    }

    @Test
    void deleteRoleProtectsBuiltinAndReferenced() {
        when(roleMapper.selectById(3L)).thenReturn(role(3L, "ADMIN", "系统管理员", 1));
        assertTrue(assertThrows(BusinessException.class, () -> service.deleteRole(3L))
                .getMessage().contains("内置角色不可删除"));

        when(roleMapper.selectById(9L)).thenReturn(role(9L, "REVIEWER", "审核员", 1));
        when(userRoleMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BusinessException.class, () -> service.deleteRole(9L))
                .getMessage().contains("已分配给用户"));
        verify(roleMapper, never()).deleteById(9L);
    }

    @Test
    void assignUserRolesScopedPersistsMultipleRolesWithOrgScope() {
        when(userMapper.selectById(2L)).thenReturn(user(2, "李文锐"));
        SysRole staff = role(2L, "STAFF", "业务教师", 1);
        SysRole reviewer = role(9L, "REVIEWER", "学院初审", 1);
        when(roleMapper.selectById(2L)).thenReturn(staff);
        when(roleMapper.selectById(9L)).thenReturn(reviewer);
        when(roleMapper.selectIdByCode("ADMIN")).thenReturn(3L);
        com.cqust.campus.domain.entity.SysOrg collegeOrg = new com.cqust.campus.domain.entity.SysOrg();
        collegeOrg.setId(1L);
        collegeOrg.setStatus(1);
        when(orgMapper.selectById(1L)).thenReturn(collegeOrg);

        java.util.Map<String, Object> global = new java.util.LinkedHashMap<>();
        global.put("roleId", 2L);
        global.put("orgId", null);
        java.util.Map<String, Object> scoped = new java.util.LinkedHashMap<>();
        scoped.put("roleId", 9L);
        scoped.put("orgId", 1L);
        service.assignUserRolesScoped(2L, List.of(global, scoped));

        ArgumentCaptor<SysUserRole> captor = ArgumentCaptor.forClass(SysUserRole.class);
        verify(userRoleMapper, times(2)).insert(captor.capture());
        assertEquals(2L, captor.getAllValues().get(0).getRoleId());
        org.junit.jupiter.api.Assertions.assertNull(captor.getAllValues().get(0).getOrgId());
        assertEquals(9L, captor.getAllValues().get(1).getRoleId());
        assertEquals(1L, captor.getAllValues().get(1).getOrgId());
    }

    @Test
    void cannotRemoveLastAdminRole() {
        when(userMapper.selectById(1L)).thenReturn(user(1, "管理员"));
        SysRole admin = role(3L, "ADMIN", "系统管理员", 1);
        SysRole student = role(1L, "STUDENT", "学生", 1);
        when(roleMapper.selectById(1L)).thenReturn(student);
        when(roleMapper.selectIdByCode("ADMIN")).thenReturn(3L);
        SysUserRole adminRelation = new SysUserRole();
        adminRelation.setUserId(1L);
        adminRelation.setRoleId(3L);
        when(userRoleMapper.selectList(any())).thenReturn(List.of(adminRelation));
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assignUserRoles(1L, List.of(1L)));

        assertTrue(error.getMessage().contains("至少保留一名管理员"));
        verify(userRoleMapper, never()).delete(any());
    }

    @Test
    void assignRoleMenusKeepsAdminProtectedMenu() {
        SysRole admin = role(3L, "ADMIN", "系统管理员", 1);
        when(roleMapper.selectById(3L)).thenReturn(admin);
        SysMenu protectedMenu = new SysMenu();
        protectedMenu.setId(12L);
        protectedMenu.setPermCode("system:user");
        when(menuMapper.selectList(any())).thenReturn(List.of(protectedMenu));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assignRoleMenus(3L, List.of()));

        assertTrue(error.getMessage().contains("用户与权限"));
        verify(roleMenuMapper, never()).delete(any());
    }

    @Test
    void menuCrudValidatesAndProtectsSystemUsersMenu() {
        SysMenu protectedMenu = new SysMenu();
        protectedMenu.setId(12L);
        protectedMenu.setParentId(0L);
        protectedMenu.setMenuName("用户与权限");
        protectedMenu.setMenuType("C");
        protectedMenu.setRoutePath("/system/users");
        protectedMenu.setPermCode("system:user");
        protectedMenu.setStatus(1);
        protectedMenu.setVisible(1);
        when(menuMapper.selectById(12L)).thenReturn(protectedMenu);

        BusinessException delete = assertThrows(BusinessException.class, () -> service.deleteMenu(12L));
        assertTrue(delete.getMessage().contains("受保护"));
        BusinessException disable = assertThrows(BusinessException.class,
                () -> service.updateMenu(12L, Map.of("status", 0, "visible", 1)));
        assertTrue(disable.getMessage().contains("受保护"));

        when(menuMapper.selectCount(any())).thenReturn(0L);
        when(menuMapper.insert(any(SysMenu.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, SysMenu.class).setId(20L);
            return 1;
        });
        Map<String, Object> created = service.createMenu(Map.of(
                "parentId", 0, "menuName", "新页面", "menuType", "C",
                "routePath", "/new-page", "permCode", "newpage:view", "sortNo", 5));
        assertEquals(20L, created.get("id"));
        assertEquals("/new-page", created.get("routePath"));
        verify(snapshotService, org.mockito.Mockito.atLeastOnce()).invalidateAll();
    }
}
