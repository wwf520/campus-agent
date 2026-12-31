package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.SysUserRole;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.SysUserRoleMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * C6 组织管理：学院/职能部门 CRUD，删除前检查下级组织、用户、流程节点与角色范围引用。
 */
@Service
public class AdminOrgService {

    private final SysOrgMapper orgMapper;
    private final SysUserMapper userMapper;
    private final BizItemStepMapper stepMapper;
    private final SysUserRoleMapper userRoleMapper;

    public AdminOrgService(SysOrgMapper orgMapper,
                           SysUserMapper userMapper,
                           BizItemStepMapper stepMapper,
                           SysUserRoleMapper userRoleMapper) {
        this.orgMapper = orgMapper;
        this.userMapper = userMapper;
        this.stepMapper = stepMapper;
        this.userRoleMapper = userRoleMapper;
    }

    public List<SysOrg> list() {
        return orgMapper.selectList(new QueryWrapper<SysOrg>()
                .orderByAsc("sort_no").orderByAsc("id"));
    }

    public SysOrg create(SysOrg org) {
        if (org == null || org.getOrgName() == null || org.getOrgName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "组织名称不能为空");
        }
        String name = org.getOrgName().trim();
        Long dup = orgMapper.selectCount(new QueryWrapper<SysOrg>().eq("org_name", name));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "组织名称已存在");
        }
        int orgType = org.getOrgType() == null ? 1 : org.getOrgType();
        validateOrgType(orgType);
        long parentId = org.getParentId() == null ? 0L : org.getParentId();
        if (parentId != 0L) {
            requireParent(parentId);
        }
        org.setId(null);
        org.setOrgName(name);
        org.setOrgType(orgType);
        org.setParentId(parentId);
        if (org.getSortNo() == null) {
            org.setSortNo(0);
        }
        if (org.getStatus() == null) {
            org.setStatus(1);
        }
        orgMapper.insert(org);
        return org;
    }

    public SysOrg update(long id, SysOrg org) {
        SysOrg existing = orgMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "组织不存在：" + id);
        }
        if (org == null || org.getOrgName() == null || org.getOrgName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "组织名称不能为空");
        }
        String name = org.getOrgName().trim();
        Long dup = orgMapper.selectCount(new QueryWrapper<SysOrg>()
                .eq("org_name", name).ne("id", id));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "组织名称已存在");
        }
        int orgType = org.getOrgType() == null ? existing.getOrgType() : org.getOrgType();
        validateOrgType(orgType);
        long parentId = org.getParentId() == null ? 0L : org.getParentId();
        if (parentId == id) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "上级组织不能是自身");
        }
        if (parentId != 0L) {
            requireParent(parentId);
            if (descendants(id).contains(parentId)) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "上级组织不能是自身的下级组织");
            }
        }
        existing.setOrgName(name);
        existing.setOrgType(orgType);
        existing.setParentId(parentId);
        if (org.getSortNo() != null) {
            existing.setSortNo(org.getSortNo());
        }
        if (org.getStatus() != null) {
            existing.setStatus(org.getStatus());
        }
        orgMapper.updateById(existing);
        return existing;
    }

    public void delete(long id) {
        SysOrg existing = orgMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "组织不存在：" + id);
        }
        Long children = orgMapper.selectCount(new QueryWrapper<SysOrg>().eq("parent_id", id));
        if (children != null && children > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该组织下仍有下级组织，请先处理下级组织");
        }
        Long users = userMapper.selectCount(new QueryWrapper<SysUser>().eq("org_id", id));
        if (users != null && users > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该组织下仍有用户，不能删除");
        }
        Long steps = stepMapper.selectCount(new QueryWrapper<BizItemStep>().eq("handler_org_id", id));
        if (steps != null && steps > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该组织被流程节点引用，不能删除");
        }
        Long scopes = userRoleMapper.selectCount(new QueryWrapper<SysUserRole>().eq("org_id", id));
        if (scopes != null && scopes > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该组织被用户角色范围引用，不能删除");
        }
        orgMapper.deleteById(id);
    }

    private void validateOrgType(int orgType) {
        if (orgType != 1 && orgType != 2) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "组织类型仅支持 1学院 / 2职能部门");
        }
    }

    private void requireParent(long parentId) {
        SysOrg parent = orgMapper.selectById(parentId);
        if (parent == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "上级组织不存在：" + parentId);
        }
    }

    /** 指定组织及其全部下级组织 ID（含自身）。 */
    private Set<Long> descendants(long orgId) {
        List<SysOrg> orgs = orgMapper.selectList(null);
        Map<Long, List<Long>> children = new HashMap<>();
        if (orgs != null) {
            for (SysOrg org : orgs) {
                if (org.getId() == null) {
                    continue;
                }
                long parent = org.getParentId() == null ? 0L : org.getParentId();
                children.computeIfAbsent(parent, key -> new ArrayList<>()).add(org.getId());
            }
        }
        Set<Long> result = new HashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(orgId);
        result.add(orgId);
        while (!queue.isEmpty()) {
            Long current = queue.poll();
            for (Long child : children.getOrDefault(current, List.of())) {
                if (result.add(child)) {
                    queue.add(child);
                }
            }
        }
        return result;
    }
}
