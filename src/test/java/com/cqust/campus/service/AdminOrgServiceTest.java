package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C6 组织管理测试：唯一性、层级防环、删除引用保护。
 */
@ExtendWith(MockitoExtension.class)
class AdminOrgServiceTest {

    @Mock
    private SysOrgMapper orgMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private BizItemStepMapper stepMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;

    private AdminOrgService service;

    @BeforeEach
    void setUp() {
        service = new AdminOrgService(orgMapper, userMapper, stepMapper, userRoleMapper);
    }

    private SysOrg org(long id, long parentId, String name) {
        SysOrg org = new SysOrg();
        org.setId(id);
        org.setParentId(parentId);
        org.setOrgName(name);
        org.setOrgType(1);
        org.setStatus(1);
        return org;
    }

    @Test
    void createRejectsDuplicateName() {
        SysOrg input = new SysOrg();
        input.setOrgName("计算机科学与工程学院");
        when(orgMapper.selectCount(any())).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.create(input));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        verify(orgMapper, never()).insert(any(SysOrg.class));
    }

    @Test
    void createRejectsMissingParentAndFillsDefaults() {
        when(orgMapper.selectCount(any())).thenReturn(0L);
        BizItemStepMapper unused = stepMapper;
        SysOrg withParent = new SysOrg();
        withParent.setOrgName("软件工程系");
        withParent.setParentId(99L);
        when(orgMapper.selectById(99L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class, () -> service.create(withParent));
        assertTrueContains(missing, "上级组织不存在");

        SysOrg ok = new SysOrg();
        ok.setOrgName("软件工程系");
        ok.setParentId(1L);
        when(orgMapper.selectById(1L)).thenReturn(org(1L, 0L, "计算机科学与工程学院"));
        when(orgMapper.insert(any(SysOrg.class))).thenReturn(1);
        SysOrg created = service.create(ok);
        assertEquals(1, created.getOrgType());
        assertEquals(0, created.getSortNo());
        assertEquals(1, created.getStatus());
    }

    @Test
    void updateRejectsSelfOrDescendantParent() {
        when(orgMapper.selectById(1L)).thenReturn(org(1L, 0L, "学院"));
        when(orgMapper.selectCount(any())).thenReturn(0L);
        SysOrg self = new SysOrg();
        self.setOrgName("学院");
        self.setParentId(1L);
        BusinessException selfError = assertThrows(BusinessException.class, () -> service.update(1L, self));
        assertTrueContains(selfError, "自身");

        lenient().when(orgMapper.selectList(null)).thenReturn(List.of(org(1L, 0L, "学院"), org(2L, 1L, "系")));
        when(orgMapper.selectById(2L)).thenReturn(org(2L, 1L, "系"));
        SysOrg child = new SysOrg();
        child.setOrgName("学院");
        child.setParentId(2L);
        BusinessException cycle = assertThrows(BusinessException.class, () -> service.update(1L, child));
        assertTrueContains(cycle, "下级组织");
        verify(orgMapper, never()).updateById(any(SysOrg.class));
    }

    @Test
    void deleteBlockedByChildrenUsersStepsAndScopes() {
        when(orgMapper.selectById(1L)).thenReturn(org(1L, 0L, "学院"));

        when(orgMapper.selectCount(any())).thenReturn(1L);
        assertTrueContains(assertThrows(BusinessException.class, () -> service.delete(1L)), "下级组织");

        when(orgMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.selectCount(any())).thenReturn(1L);
        assertTrueContains(assertThrows(BusinessException.class, () -> service.delete(1L)), "用户");

        when(userMapper.selectCount(any())).thenReturn(0L);
        when(stepMapper.selectCount(any())).thenReturn(1L);
        assertTrueContains(assertThrows(BusinessException.class, () -> service.delete(1L)), "流程节点");

        when(stepMapper.selectCount(any())).thenReturn(0L);
        when(userRoleMapper.selectCount(any())).thenReturn(1L);
        assertTrueContains(assertThrows(BusinessException.class, () -> service.delete(1L)), "角色范围");

        verify(orgMapper, never()).deleteById(1L);
    }

    private void assertTrueContains(BusinessException error, String text) {
        org.junit.jupiter.api.Assertions.assertTrue(error.getMessage().contains(text),
                "expected message to contain " + text + " but was " + error.getMessage());
    }
}
