package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysRole;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.SysUserRole;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 审批人目录测试：部门（含子部门）/角色×组织范围/成员/辅导员统一解析。
 */
@ExtendWith(MockitoExtension.class)
class ApproverResolverTest {

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysOrgMapper orgMapper;

    private ApproverResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ApproverResolver(userMapper, userRoleMapper, roleMapper, orgMapper);
    }

    private SysRole role(long id, String code, int status) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setRoleCode(code);
        role.setRoleName(code);
        role.setStatus(status);
        return role;
    }

    private SysUser user(long id, String name, Long orgId) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setRealName(name);
        user.setOrgId(orgId);
        user.setStatus(1);
        return user;
    }

    private SysOrg org(long id, long parentId) {
        SysOrg org = new SysOrg();
        org.setId(id);
        org.setParentId(parentId);
        org.setStatus(1);
        return org;
    }

    private SysUserRole relation(long userId, long roleId, Long orgId) {
        SysUserRole relation = new SysUserRole();
        relation.setUserId(userId);
        relation.setRoleId(roleId);
        relation.setOrgId(orgId);
        return relation;
    }

    @Test
    void studentInSameOrgIsNotOrgStaff() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "李文锐", 1L));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "STAFF", 1)));
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        assertFalse(resolver.isOrgStaff(2L, 1L));
        assertFalse(resolver.isStaff(2L));
    }

    @Test
    void staffInMatchingOrgIsOrgStaff() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, "李老师（学院初审）", 1L));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "STAFF", 1)));
        when(userRoleMapper.selectCount(any())).thenReturn(1L);

        assertTrue(resolver.isOrgStaff(7L, 1L));
        assertFalse(resolver.isOrgStaff(7L, 2L));
    }

    @Test
    void parentOrgStaffCoversChildOrg() {
        // 组织树：1 学院 -> 11 系；教师属于 11 系，节点配在 1 学院，仍可处理
        when(orgMapper.selectList(any())).thenReturn(List.of(org(1L, 0L), org(11L, 1L)));
        when(userMapper.selectById(7L)).thenReturn(user(7L, "李老师", 11L));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "STAFF", 1)));
        when(userRoleMapper.selectCount(any())).thenReturn(1L);

        assertTrue(resolver.isOrgStaff(7L, 1L));
        assertTrue(resolver.isOrgStaff(7L, 11L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void orgStaffNamesFiltersByStaffRole() {
        SysUser student = user(2L, "王小明", 1L);
        SysUser teacher = user(7L, "李老师（学院初审）", 1L);
        when(userMapper.selectList(any())).thenReturn(List.of(student, teacher));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "STAFF", 1)));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(relation(7L, 2L, null)));

        List<String> names = resolver.orgStaffNames(1L);

        assertEquals(List.of("李老师（学院初审）"), names);
    }

    @Test
    void roleGlobalScopeMatchesAnyOrg() {
        when(roleMapper.selectById(9L)).thenReturn(role(9L, "SCHOOL_REVIEW", 1));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(relation(8L, 9L, null)));

        assertTrue(resolver.matchesRole(8L, 9L, 2L));
        assertTrue(resolver.matchesRole(8L, 9L, null));
    }

    @Test
    void roleScopedMatchesOnlyGrantedOrgSubtree() {
        when(roleMapper.selectById(9L)).thenReturn(role(9L, "COLLEGE_ADMIN", 1));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(relation(8L, 9L, 1L)));
        when(orgMapper.selectList(any())).thenReturn(List.of(org(1L, 0L), org(11L, 1L), org(2L, 0L)));

        assertTrue(resolver.matchesRole(8L, 9L, 1L));
        assertTrue(resolver.matchesRole(8L, 9L, 11L));
        assertFalse(resolver.matchesRole(8L, 9L, 2L));
        assertFalse(resolver.matchesRole(8L, 9L, null));
    }

    @Test
    void disabledRoleNeverMatches() {
        when(roleMapper.selectById(9L)).thenReturn(role(9L, "DISABLED", 0));
        assertFalse(resolver.matchesRole(8L, 9L, 1L));
    }

    @Test
    void canHandleByHandlerTypes() {
        SysUser applicant = user(2L, "李文锐", 1L);
        applicant.setCounselorId(5L);

        // 成员精确匹配
        BizItemStep userStep = new BizItemStep();
        userStep.setHandlerType(ApproverResolver.HANDLER_USER);
        userStep.setHandlerUserId(7L);
        assertTrue(resolver.canHandleStep(userStep, 7L, applicant));
        assertFalse(resolver.canHandleStep(userStep, 8L, applicant));

        // 申请人辅导员
        BizItemStep counselorStep = new BizItemStep();
        counselorStep.setHandlerType(ApproverResolver.HANDLER_COUNSELOR);
        assertTrue(resolver.canHandleStep(counselorStep, 5L, applicant));
        assertFalse(resolver.canHandleStep(counselorStep, 6L, applicant));

        // 角色类型：节点配置了承办部门时以其为组织范围
        BizItemStep roleStep = new BizItemStep();
        roleStep.setHandlerType(ApproverResolver.HANDLER_ROLE);
        roleStep.setHandlerRoleId(9L);
        roleStep.setHandlerOrgId(2L);
        when(roleMapper.selectById(9L)).thenReturn(role(9L, "SCHOOL_REVIEW", 1));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(relation(8L, 9L, 2L)));
        when(orgMapper.selectList(any())).thenReturn(List.of(org(2L, 0L)));
        assertTrue(resolver.canHandleStep(roleStep, 8L, applicant));
        when(userRoleMapper.selectList(any())).thenReturn(List.of());
        assertFalse(resolver.canHandleStep(roleStep, 10L, applicant));

        // 系统自动节点：普通用户不可处理
        BizItemStep systemStep = new BizItemStep();
        systemStep.setHandlerType(ApproverResolver.HANDLER_SYSTEM);
        assertFalse(resolver.canHandleStep(systemStep, 8L, applicant));
    }

    @Test
    void handlerLabelDescribesEachType() {
        SysUser applicant = user(2L, "李文锐", 1L);
        applicant.setCounselorId(4L);
        when(userMapper.selectById(4L)).thenReturn(user(4L, "王辅导员", null));

        BizItemStep counselorStep = new BizItemStep();
        counselorStep.setHandlerType(ApproverResolver.HANDLER_COUNSELOR);
        assertEquals("王辅导员", resolver.handlerLabel(counselorStep, applicant));

        BizItemStep userStep = new BizItemStep();
        userStep.setHandlerType(ApproverResolver.HANDLER_USER);
        userStep.setHandlerUserId(4L);
        assertEquals("王辅导员", resolver.handlerLabel(userStep, applicant));

        SysRole role = role(9L, "SCHOOL_REVIEW", 1);
        role.setRoleName("学校复审");
        when(roleMapper.selectById(9L)).thenReturn(role);
        BizItemStep roleStep = new BizItemStep();
        roleStep.setHandlerType(ApproverResolver.HANDLER_ROLE);
        roleStep.setHandlerRoleId(9L);
        assertEquals("角色「学校复审」", resolver.handlerLabel(roleStep, applicant));

        BizItemStep systemStep = new BizItemStep();
        systemStep.setHandlerType(ApproverResolver.HANDLER_SYSTEM);
        assertEquals("系统自动", resolver.handlerLabel(systemStep, applicant));
    }

    @Test
    void counselorNameResolvesBoundCounselor() {
        SysUser applicant = user(2L, "李文锐", 1L);
        applicant.setCounselorId(4L);
        when(userMapper.selectById(2L)).thenReturn(applicant);
        when(userMapper.selectById(4L)).thenReturn(user(4L, "王辅导员", null));

        assertEquals("王辅导员", resolver.counselorName(2L));
        assertNull(resolver.counselorName(3L));
    }
}
