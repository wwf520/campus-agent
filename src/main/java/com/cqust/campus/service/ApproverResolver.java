package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysRole;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.SysUserRole;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysRoleMapper;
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
 * 审批人目录：按节点处理人配置（部门/角色/成员/申请人辅导员/系统自动）统一解析审批权限与展示名称。
 * 部门类型支持子部门；角色类型支持全局（org_id 为空）或限定组织范围；成员类型精确匹配。
 */
@Service
public class ApproverResolver {

    public static final int HANDLER_ORG = 1;
    public static final int HANDLER_ROLE = 2;
    public static final int HANDLER_USER = 3;
    public static final int HANDLER_COUNSELOR = 4;
    public static final int HANDLER_SYSTEM = 5;

    public static final int STEP_START = 1;
    public static final int STEP_APPROVE = 2;
    public static final int STEP_SYSTEM = 3;

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMapper roleMapper;
    private final SysOrgMapper orgMapper;

    public ApproverResolver(SysUserMapper userMapper,
                            SysUserRoleMapper userRoleMapper,
                            SysRoleMapper roleMapper,
                            SysOrgMapper orgMapper) {
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.orgMapper = orgMapper;
    }

    /** 发起节点（提交申请）不走审批。 */
    public static boolean isInitiatorNode(BizItemStep step) {
        return step != null && step.getStepType() != null && step.getStepType() == STEP_START;
    }

    /** 节点处理人类型；历史缺省数据按原配置推导（有承办部门=部门，否则=申请人辅导员）。 */
    public static int handlerTypeOf(BizItemStep step) {
        if (step == null) {
            return HANDLER_COUNSELOR;
        }
        if (step.getHandlerType() != null) {
            return step.getHandlerType();
        }
        return step.getHandlerOrgId() != null ? HANDLER_ORG : HANDLER_COUNSELOR;
    }

    /** 指定组织及其全部下级组织 ID 集合（供待办 SQL 条件与审批匹配共用）。 */
    public Set<Long> orgSubtreeIds(Long orgId) {
        return orgWithDescendants(orgId);
    }

    /** 指定组织及其全部上级组织 ID（含自身）：用于“节点承办部门是本人所在组织或其上级”判断。 */
    public List<Long> ancestorOrgIds(Long orgId) {
        List<Long> result = new ArrayList<>();
        if (orgId == null) {
            return result;
        }
        List<SysOrg> orgs = orgMapper.selectList(null);
        Map<Long, Long> parentMap = new HashMap<>();
        if (orgs != null) {
            for (SysOrg org : orgs) {
                if (org.getId() != null) {
                    parentMap.put(org.getId(), org.getParentId() == null ? 0L : org.getParentId());
                }
            }
        }
        Long current = orgId;
        Set<Long> seen = new HashSet<>();
        while (current != null && current != 0L && seen.add(current)) {
            result.add(current);
            current = parentMap.get(current);
        }
        if (result.isEmpty()) {
            result.add(orgId);
        }
        return result;
    }

    /** 用户的全部角色关联（含组织范围）。 */
    public List<SysUserRole> roleRelations(long userId) {
        List<SysUserRole> relations = userRoleMapper.selectList(new QueryWrapper<SysUserRole>()
                .eq("user_id", userId));
        return relations == null ? List.of() : relations;
    }

    /** 是否具有 STAFF（业务教师）角色。 */
    public boolean isStaff(long userId) {
        Long staffRoleId = roleId("STAFF");
        if (staffRoleId == null) {
            return false;
        }
        Long count = userRoleMapper.selectCount(new QueryWrapper<SysUserRole>()
                .eq("user_id", userId)
                .eq("role_id", staffRoleId));
        return count != null && count > 0;
    }

    /** 是否为指定部门（含其子部门）的业务教师（STAFF 角色且所属部门在组织子树内；学生账号即使部门相同也不算）。 */
    public boolean isOrgStaff(long userId, Long orgId) {
        if (orgId == null) {
            return false;
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null || user.getOrgId() == null) {
            return false;
        }
        if (!orgWithDescendants(orgId).contains(user.getOrgId())) {
            return false;
        }
        return isStaff(userId);
    }

    /** 指定部门（含子部门）下启用状态的业务教师姓名列表。 */
    public List<String> orgStaffNames(Long orgId) {
        if (orgId == null) {
            return List.of();
        }
        Set<Long> orgIds = orgWithDescendants(orgId);
        if (orgIds.isEmpty()) {
            return List.of();
        }
        List<SysUser> users = userMapper.selectList(new QueryWrapper<SysUser>()
                .in("org_id", orgIds)
                .eq("status", 1)
                .orderByAsc("id"));
        if (users.isEmpty()) {
            return List.of();
        }
        Long staffRoleId = roleId("STAFF");
        Set<Long> staffIds = new HashSet<>();
        if (staffRoleId != null) {
            userRoleMapper.selectList(new QueryWrapper<SysUserRole>()
                            .eq("role_id", staffRoleId)
                            .in("user_id", users.stream().map(SysUser::getId).toList()))
                    .forEach(relation -> staffIds.add(relation.getUserId()));
        }
        return users.stream()
                .filter(user -> staffIds.contains(user.getId()))
                .map(this::displayName)
                .toList();
    }

    /**
     * 角色匹配：用户必须拥有启用状态的目标角色；角色分配 org_id 为空视为全局，
     * 否则要求目标组织落在该角色授权组织（含其子部门）范围内。
     */
    public boolean matchesRole(long userId, Long roleId, Long targetOrgId) {
        if (roleId == null) {
            return false;
        }
        SysRole role = roleMapper.selectById(roleId);
        if (role == null || role.getStatus() == null || role.getStatus() != 1) {
            return false;
        }
        List<SysUserRole> relations = userRoleMapper.selectList(new QueryWrapper<SysUserRole>()
                .eq("user_id", userId)
                .eq("role_id", roleId));
        if (relations == null || relations.isEmpty()) {
            return false;
        }
        for (SysUserRole relation : relations) {
            if (relation.getOrgId() == null) {
                return true;
            }
            if (targetOrgId != null && orgWithDescendants(relation.getOrgId()).contains(targetOrgId)) {
                return true;
            }
        }
        return false;
    }

    /** 按当前节点的处理人配置判断操作人是否可处理（管理员另行放行）。 */
    public boolean canHandleStep(BizItemStep step, long operatorId, SysUser applicant) {
        if (step == null) {
            return false;
        }
        return switch (handlerTypeOf(step)) {
            case HANDLER_ORG -> isOrgStaff(operatorId, step.getHandlerOrgId());
            case HANDLER_ROLE -> {
                Long targetOrgId = step.getHandlerOrgId() != null
                        ? step.getHandlerOrgId()
                        : (applicant == null ? null : applicant.getOrgId());
                yield matchesRole(operatorId, step.getHandlerRoleId(), targetOrgId);
            }
            case HANDLER_USER -> step.getHandlerUserId() != null && step.getHandlerUserId() == operatorId;
            case HANDLER_COUNSELOR -> applicant != null
                    && applicant.getCounselorId() != null
                    && applicant.getCounselorId() == operatorId;
            default -> false;
        };
    }

    /** 当前节点处理人的展示文本（用于进度时间线/节点列表）。 */
    public String handlerLabel(BizItemStep step, SysUser applicant) {
        if (step == null) {
            return null;
        }
        return switch (handlerTypeOf(step)) {
            case HANDLER_ORG -> {
                List<String> names = orgStaffNames(step.getHandlerOrgId());
                yield names == null || names.isEmpty() ? null : String.join("、", names);
            }
            case HANDLER_ROLE -> {
                SysRole role = step.getHandlerRoleId() == null ? null : roleMapper.selectById(step.getHandlerRoleId());
                yield role == null ? null : "角色「" + role.getRoleName() + "」";
            }
            case HANDLER_USER -> {
                SysUser user = step.getHandlerUserId() == null ? null : userMapper.selectById(step.getHandlerUserId());
                yield user == null ? null : displayName(user);
            }
            case HANDLER_COUNSELOR -> counselorNameOf(applicant);
            case HANDLER_SYSTEM -> "系统自动";
            default -> null;
        };
    }

    /** 学生的辅导员姓名；未绑定返回 null。 */
    public String counselorName(Long applicantId) {
        if (applicantId == null) {
            return null;
        }
        return counselorNameOf(userMapper.selectById(applicantId));
    }

    private String counselorNameOf(SysUser applicant) {
        if (applicant == null || applicant.getCounselorId() == null) {
            return null;
        }
        SysUser counselor = userMapper.selectById(applicant.getCounselorId());
        return counselor == null ? null : displayName(counselor);
    }

    public String displayName(SysUser user) {
        if (user == null) {
            return null;
        }
        if (user.getRealName() != null && !user.getRealName().isBlank()) {
            return user.getRealName();
        }
        if (user.getWorkNo() != null && !user.getWorkNo().isBlank()) {
            return user.getWorkNo();
        }
        if (user.getStudentNo() != null && !user.getStudentNo().isBlank()) {
            return user.getStudentNo();
        }
        return String.valueOf(user.getId());
    }

    /** 指定组织及其全部下级组织 ID 集合。 */
    private Set<Long> orgWithDescendants(Long orgId) {
        Set<Long> result = new HashSet<>();
        if (orgId == null) {
            return result;
        }
        result.add(orgId);
        List<SysOrg> orgs = orgMapper.selectList(null);
        if (orgs == null || orgs.isEmpty()) {
            return result;
        }
        Map<Long, List<Long>> children = new HashMap<>();
        for (SysOrg org : orgs) {
            if (org.getId() == null) {
                continue;
            }
            Long parent = org.getParentId() == null ? 0L : org.getParentId();
            children.computeIfAbsent(parent, key -> new ArrayList<>()).add(org.getId());
        }
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(orgId);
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

    private Long roleId(String roleCode) {
        List<SysRole> roles = roleMapper.selectList(new QueryWrapper<SysRole>()
                .eq("role_code", roleCode)
                .last("limit 1"));
        return roles.isEmpty() ? null : roles.get(0).getId();
    }
}
