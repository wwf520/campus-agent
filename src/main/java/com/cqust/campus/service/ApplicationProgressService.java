package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizApprovalRecord;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizApprovalRecordMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * P3-09 进度查询：我的办件分页、动态时间线（提交 + 审批记录 + 当前节点 + 截止日期）。
 */
@Service
public class ApplicationProgressService {

    private final BizApplicationMapper applicationMapper;
    private final BizApprovalRecordMapper recordMapper;
    private final BizItemMapper itemMapper;
    private final BizItemStepMapper stepMapper;
    private final SysUserMapper userMapper;
    private final SysOrgMapper orgMapper;
    private final ApplicationWorkflowService workflowService;
    private final ApproverResolver approverResolver;

    public ApplicationProgressService(BizApplicationMapper applicationMapper,
                                      BizApprovalRecordMapper recordMapper,
                                      BizItemMapper itemMapper,
                                      BizItemStepMapper stepMapper,
                                      SysUserMapper userMapper,
                                      SysOrgMapper orgMapper,
                                      ApplicationWorkflowService workflowService,
                                      ApproverResolver approverResolver) {
        this.applicationMapper = applicationMapper;
        this.recordMapper = recordMapper;
        this.itemMapper = itemMapper;
        this.stepMapper = stepMapper;
        this.userMapper = userMapper;
        this.orgMapper = orgMapper;
        this.workflowService = workflowService;
        this.approverResolver = approverResolver;
    }

    public Map<String, Object> pageMy(long userId, Integer status, String keyword,
                                      long current, long size) {
        return pageMy(userId, status, keyword, null, null, null, null, current, size);
    }

    public Map<String, Object> pageMy(long userId, Integer status, String keyword,
                                      Long collegeOrgId, String major, String grade, String className,
                                      long current, long size) {
        QueryWrapper<BizApplication> wrapper = new QueryWrapper<BizApplication>()
                .eq("user_id", userId)
                .orderByDesc("id");
        if (status != null) {
            wrapper.eq("status", status);
        }
        applyApplicantFilters(wrapper, keyword, collegeOrgId, major, grade, className);
        Page<BizApplication> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        Page<BizApplication> result = applicationMapper.selectPage(page, wrapper);

        List<Map<String, Object>> rows = buildRows(result.getRecords());

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", result.getTotal());
        view.put("size", result.getSize());
        view.put("current", result.getCurrent());
        return view;
    }

    /**
     * 我已审批：当前账号作为审批人处理过（同意/驳回/转交）的办件。
     * 每行的“我的审批状态”由本人最近一次审批动作决定（已通过/已驳回/已转交），
     * 与办件当前的整体状态无关；action 筛选同样按本人审批动作过滤。
     */
    public Map<String, Object> pageHandled(long operatorId, Integer action, String keyword,
                                           long current, long size) {
        return pageHandled(operatorId, action, keyword, null, null, null, null, current, size);
    }

    public Map<String, Object> pageHandled(long operatorId, Integer action, String keyword,
                                           Long collegeOrgId, String major, String grade, String className,
                                           long current, long size) {
        long pageNo = Math.max(current, 1);
        long pageSize = Math.min(Math.max(size, 1), 50);
        List<BizApprovalRecord> handled = recordMapper.selectList(new QueryWrapper<BizApprovalRecord>()
                .eq("handler_user_id", operatorId)
                .in("action", List.of(1, 2, 3))
                .orderByAsc("handled_at")
                .orderByAsc("id"));
        Map<Long, BizApprovalRecord> latestByApplication = new LinkedHashMap<>();
        if (handled != null) {
            for (BizApprovalRecord record : handled) {
                if (record.getApplicationId() != null) {
                    latestByApplication.put(record.getApplicationId(), record);
                }
            }
        }
        if (action != null) {
            latestByApplication.entrySet().removeIf(entry -> !action.equals(entry.getValue().getAction()));
        }
        if (latestByApplication.isEmpty()) {
            return pendingView(List.of(), 0L, pageSize, pageNo);
        }
        QueryWrapper<BizApplication> wrapper = new QueryWrapper<BizApplication>()
                .in("id", latestByApplication.keySet())
                .orderByDesc("updated_at")
                .orderByDesc("id");
        applyApplicantFilters(wrapper, keyword, collegeOrgId, major, grade, className);
        Page<BizApplication> result = applicationMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        Map<String, Object> view = pendingView(result.getRecords(), result.getTotal(), pageSize, pageNo);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) view.get("records");
        for (Map<String, Object> row : rows) {
            Object id = row.get("applicationId");
            BizApprovalRecord mine = id == null ? null : latestByApplication.get(((Number) id).longValue());
            if (mine != null) {
                row.put("myAction", mine.getAction());
                row.put("myStatusText", handledActionText(mine.getAction()));
                row.put("myHandledAt", mine.getHandledAt());
                row.put("myStepNo", mine.getStepNo());
            }
        }
        return view;
    }

    private String handledActionText(Integer action) {
        if (action == null) {
            return "已审批";
        }
        return switch (action) {
            case 1 -> "已通过";
            case 2 -> "已驳回";
            case 3 -> "已转交";
            default -> "已审批";
        };
    }

    /**
     * 办件列表通用筛选：关键词（办件编号/事项名称/申请人姓名/学号模糊）+ 学院/专业/年级/班级。
     */
    private void applyApplicantFilters(QueryWrapper<BizApplication> wrapper, String keyword,
                                       Long collegeOrgId, String major, String grade, String className) {
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(condition -> condition
                    .like("app_no", trimmed)
                    .or().apply("item_id IN (SELECT id FROM biz_item WHERE item_name LIKE CONCAT('%', {0}, '%'))", trimmed)
                    .or().apply("user_id IN (SELECT id FROM sys_user WHERE real_name LIKE CONCAT('%', {0}, '%')"
                            + " OR student_no LIKE CONCAT('%', {0}, '%'))", trimmed));
        }
        if (collegeOrgId != null) {
            wrapper.apply("EXISTS (SELECT 1 FROM sys_user su WHERE su.id = biz_application.user_id AND su.org_id = {0})",
                    collegeOrgId);
        }
        String majorText = trimToNull(major);
        if (majorText != null) {
            wrapper.apply("EXISTS (SELECT 1 FROM sys_user su WHERE su.id = biz_application.user_id AND su.major = {0})",
                    majorText);
        }
        String gradeText = trimToNull(grade);
        if (gradeText != null) {
            wrapper.apply("EXISTS (SELECT 1 FROM sys_user su WHERE su.id = biz_application.user_id AND su.grade = {0})",
                    gradeText);
        }
        String classText = trimToNull(className);
        if (classText != null) {
            wrapper.apply("EXISTS (SELECT 1 FROM sys_user su WHERE su.id = biz_application.user_id AND su.class_name = {0})",
                    classText);
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * 办件筛选下拉选项：学院（有学生的组织）、专业、年级、班级（去重）。
     */
    public Map<String, Object> filterOptions() {
        List<Object> orgIds = userMapper.selectObjs(new QueryWrapper<SysUser>()
                .select("DISTINCT org_id").isNotNull("org_id"));
        List<Long> collegeIds = orgIds == null ? List.of() : orgIds.stream()
                .filter(java.util.Objects::nonNull).map(value -> ((Number) value).longValue()).distinct().toList();
        List<Map<String, Object>> colleges = new ArrayList<>();
        if (!collegeIds.isEmpty()) {
            List<SysOrg> orgs = orgMapper.selectBatchIds(collegeIds);
            if (orgs != null) {
                orgs.stream()
                        .sorted(Comparator.comparing((SysOrg org) -> org.getSortNo() == null ? 0 : org.getSortNo())
                                .thenComparing(org -> org.getId() == null ? 0L : org.getId()))
                        .forEach(org -> {
                            Map<String, Object> item = new LinkedHashMap<>();
                            item.put("id", org.getId());
                            item.put("orgName", org.getOrgName());
                            colleges.add(item);
                        });
            }
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("colleges", colleges);
        view.put("majors", distinctUserField("major"));
        view.put("grades", distinctUserField("grade"));
        view.put("classNames", distinctUserField("class_name"));
        return view;
    }

    private List<String> distinctUserField(String column) {
        List<Object> values = userMapper.selectObjs(new QueryWrapper<SysUser>()
                .select("DISTINCT " + column)
                .isNotNull(column)
                .ne(column, ""));
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(java.util.Objects::nonNull)
                .map(String::valueOf).filter(text -> !text.isBlank()).sorted().toList();
    }

    /**
     * 待我审批：ADMIN 查看全部进行中办件；其他用户按当前节点的处理人配置统一匹配
     * （承办部门含子部门 / 角色×组织范围 / 指定成员 / 申请人辅导员）。E6：条件在 SQL 层过滤并分页。
     */
    public Map<String, Object> pagePending(long operatorId, boolean admin, long current, long size) {
        return pagePending(operatorId, admin, null, null, null, null, null, current, size);
    }

    public Map<String, Object> pagePending(long operatorId, boolean admin, String keyword,
                                           Long collegeOrgId, String major, String grade, String className,
                                           long current, long size) {
        long pageNo = Math.max(current, 1);
        long pageSize = Math.min(Math.max(size, 1), 50);
        QueryWrapper<BizApplication> query = new QueryWrapper<BizApplication>()
                .in("status", List.of(1, 2))
                .orderByAsc("submitted_at");
        applyApplicantFilters(query, keyword, collegeOrgId, major, grade, className);
        if (!admin) {
            query.apply(buildPendingSql(operatorId));
        }
        Page<BizApplication> result = applicationMapper.selectPage(new Page<>(pageNo, pageSize), query);
        return pendingView(result.getRecords(), result.getTotal(), pageSize, pageNo);
    }

    /**
     * 构造“当前节点可由此用户处理”的 SQL 条件（仅使用库内数值 ID 拼接，无外部输入）。
     * 覆盖处理人类型：部门（本人所在组织及上级）、角色（全局或组织范围子树）、指定成员、申请人辅导员，
     * 以及历史缺步数据回退为申请人辅导员。
     */
    private String buildPendingSql(long operatorId) {
        List<String> branches = new ArrayList<>();
        String typeExpr = "COALESCE(s.handler_type, IF(s.handler_org_id IS NULL, 4, 1))";
        SysUser operator = userMapper.selectById(operatorId);
        if (operator != null && operator.getOrgId() != null && approverResolver.isStaff(operatorId)) {
            List<Long> ancestors = approverResolver.ancestorOrgIds(operator.getOrgId());
            if (!ancestors.isEmpty()) {
                branches.add("(" + typeExpr + " = 1 AND s.handler_org_id IN (" + joinIds(ancestors) + "))");
            }
        }
        for (com.cqust.campus.domain.entity.SysUserRole relation : approverResolver.roleRelations(operatorId)) {
            if (relation == null || relation.getRoleId() == null) {
                continue;
            }
            String base = "(" + typeExpr + " = 2 AND s.handler_role_id = " + relation.getRoleId()
                    + " AND EXISTS (SELECT 1 FROM sys_role sr WHERE sr.id = s.handler_role_id AND sr.status = 1)";
            if (relation.getOrgId() == null) {
                branches.add(base + ")");
            } else {
                java.util.Set<Long> scopeOrgs = approverResolver.orgSubtreeIds(relation.getOrgId());
                if (scopeOrgs.isEmpty()) {
                    continue;
                }
                String in = joinIds(scopeOrgs);
                branches.add(base + " AND ((s.handler_org_id IS NOT NULL AND s.handler_org_id IN (" + in + "))"
                        + " OR (s.handler_org_id IS NULL AND EXISTS (SELECT 1 FROM sys_user au WHERE au.id = biz_application.user_id AND au.org_id IN (" + in + ")))))");
            }
        }
        branches.add("(" + typeExpr + " = 3 AND s.handler_user_id = " + operatorId + ")");
        branches.add("(" + typeExpr + " = 4 AND EXISTS (SELECT 1 FROM sys_user cu WHERE cu.id = biz_application.user_id AND cu.counselor_id = " + operatorId + "))");
        String stepMatch = String.join(" OR ", branches);
        return "EXISTS (SELECT 1 FROM biz_item_step s WHERE s.item_id = biz_application.item_id"
                + " AND s.step_no = biz_application.current_step_no AND (" + stepMatch + "))"
                + " OR (NOT EXISTS (SELECT 1 FROM biz_item_step sx WHERE sx.item_id = biz_application.item_id"
                + " AND sx.step_no = biz_application.current_step_no)"
                + " AND EXISTS (SELECT 1 FROM sys_user cu2 WHERE cu2.id = biz_application.user_id AND cu2.counselor_id = " + operatorId + "))";
    }

    private String joinIds(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return "NULL";
        }
        return ids.stream().filter(java.util.Objects::nonNull).map(String::valueOf)
                .collect(Collectors.joining(","));
    }

    private Map<String, Object> pendingView(List<BizApplication> records, long total, long size, long current) {
        List<Map<String, Object>> rows = buildRows(records);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", total);
        view.put("size", size);
        view.put("current", current);
        return view;
    }

    /**
     * 删除已取消的办件（仅申请人本人；审批记录/提醒/材料随外键级联删除）。
     */
    public void deleteCanceled(long userId, long applicationId) {
        BizApplication application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "办件不存在：" + applicationId);
        }
        if (application.getUserId() == null || application.getUserId() != userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权删除该办件");
        }
        if (application.getStatus() == null || application.getStatus() != 6) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "仅“已取消”的办件可以删除");
        }
        applicationMapper.deleteById(applicationId);
    }

    public Map<String, Object> timeline(long userId, boolean admin, long applicationId) {
        Map<String, Object> detail = workflowService.detail(userId, admin, applicationId);
        @SuppressWarnings("unchecked")
        List<BizItemStep> steps = (List<BizItemStep>) detail.get("steps");
        @SuppressWarnings("unchecked")
        List<BizApprovalRecord> records = (List<BizApprovalRecord>) detail.get("records");
        Integer status = (Integer) detail.get("status");
        Integer currentStepNo = (Integer) detail.get("currentStepNo");

        List<Map<String, Object>> events = new ArrayList<>();
        LocalDateTime submittedAt = (LocalDateTime) detail.get("submittedAt");
        if (submittedAt != null) {
            events.add(event("SUBMIT", "提交申请", "进入办理流程", submittedAt, 1));
        }
        Map<Long, String> handlerNames = loadUserNames(records.stream()
                .map(BizApprovalRecord::getHandlerUserId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList());
        for (BizApprovalRecord record : records) {
            Integer action = record.getAction();
            String handlerName = record.getHandlerUserId() == null
                    ? null : handlerNames.get(record.getHandlerUserId());
            String description = record.getRemark();
            if (handlerName != null && action != null) {
                String prefix = (action == 1 || action == 2 || action == 3) ? "审批人：" : "操作人：";
                description = prefix + handlerName
                        + (description == null || description.isBlank() ? "" : "；" + description);
            }
            events.add(event(actionType(action), actionTitle(action), description,
                    record.getHandledAt(), record.getStepNo()));
        }
        if (status != null && (status == 1 || status == 2)) {
            String stepName = stepName(steps, currentStepNo);
            String title = "当前节点：第 " + currentStepNo + " 步" + (stepName == null ? "" : " · " + stepName);
            String handler = resolveCurrentHandler(applicationId, steps, currentStepNo);
            events.add(event("CURRENT", title, handler == null ? "等待处理中" : "待 " + handler + " 处理",
                    (LocalDateTime) detail.get("updatedAt")
                            == null ? submittedAt : (LocalDateTime) detail.get("updatedAt"), currentStepNo));
            Object deadline = detail.get("deadlineDate");
            if (deadline != null) {
                events.add(event("DEADLINE", "预计办结日期", String.valueOf(deadline),
                        null, currentStepNo));
            }
        }
        events.sort(Comparator.comparing(item -> {
            Object time = item.get("time");
            return time == null ? LocalDateTime.MAX : (LocalDateTime) time;
        }));

        Map<String, Object> view = new LinkedHashMap<>(detail);
        view.put("events", events);
        return view;
    }

    private Map<Long, String> loadUserNames(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        try {
            return userMapper.selectBatchIds(userIds).stream()
                    .collect(Collectors.toMap(SysUser::getId, user -> approverResolver.displayName(user),
                            (a, b) -> a));
        } catch (Exception e) {
            return Map.of();
        }
    }

    /**
     * 当前节点处理人：按节点处理人配置统一解析（部门业务教师 / 角色 / 指定成员 / 申请人辅导员 / 系统自动）。
     */
    private String resolveCurrentHandler(long applicationId, List<BizItemStep> steps, Integer currentStepNo) {
        int stepNo = currentStepNo == null ? 1 : currentStepNo;
        BizItemStep step = steps.stream()
                .filter(item -> item.getStepNo() != null && item.getStepNo() == stepNo)
                .findFirst()
                .orElse(null);
        BizApplication application = applicationMapper.selectById(applicationId);
        SysUser applicant = application == null || application.getUserId() == null
                ? null : userMapper.selectById(application.getUserId());
        if (step != null) {
            String label = approverResolver.handlerLabel(step, applicant);
            if (label != null) {
                return label;
            }
            if (ApproverResolver.handlerTypeOf(step) != ApproverResolver.HANDLER_COUNSELOR) {
                return null;
            }
        }
        return applicant == null ? null : approverResolver.counselorName(applicant.getId());
    }

    private Map<Long, BizItem> loadItems(List<BizApplication> applications) {
        List<Long> itemIds = applications.stream()
                .map(BizApplication::getItemId).filter(java.util.Objects::nonNull).distinct().toList();
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return itemMapper.selectBatchIds(itemIds).stream()
                .collect(Collectors.toMap(BizItem::getId, item -> item, (a, b) -> a));
    }

    private Map<Long, List<BizItemStep>> loadSteps(java.util.Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return stepMapper.selectList(new QueryWrapper<BizItemStep>()
                        .in("item_id", itemIds)
                        .orderByAsc("step_no"))
                .stream().collect(Collectors.groupingBy(BizItemStep::getItemId));
    }

    private int progressPercent(BizApplication application, int stepTotal) {
        Integer status = application.getStatus();
        if (status == null) {
            return 0;
        }
        if (status == 3 || status == 5) {
            return 100;
        }
        if (stepTotal <= 0) {
            return 0;
        }
        int current = application.getCurrentStepNo() == null ? 1 : application.getCurrentStepNo();
        return Math.min(100, Math.max(0, Math.round((current - 1) * 100f / stepTotal)));
    }

    private List<Map<String, Object>> buildRows(List<BizApplication> records) {
        Map<Long, BizItem> items = loadItems(records);
        Map<Long, List<BizItemStep>> stepsByItem = loadSteps(items.keySet());
        List<Long> applicantIds = records.stream().map(BizApplication::getUserId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, SysUser> applicants = applicantIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(applicantIds).stream()
                .collect(Collectors.toMap(SysUser::getId, user -> user, (a, b) -> a));
        List<SysOrg> orgList = orgMapper.selectList(null);
        Map<Long, String> orgNames = orgList == null ? Map.of() : orgList.stream()
                .filter(org -> org.getId() != null)
                .collect(Collectors.toMap(SysOrg::getId, SysOrg::getOrgName, (a, b) -> a));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BizApplication application : records) {
            BizItem item = items.get(application.getItemId());
            List<BizItemStep> steps = stepsByItem.getOrDefault(application.getItemId(), List.of());
            int stepTotal = steps.size();
            SysUser applicant = application.getUserId() == null ? null : applicants.get(application.getUserId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("applicationId", application.getId());
            row.put("appNo", application.getAppNo());
            row.put("userId", application.getUserId());
            row.put("applicantName", applicant == null ? null
                    : (applicant.getRealName() == null ? applicant.getStudentNo() : applicant.getRealName()));
            row.put("applicantNo", applicant == null ? null : applicant.getStudentNo());
            row.put("college", applicant == null ? null : orgNames.get(applicant.getOrgId()));
            row.put("major", applicant == null ? null : applicant.getMajor());
            row.put("grade", applicant == null ? null : applicant.getGrade());
            row.put("className", applicant == null ? null : applicant.getClassName());
            row.put("itemId", application.getItemId());
            row.put("itemName", item == null ? null : item.getItemName());
            row.put("status", application.getStatus());
            row.put("statusText", ApplicationStateMachine.statusText(application.getStatus()));
            row.put("currentStepNo", application.getCurrentStepNo());
            row.put("totalSteps", stepTotal);
            row.put("progressPercent", progressPercent(application, stepTotal));
            row.put("submittedAt", application.getSubmittedAt());
            row.put("deadlineDate", application.getDeadlineDate());
            row.put("updatedAt", application.getUpdatedAt());
            row.put("rejectReason", application.getRejectReason());
            row.put("allowedActions", studentActions(application.getStatus()));
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> studentActions(Integer status) {
        List<Map<String, Object>> actions = new ArrayList<>();
        int value = status == null ? 0 : status;
        if (ApplicationStateMachine.canTransit(value, ApplicationStateMachine.Action.WITHDRAW)) {
            actions.add(action(ApplicationStateMachine.Action.WITHDRAW));
        }
        if (ApplicationStateMachine.canTransit(value, ApplicationStateMachine.Action.RESUBMIT)) {
            actions.add(action(ApplicationStateMachine.Action.RESUBMIT));
        }
        return actions;
    }

    private Map<String, Object> action(ApplicationStateMachine.Action action) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("code", action.code());
        item.put("label", action.label());
        return item;
    }

    private Map<String, Object> event(String type, String title, String description,
                                      LocalDateTime time, Integer stepNo) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("title", title);
        event.put("description", description);
        event.put("time", time);
        event.put("stepNo", stepNo);
        return event;
    }

    private String actionType(Integer action) {
        if (action == null) {
            return "UNKNOWN";
        }
        return switch (action) {
            case 1 -> "APPROVE";
            case 2 -> "REJECT";
            case 3 -> "TRANSFER";
            case 4 -> "WITHDRAW";
            case 5 -> "RESUBMIT";
            default -> "UNKNOWN";
        };
    }

    private String actionTitle(Integer action) {
        if (action == null) {
            return "审批处理";
        }
        return switch (action) {
            case 1 -> "审批同意";
            case 2 -> "审批驳回";
            case 3 -> "转交处理";
            case 4 -> "申请人撤回";
            case 5 -> "重新提交";
            default -> "审批处理";
        };
    }

    private String stepName(List<BizItemStep> steps, Integer stepNo) {
        if (stepNo == null) {
            return null;
        }
        return steps.stream()
                .filter(step -> step.getStepNo() != null && step.getStepNo().equals(stepNo))
                .map(BizItemStep::getStepName)
                .findFirst()
                .orElse(null);
    }
}
