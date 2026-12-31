package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysMenu;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysRole;
import com.cqust.campus.domain.entity.SysRoleMenu;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.SysUserRole;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysMenuMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysRoleMapper;
import com.cqust.campus.mapper.SysRoleMenuMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.SysUserRoleMapper;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.security.LoginUserSnapshotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * P4-05 用户与权限管理：用户分页与学籍扩展编辑、角色分配、角色菜单分配（保存即生效，
 * 菜单接口每次按角色实时查库）。
 */
@Service
public class AdminRbacService {

    private static final Logger log = LoggerFactory.getLogger(AdminRbacService.class);
    private static final Set<String> BUILTIN_ROLES = Set.of("STUDENT", "STAFF", "ADMIN");
    private static final String PROTECTED_MENU_PERM = "system:user";
    private static final String PROTECTED_MENU_ROUTE = "/system/users";

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysMenuMapper menuMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final PasswordEncoder passwordEncoder;
    private final LoginUserSnapshotService snapshotService;
    private final AuthService authService;
    private final SysOrgMapper orgMapper;
    private final BizItemStepMapper stepMapper;

    public AdminRbacService(SysUserMapper userMapper,
                            SysRoleMapper roleMapper,
                            SysUserRoleMapper userRoleMapper,
                            SysMenuMapper menuMapper,
                            SysRoleMenuMapper roleMenuMapper,
                            PasswordEncoder passwordEncoder,
                            LoginUserSnapshotService snapshotService,
                            AuthService authService,
                            SysOrgMapper orgMapper,
                            BizItemStepMapper stepMapper) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.menuMapper = menuMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.passwordEncoder = passwordEncoder;
        this.snapshotService = snapshotService;
        this.authService = authService;
        this.orgMapper = orgMapper;
        this.stepMapper = stepMapper;
    }

    /**
     * 新建账号（P4-05 扩展）：学号/工号至少其一，初始密码默认 Campus@2026，角色必选。
     */
    public Map<String, Object> createUser(Map<String, Object> payload) {
        String studentNo = text(payload, "studentNo");
        String workNo = text(payload, "workNo");
        String realName = text(payload, "realName");
        if (studentNo == null && workNo == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "学号与工号至少填写一个");
        }
        if (realName == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "姓名不能为空");
        }
        if (studentNo != null) {
            Long exists = userMapper.selectCount(new QueryWrapper<SysUser>().eq("student_no", studentNo));
            if (exists != null && exists > 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "学号已存在：" + studentNo);
            }
        }
        if (workNo != null) {
            Long exists = userMapper.selectCount(new QueryWrapper<SysUser>().eq("work_no", workNo));
            if (exists != null && exists > 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "工号已存在：" + workNo);
            }
        }
        List<Long> roleIds = roleIdsOf(payload);
        if (roleIds.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少选择一个角色");
        }
        if (roleMapper.selectBatchIds(roleIds).size() != roleIds.size()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "存在无效角色ID");
        }
        String initialPassword = text(payload, "password");
        if (initialPassword == null) {
            initialPassword = "Campus@2026";
        }
        if (initialPassword.length() < 6) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "初始密码至少 6 位");
        }

        SysUser user = new SysUser();
        user.setStudentNo(studentNo);
        user.setWorkNo(workNo);
        user.setRealName(realName);
        user.setPasswordHash(passwordEncoder.encode(initialPassword));
        user.setMajor(text(payload, "major"));
        user.setGrade(text(payload, "grade"));
        user.setClassName(text(payload, "className"));
        user.setStudentStatus(text(payload, "studentStatus"));
        user.setPhone(text(payload, "phone"));
        user.setEmail(text(payload, "email"));
        String enrollmentYear = text(payload, "enrollmentYear");
        if (enrollmentYear != null) {
            user.setEnrollmentYear(parseInt(enrollmentYear, "入学年份"));
        }
        String difficultyLevel = text(payload, "difficultyLevel");
        if (difficultyLevel != null) {
            int level = parseInt(difficultyLevel, "困难等级");
            if (level < 0 || level > 3) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "困难等级仅支持 0未认定/1一般困难/2困难/3特别困难");
            }
            user.setDifficultyLevel(level);
        }
        String orgId = text(payload, "orgId");
        Long parsedOrgId = null;
        if (orgId != null) {
            parsedOrgId = Long.valueOf(parseInt(orgId, "所属部门"));
            requireOrg(parsedOrgId);
            user.setOrgId(parsedOrgId);
        }
        String counselorId = text(payload, "counselorId");
        if (counselorId != null) {
            Long parsedCounselorId = Long.valueOf(parseInt(counselorId, "辅导员"));
            validateCounselor(parsedCounselorId, parsedOrgId);
            user.setCounselorId(parsedCounselorId);
        }
        user.setStatus(1);
        userMapper.insert(user);
        for (Long roleId : roleIds) {
            SysUserRole relation = new SysUserRole();
            relation.setUserId(user.getId());
            relation.setRoleId(roleId);
            userRoleMapper.insert(relation);
        }
        log.info("账号已创建 id={} account={} roles={}",
                user.getId(), studentNo == null ? workNo : studentNo, roleIds);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", user.getId());
        view.put("account", studentNo == null ? workNo : studentNo);
        view.put("realName", realName);
        view.put("initialPassword", initialPassword);
        return view;
    }

    public Map<String, Object> pageUsers(String keyword, Long roleId, long current, long size) {
        Page<SysUser> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        QueryWrapper<SysUser> query = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            query.and(wrapper -> wrapper.like("student_no", trimmed)
                    .or().like("work_no", trimmed)
                    .or().like("real_name", trimmed));
        }
        if (roleId != null) {
            // E7：用 EXISTS 子查询替代 IN 大列表，避免按角色筛选时加载数千用户 ID
            query.apply("EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id = sys_user.id AND ur.role_id = {0})", roleId);
        }
        query.orderByAsc("id");
        Page<SysUser> result = userMapper.selectPage(page, query);

        List<Long> ids = result.getRecords().stream().map(SysUser::getId).toList();
        Map<Long, List<Map<String, Object>>> rolesByUser = loadRoles(ids);
        List<Long> counselorIds = result.getRecords().stream()
                .map(SysUser::getCounselorId).filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, String> counselorNames = counselorIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(counselorIds).stream()
                .collect(Collectors.toMap(SysUser::getId, this::displayName, (a, b) -> a));
        Map<Long, String> orgNames = orgMapper.selectList(null).stream()
                .filter(org -> org.getId() != null)
                .collect(Collectors.toMap(SysOrg::getId, SysOrg::getOrgName, (a, b) -> a));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (SysUser user : result.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", user.getId());
            row.put("studentNo", user.getStudentNo());
            row.put("workNo", user.getWorkNo());
            row.put("realName", user.getRealName());
            row.put("gender", user.getGender());
            row.put("phone", user.getPhone());
            row.put("email", user.getEmail());
            row.put("orgId", user.getOrgId());
            row.put("orgName", user.getOrgId() == null ? null : orgNames.get(user.getOrgId()));
            row.put("major", user.getMajor());
            row.put("grade", user.getGrade());
            row.put("className", user.getClassName());
            row.put("enrollmentYear", user.getEnrollmentYear());
            row.put("studentStatus", user.getStudentStatus());
            row.put("difficultyLevel", user.getDifficultyLevel());
            row.put("status", user.getStatus());
            row.put("lastLoginAt", user.getLastLoginAt());
            row.put("roles", rolesByUser.getOrDefault(user.getId(), List.of()));
            row.put("counselorId", user.getCounselorId());
            row.put("counselorName", user.getCounselorId() == null ? null
                    : counselorNames.getOrDefault(user.getCounselorId(), "用户#" + user.getCounselorId()));
            rows.add(row);
        }
        return pageView(rows, result.getTotal(), result.getSize(), result.getCurrent());
    }

    public void updateUser(long id, Map<String, String> payload) {
        SysUser existing = requireUser(id);
        Map<String, String> body = payload == null ? Map.of() : payload;
        UpdateWrapper<SysUser> update = new UpdateWrapper<SysUser>().eq("id", id);
        setIfText(update, body, "realName", "real_name");
        setIfText(update, body, "phone", "phone");
        setIfText(update, body, "email", "email");
        setIfText(update, body, "major", "major");
        setIfText(update, body, "grade", "grade");
        setIfText(update, body, "className", "class_name");
        setIfText(update, body, "studentStatus", "student_status");
        String enrollmentYear = value(body, "enrollmentYear");
        if (enrollmentYear != null) {
            update.set("enrollment_year", parseInt(enrollmentYear, "入学年份"));
        }
        // C4：可清空字段（显式传空串/空值即置空或归零）
        if (body.containsKey("difficultyLevel")) {
            String raw = body.get("difficultyLevel");
            int level = raw == null || raw.isBlank() ? 0 : parseInt(raw, "困难等级");
            if (level < 0 || level > 3) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "困难等级仅支持 0未认定/1一般困难/2困难/3特别困难");
            }
            update.set("difficulty_level", level);
        }
        boolean hasCounselor = body.containsKey("counselorId");
        Long newCounselorId = existing.getCounselorId();
        if (hasCounselor) {
            String raw = body.get("counselorId");
            newCounselorId = raw == null || raw.isBlank() ? null : Long.valueOf(parseInt(raw, "辅导员"));
            update.set("counselor_id", newCounselorId);
        }
        boolean hasOrg = body.containsKey("orgId");
        Long newOrgId = existing.getOrgId();
        if (hasOrg) {
            String raw = body.get("orgId");
            newOrgId = raw == null || raw.isBlank() ? null : Long.valueOf(parseInt(raw, "所属部门"));
            if (newOrgId != null) {
                requireOrg(newOrgId);
            }
            update.set("org_id", newOrgId);
        }
        if ((hasCounselor || hasOrg) && newCounselorId != null) {
            validateCounselor(newCounselorId, newOrgId);
        }
        Integer newStatus = null;
        String status = value(body, "status");
        if (status != null) {
            newStatus = parseInt(status, "账号状态");
            if (newStatus == 0) {
                Long currentUserId = SecurityUtils.userIdOrNull();
                if (currentUserId != null && currentUserId == id) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "不能停用自己的账号");
                }
            }
            update.set("status", newStatus);
        }
        update.set("updated_at", LocalDateTime.now());
        userMapper.update(null, update);
        // 档案字段（部门/年级/困难等级）与账号状态都会进入登录快照，变更后立即失效
        snapshotService.invalidateAll();
        if (newStatus != null && newStatus == 0
                && (existing.getStatus() == null || existing.getStatus() != 0)) {
            // 停用账号：吊销其全部登录令牌，未过期的也立即失效
            int revoked = authService.revokeOtherTokens(id, null);
            log.info("账号已停用并吊销令牌 userId={} revoked={}", id, revoked);
        }
        log.info("用户信息已更新 userId={}", id);
    }

    private void setIfText(UpdateWrapper<SysUser> update, Map<String, String> body, String key, String column) {
        String value = value(body, key);
        if (value != null) {
            update.set(column, value);
        }
    }

    private void requireOrg(Long orgId) {
        SysOrg org = orgMapper.selectById(orgId);
        if (org == null || org.getStatus() == null || org.getStatus() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "所属部门不存在或已停用");
        }
    }

    /**
     * C5：辅导员必须为启用状态的 STAFF 业务教师，且与学生同学院（学生未设置学院时放行）。
     */
    private void validateCounselor(Long counselorId, Long studentOrgId) {
        SysUser counselor = userMapper.selectById(counselorId);
        if (counselor == null || counselor.getStatus() == null || counselor.getStatus() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "指定的辅导员不存在或已停用");
        }
        Long staffRoleId = roleMapper.selectIdByCode("STAFF");
        if (staffRoleId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "系统未配置 STAFF 角色，无法指定辅导员");
        }
        Long isStaff = userRoleMapper.selectCount(new QueryWrapper<SysUserRole>()
                .eq("user_id", counselorId)
                .eq("role_id", staffRoleId));
        if (isStaff == null || isStaff == 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "指定的辅导员必须拥有业务教师（STAFF）角色");
        }
        if (studentOrgId != null
                && (counselor.getOrgId() == null || !counselor.getOrgId().equals(studentOrgId))) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "辅导员须与学生同属一个学院");
        }
    }

    public void assignUserRoles(long userId, List<Long> roleIds) {
        List<Map<String, Object>> assignments = new ArrayList<>();
        if (roleIds != null) {
            for (Long roleId : roleIds) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("roleId", roleId);
                item.put("orgId", null);
                assignments.add(item);
            }
        }
        assignUserRolesScoped(userId, assignments);
    }

    /**
     * D3 多角色 + 组织范围分配：同一账号可同时拥有多个角色，每个角色可限定适用范围（orgId 为空=全局）。
     * 含 D6 自锁保护：不能移除自己的管理员角色、不能移除系统唯一管理员。
     */
    public void assignUserRolesScoped(long userId, List<Map<String, Object>> assignments) {
        requireUser(userId);
        if (assignments == null || assignments.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少分配一个角色");
        }
        Map<Long, Long> roleScopes = new LinkedHashMap<>();
        for (Map<String, Object> assignment : assignments) {
            if (assignment == null) {
                continue;
            }
            Long roleId = toLong(assignment.get("roleId"), "角色ID");
            if (roleId == null) {
                continue;
            }
            if (roleScopes.containsKey(roleId)) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "同一角色只能分配一次");
            }
            Long orgId = toLong(assignment.get("orgId"), "角色范围组织");
            if (orgId != null) {
                SysOrg org = orgMapper.selectById(orgId);
                if (org == null || org.getStatus() == null || org.getStatus() != 1) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "角色范围组织不存在或已停用：" + orgId);
                }
            }
            SysRole role = roleMapper.selectById(roleId);
            if (role == null || role.getStatus() == null || role.getStatus() != 1) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "存在无效或已停用的角色ID：" + roleId);
            }
            roleScopes.put(roleId, orgId);
        }
        if (roleScopes.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少分配一个角色");
        }
        Long adminRoleId = roleMapper.selectIdByCode("ADMIN");
        List<SysUserRole> existing = userRoleMapper.selectList(new QueryWrapper<SysUserRole>()
                .eq("user_id", userId));
        boolean hadAdmin = adminRoleId != null && existing != null
                && existing.stream().anyMatch(relation -> adminRoleId.equals(relation.getRoleId()));
        boolean keepsAdmin = adminRoleId != null && roleScopes.containsKey(adminRoleId);
        if (hadAdmin && !keepsAdmin) {
            Long currentUserId = SecurityUtils.userIdOrNull();
            if (currentUserId != null && currentUserId == userId) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "不能移除自己的管理员角色");
            }
            Long otherAdmins = userRoleMapper.selectCount(new QueryWrapper<SysUserRole>()
                    .eq("role_id", adminRoleId)
                    .ne("user_id", userId));
            if (otherAdmins == null || otherAdmins == 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "系统至少保留一名管理员，不能移除唯一 ADMIN");
            }
        }
        userRoleMapper.delete(new QueryWrapper<SysUserRole>().eq("user_id", userId));
        for (Map.Entry<Long, Long> entry : roleScopes.entrySet()) {
            SysUserRole relation = new SysUserRole();
            relation.setUserId(userId);
            relation.setRoleId(entry.getKey());
            relation.setOrgId(entry.getValue());
            userRoleMapper.insert(relation);
        }
        snapshotService.invalidateAll();
        log.info("用户角色已更新 userId={} assignments={}", userId, roleScopes);
    }

    /**
     * 辅导员候选：STAFF 角色用户。
     */
    public List<Map<String, Object>> staffs() {
        Long staffRoleId = roleMapper.selectList(new QueryWrapper<SysRole>()
                        .eq("role_code", "STAFF"))
                .stream().map(SysRole::getId).findFirst().orElse(null);
        if (staffRoleId == null) {
            return List.of();
        }
        List<Long> userIds = userRoleMapper.selectList(new QueryWrapper<SysUserRole>()
                        .eq("role_id", staffRoleId))
                .stream().map(SysUserRole::getUserId).toList();
        if (userIds.isEmpty()) {
            return List.of();
        }
        return userMapper.selectBatchIds(userIds).stream().map(user -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", user.getId());
            item.put("realName", user.getRealName());
            item.put("workNo", user.getWorkNo());
            return item;
        }).toList();
    }

    public List<Map<String, Object>> roles() {
        return roleMapper.selectList(new QueryWrapper<SysRole>().orderByAsc("id"))
                .stream().map(this::roleView).toList();
    }

    private Map<String, Object> roleView(SysRole role) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", role.getId());
        item.put("roleCode", role.getRoleCode());
        item.put("roleName", role.getRoleName());
        item.put("remark", role.getRemark());
        item.put("status", role.getStatus());
        item.put("builtin", BUILTIN_ROLES.contains(role.getRoleCode()));
        return item;
    }

    /** D1 新增角色：编码唯一且为 2-32 位大写字母/数字/下划线。 */
    public Map<String, Object> createRole(Map<String, Object> payload) {
        String roleCode = upper(text(payload, "roleCode"));
        String roleName = text(payload, "roleName");
        if (roleCode == null || !roleCode.matches("^[A-Z][A-Z0-9_]{1,31}$")) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "角色编码需为 2-32 位大写字母、数字或下划线，且以字母开头");
        }
        if (roleName == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "角色名称不能为空");
        }
        Long exists = roleMapper.selectCount(new QueryWrapper<SysRole>().eq("role_code", roleCode));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "角色编码已存在：" + roleCode);
        }
        SysRole role = new SysRole();
        role.setRoleCode(roleCode);
        role.setRoleName(roleName);
        role.setRemark(text(payload, "remark"));
        role.setStatus(parseFlag(payload == null ? null : payload.get("status"), 1, "角色状态"));
        roleMapper.insert(role);
        snapshotService.invalidateAll();
        log.info("角色已创建 id={} code={}", role.getId(), roleCode);
        return roleView(role);
    }

    /** D1 编辑角色：内置角色编码不可改，ADMIN 不可停用。 */
    public Map<String, Object> updateRole(long id, Map<String, Object> payload) {
        SysRole existing = requireRole(id);
        String roleCode = upper(text(payload, "roleCode"));
        if (roleCode != null && !roleCode.equals(existing.getRoleCode())) {
            if (BUILTIN_ROLES.contains(existing.getRoleCode())) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "内置角色编码不可修改");
            }
            if (!roleCode.matches("^[A-Z][A-Z0-9_]{1,31}$")) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "角色编码需为 2-32 位大写字母、数字或下划线，且以字母开头");
            }
            Long dup = roleMapper.selectCount(new QueryWrapper<SysRole>()
                    .eq("role_code", roleCode).ne("id", id));
            if (dup != null && dup > 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "角色编码已存在：" + roleCode);
            }
            existing.setRoleCode(roleCode);
        }
        String roleName = text(payload, "roleName");
        if (roleName != null) {
            existing.setRoleName(roleName);
        }
        if (payload != null && payload.containsKey("remark")) {
            existing.setRemark(text(payload, "remark"));
        }
        if (payload != null && payload.containsKey("status")) {
            int status = parseFlag(payload.get("status"), existing.getStatus() == null ? 1 : existing.getStatus(), "角色状态");
            if ("ADMIN".equals(existing.getRoleCode()) && status == 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "内置管理员角色不可停用");
            }
            existing.setStatus(status);
        }
        roleMapper.updateById(existing);
        snapshotService.invalidateAll();
        log.info("角色已更新 id={}", id);
        return roleView(existing);
    }

    /** D1 删除角色：内置角色/已分配用户/被流程节点引用时禁止。 */
    public void deleteRole(long id) {
        SysRole existing = requireRole(id);
        if (BUILTIN_ROLES.contains(existing.getRoleCode())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "内置角色不可删除");
        }
        Long users = userRoleMapper.selectCount(new QueryWrapper<SysUserRole>().eq("role_id", id));
        if (users != null && users > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该角色已分配给用户，请先取消分配");
        }
        Long steps = stepMapper.selectCount(new QueryWrapper<BizItemStep>().eq("handler_role_id", id));
        if (steps != null && steps > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该角色被流程节点引用，不能删除");
        }
        roleMenuMapper.delete(new QueryWrapper<SysRoleMenu>().eq("role_id", id));
        roleMapper.deleteById(id);
        snapshotService.invalidateAll();
        log.info("角色已删除 id={} code={}", id, existing.getRoleCode());
    }

    public List<Map<String, Object>> menuTree() {
        List<SysMenu> menus = menuMapper.selectList(new QueryWrapper<SysMenu>()
                .orderByAsc("sort_no").orderByAsc("id"));
        Map<Long, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (SysMenu menu : menus) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", menu.getId());
            node.put("parentId", menu.getParentId());
            node.put("menuName", menu.getMenuName());
            node.put("menuType", menu.getMenuType());
            node.put("path", menu.getRoutePath());
            node.put("routePath", menu.getRoutePath());
            node.put("component", menu.getComponent());
            node.put("icon", menu.getIcon());
            node.put("perms", menu.getPermCode());
            node.put("permCode", menu.getPermCode());
            node.put("sortNo", menu.getSortNo());
            node.put("visible", menu.getVisible());
            node.put("status", menu.getStatus());
            node.put("protected", isProtectedMenu(menu));
            node.put("children", new ArrayList<Map<String, Object>>());
            nodes.put(menu.getId(), node);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> node : nodes.values()) {
            Object parentId = node.get("parentId");
            Long parent = parentId == null ? 0L : ((Number) parentId).longValue();
            Map<String, Object> parentNode = nodes.get(parent);
            if (parent == 0L || parentNode == null) {
                roots.add(node);
            } else {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parentNode.get("children");
                children.add(node);
            }
        }
        return roots;
    }

    private Map<String, Object> menuView(SysMenu menu) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", menu.getId());
        node.put("parentId", menu.getParentId());
        node.put("menuName", menu.getMenuName());
        node.put("menuType", menu.getMenuType());
        node.put("routePath", menu.getRoutePath());
        node.put("path", menu.getRoutePath());
        node.put("component", menu.getComponent());
        node.put("icon", menu.getIcon());
        node.put("permCode", menu.getPermCode());
        node.put("perms", menu.getPermCode());
        node.put("sortNo", menu.getSortNo());
        node.put("visible", menu.getVisible());
        node.put("status", menu.getStatus());
        node.put("protected", isProtectedMenu(menu));
        return node;
    }

    /** D1 新增菜单：名称/路由必填，路由与权限标识唯一，上级菜单必须存在。 */
    public Map<String, Object> createMenu(Map<String, Object> payload) {
        String menuName = text(payload, "menuName");
        String routePath = textAny(payload, "routePath", "path");
        if (menuName == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "菜单名称不能为空");
        }
        if (routePath == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "路由路径不能为空");
        }
        Long dupRoute = menuMapper.selectCount(new QueryWrapper<SysMenu>().eq("route_path", routePath));
        if (dupRoute != null && dupRoute > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "路由路径已存在：" + routePath);
        }
        String permCode = textAny(payload, "permCode", "perms");
        if (permCode != null) {
            Long dupPerm = menuMapper.selectCount(new QueryWrapper<SysMenu>().eq("perm_code", permCode));
            if (dupPerm != null && dupPerm > 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "权限标识已存在：" + permCode);
            }
        }
        long parentId = parseLong(payload == null ? null : payload.get("parentId"), 0L, "上级菜单");
        if (parentId != 0L && menuMapper.selectById(parentId) == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "上级菜单不存在：" + parentId);
        }
        SysMenu menu = new SysMenu();
        menu.setParentId(parentId);
        menu.setMenuName(menuName);
        menu.setRoutePath(routePath);
        menu.setComponent(text(payload, "component"));
        menu.setIcon(text(payload, "icon"));
        menu.setMenuType(normalizeMenuType(text(payload, "menuType")));
        menu.setPermCode(permCode);
        menu.setSortNo((int) parseLong(payload == null ? null : payload.get("sortNo"), 0L, "排序号"));
        menu.setVisible(parseFlag(payload == null ? null : payload.get("visible"), 1, "是否可见"));
        menu.setStatus(parseFlag(payload == null ? null : payload.get("status"), 1, "菜单状态"));
        menuMapper.insert(menu);
        snapshotService.invalidateAll();
        log.info("菜单已创建 id={} name={} perm={}", menu.getId(), menuName, permCode);
        return menuView(menu);
    }

    /** D1 编辑菜单：防环；“用户与权限”菜单受保护（仅允许改名/图标/排序）。 */
    public Map<String, Object> updateMenu(long id, Map<String, Object> payload) {
        SysMenu existing = requireMenu(id);
        boolean protectedMenu = isProtectedMenu(existing);
        Map<String, Object> body = payload == null ? Map.of() : payload;
        String menuName = text(body, "menuName");
        if (menuName == null) {
            menuName = existing.getMenuName();
        }
        boolean hasRoute = body.containsKey("routePath") || body.containsKey("path");
        String routePath = hasRoute ? textAny(body, "routePath", "path") : existing.getRoutePath();
        if (routePath == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "路由路径不能为空");
        }
        boolean hasPerm = body.containsKey("permCode") || body.containsKey("perms");
        String permCode = hasPerm ? textAny(body, "permCode", "perms") : existing.getPermCode();
        String menuType = body.containsKey("menuType")
                ? normalizeMenuType(text(body, "menuType")) : existing.getMenuType();
        long parentId = body.containsKey("parentId")
                ? parseLong(body.get("parentId"), 0L, "上级菜单")
                : (existing.getParentId() == null ? 0L : existing.getParentId());
        int visible = body.containsKey("visible")
                ? parseFlag(body.get("visible"), existing.getVisible() == null ? 1 : existing.getVisible(), "是否可见")
                : (existing.getVisible() == null ? 1 : existing.getVisible());
        int status = body.containsKey("status")
                ? parseFlag(body.get("status"), existing.getStatus() == null ? 1 : existing.getStatus(), "菜单状态")
                : (existing.getStatus() == null ? 1 : existing.getStatus());
        String component = body.containsKey("component") ? text(body, "component") : existing.getComponent();
        String icon = body.containsKey("icon") ? text(body, "icon") : existing.getIcon();
        int sortNo = body.containsKey("sortNo")
                ? (int) parseLong(body.get("sortNo"), existing.getSortNo() == null ? 0 : existing.getSortNo(), "排序号")
                : (existing.getSortNo() == null ? 0 : existing.getSortNo());

        if (protectedMenu) {
            boolean changed = parentId != (existing.getParentId() == null ? 0L : existing.getParentId())
                    || !Objects.equals(routePath, existing.getRoutePath())
                    || !Objects.equals(permCode, existing.getPermCode())
                    || !Objects.equals(menuType, existing.getMenuType())
                    || visible != 1 || status != 1;
            if (changed) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "“用户与权限”菜单受保护，仅允许修改名称、图标与排序");
            }
        } else {
            if (!Objects.equals(routePath, existing.getRoutePath())) {
                Long dupRoute = menuMapper.selectCount(new QueryWrapper<SysMenu>()
                        .eq("route_path", routePath).ne("id", id));
                if (dupRoute != null && dupRoute > 0) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "路由路径已存在：" + routePath);
                }
            }
            if (permCode != null && !Objects.equals(permCode, existing.getPermCode())) {
                Long dupPerm = menuMapper.selectCount(new QueryWrapper<SysMenu>()
                        .eq("perm_code", permCode).ne("id", id));
                if (dupPerm != null && dupPerm > 0) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "权限标识已存在：" + permCode);
                }
            }
            if (parentId != 0L) {
                if (parentId == id) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "上级菜单不能是自身");
                }
                if (menuMapper.selectById(parentId) == null) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "上级菜单不存在：" + parentId);
                }
                if (menuDescendants(id).contains(parentId)) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR, "上级菜单不能是自身的下级菜单");
                }
            }
        }
        existing.setParentId(parentId);
        existing.setMenuName(menuName);
        existing.setRoutePath(routePath);
        existing.setComponent(component);
        existing.setIcon(icon);
        existing.setMenuType(menuType);
        existing.setPermCode(permCode);
        existing.setSortNo(sortNo);
        existing.setVisible(visible);
        existing.setStatus(status);
        menuMapper.updateById(existing);
        snapshotService.invalidateAll();
        log.info("菜单已更新 id={} name={}", id, menuName);
        return menuView(existing);
    }

    /** D1 删除菜单：受保护菜单/存在下级/已分配给角色时禁止。 */
    public void deleteMenu(long id) {
        SysMenu existing = requireMenu(id);
        if (isProtectedMenu(existing)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "“用户与权限”菜单受保护，不可删除");
        }
        Long children = menuMapper.selectCount(new QueryWrapper<SysMenu>().eq("parent_id", id));
        if (children != null && children > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该菜单存在下级菜单，请先处理下级菜单");
        }
        Long bound = roleMenuMapper.selectCount(new QueryWrapper<SysRoleMenu>().eq("menu_id", id));
        if (bound != null && bound > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该菜单已分配给角色，请先取消角色分配");
        }
        menuMapper.deleteById(id);
        snapshotService.invalidateAll();
        log.info("菜单已删除 id={} name={}", id, existing.getMenuName());
    }

    public List<Long> roleMenuIds(long roleId) {
        requireRole(roleId);
        return roleMenuMapper.selectList(new QueryWrapper<SysRoleMenu>().eq("role_id", roleId))
                .stream().map(SysRoleMenu::getMenuId).toList();
    }

    public void assignRoleMenus(long roleId, List<Long> menuIds) {
        SysRole role = requireRole(roleId);
        List<Long> target = menuIds == null ? List.of() : menuIds.stream().distinct().toList();
        if (!target.isEmpty()) {
            List<SysMenu> menus = menuMapper.selectBatchIds(target);
            if (menus.size() != target.size()) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "存在无效菜单ID");
            }
        }
        // D6 自锁保护：内置管理员角色必须保留“用户与权限”菜单权限，防止把管理员锁在系统外
        if ("ADMIN".equals(role.getRoleCode())) {
            List<SysMenu> protectedMenus = menuMapper.selectList(new QueryWrapper<SysMenu>()
                    .eq("perm_code", PROTECTED_MENU_PERM));
            if (!protectedMenus.isEmpty() && !target.contains(protectedMenus.get(0).getId())) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "管理员角色必须保留“用户与权限”菜单权限");
            }
        }
        roleMenuMapper.delete(new QueryWrapper<SysRoleMenu>().eq("role_id", roleId));
        for (Long menuId : target) {
            SysRoleMenu relation = new SysRoleMenu();
            relation.setRoleId(roleId);
            relation.setMenuId(menuId);
            roleMenuMapper.insert(relation);
        }
        snapshotService.invalidateAll();
        log.info("角色菜单已更新 roleId={} menus={}", roleId, target.size());
    }

    private Map<Long, List<Map<String, Object>>> loadRoles(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        List<SysUserRole> relations = userRoleMapper.selectList(new QueryWrapper<SysUserRole>()
                .in("user_id", userIds));
        List<Long> roleIds = relations.stream().map(SysUserRole::getRoleId).distinct().toList();
        Map<Long, SysRole> roleMap = roleIds.isEmpty() ? Map.of()
                : roleMapper.selectBatchIds(roleIds).stream()
                .collect(Collectors.toMap(SysRole::getId, role -> role, (a, b) -> a));
        Map<Long, String> orgNames = orgMapper.selectList(null).stream()
                .filter(org -> org.getId() != null)
                .collect(Collectors.toMap(SysOrg::getId, SysOrg::getOrgName, (a, b) -> a));
        Map<Long, List<Map<String, Object>>> result = new LinkedHashMap<>();
        for (SysUserRole relation : relations) {
            SysRole role = roleMap.get(relation.getRoleId());
            if (role == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", role.getId());
            view.put("roleCode", role.getRoleCode());
            view.put("roleName", role.getRoleName());
            view.put("orgId", relation.getOrgId());
            view.put("orgName", relation.getOrgId() == null ? null : orgNames.get(relation.getOrgId()));
            result.computeIfAbsent(relation.getUserId(), key -> new ArrayList<>()).add(view);
        }
        return result;
    }

    private Map<String, Object> pageView(List<Map<String, Object>> rows, long total,
                                         long size, long current) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", total);
        view.put("size", size);
        view.put("current", current);
        return view;
    }

    private String displayName(SysUser user) {
        if (user.getRealName() != null && !user.getRealName().isBlank()) {
            return user.getRealName();
        }
        if (user.getStudentNo() != null) {
            return user.getStudentNo();
        }
        if (user.getWorkNo() != null) {
            return user.getWorkNo();
        }
        return "用户#" + user.getId();
    }

    private SysUser requireUser(long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在：" + id);
        }
        return user;
    }

    private SysRole requireRole(long id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "角色不存在：" + id);
        }
        return role;
    }

    private String value(Map<String, String> payload, String key) {
        if (payload == null) {
            return null;
        }
        String value = payload.get(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String text(Map<String, Object> payload, String key) {
        if (payload == null) {
            return null;
        }
        Object value = payload.get(key);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    @SuppressWarnings("unchecked")
    private List<Long> roleIdsOf(Map<String, Object> payload) {
        Object raw = payload == null ? null : payload.get("roleIds");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        // E8：非数字值返回参数错误而不是 ClassCastException(500)
        List<Long> result = new ArrayList<>();
        for (Object value : list) {
            Long id = toLong(value, "角色ID");
            if (id != null && !result.contains(id)) {
                result.add(id);
            }
        }
        return result;
    }

    private Integer parseInt(String value, String label) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, label + "格式不正确");
        }
    }

    private String textAny(Map<String, Object> payload, String key1, String key2) {
        String value = text(payload, key1);
        return value != null ? value : text(payload, key2);
    }

    private String upper(String value) {
        return value == null ? null : value.toUpperCase();
    }

    private Long toLong(Object raw, String label) {
        if (raw == null || String.valueOf(raw).isBlank()) {
            return null;
        }
        if (raw instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, label + "格式不正确");
        }
    }

    private long parseLong(Object raw, long defaultValue, String label) {
        Long value = toLong(raw, label);
        return value == null ? defaultValue : value;
    }

    private int parseFlag(Object raw, int defaultValue, String label) {
        Long value = toLong(raw, label);
        if (value == null) {
            return defaultValue;
        }
        if (value != 0L && value != 1L) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, label + "仅支持 0 或 1");
        }
        return value.intValue();
    }

    private String normalizeMenuType(String menuType) {
        if (menuType == null) {
            return "C";
        }
        String upper = menuType.toUpperCase();
        if (!"M".equals(upper) && !"C".equals(upper)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "菜单类型仅支持 M目录 / C菜单");
        }
        return upper;
    }

    private boolean isProtectedMenu(SysMenu menu) {
        return menu != null && (PROTECTED_MENU_PERM.equals(menu.getPermCode())
                || PROTECTED_MENU_ROUTE.equals(menu.getRoutePath()));
    }

    private SysMenu requireMenu(long id) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜单不存在：" + id);
        }
        return menu;
    }

    /** 指定菜单及其全部下级菜单 ID（含自身）。 */
    private Set<Long> menuDescendants(long menuId) {
        List<SysMenu> menus = menuMapper.selectList(null);
        Map<Long, List<Long>> children = new LinkedHashMap<>();
        if (menus != null) {
            for (SysMenu menu : menus) {
                if (menu.getId() == null) {
                    continue;
                }
                long parent = menu.getParentId() == null ? 0L : menu.getParentId();
                children.computeIfAbsent(parent, key -> new ArrayList<>()).add(menu.getId());
            }
        }
        Set<Long> result = new LinkedHashSet<>();
        result.add(menuId);
        List<Long> queue = new ArrayList<>();
        queue.add(menuId);
        for (int i = 0; i < queue.size(); i++) {
            for (Long child : children.getOrDefault(queue.get(i), List.of())) {
                if (result.add(child)) {
                    queue.add(child);
                }
            }
        }
        return result;
    }
}
