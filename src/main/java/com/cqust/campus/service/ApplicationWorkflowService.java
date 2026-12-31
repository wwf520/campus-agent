package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizApplicationMaterial;
import com.cqust.campus.domain.entity.BizApprovalRecord;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizApplicationMaterialMapper;
import com.cqust.campus.mapper.BizApprovalRecordMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * P3-08 审批流转：同意推进节点/终审通过、驳回、撤回、重提；
 * 使用状态机裁决合法性 + 带旧状态的乐观更新防并发，每次动作写 biz_approval_record。
 */
@Service
public class ApplicationWorkflowService {

    private static final Logger log = LoggerFactory.getLogger(ApplicationWorkflowService.class);

    private final BizApplicationMapper applicationMapper;
    private final BizItemMapper itemMapper;
    private final BizItemStepMapper stepMapper;
    private final BizApprovalRecordMapper recordMapper;
    private final SysUserMapper userMapper;
    private final ApplicationReminderService reminderService;
    private final MaterialChecklistService materialChecklistService;
    private final BizApplicationMaterialMapper applicationMaterialMapper;
    private final ApproverResolver approverResolver;
    private final MaterialAttachmentService materialAttachmentService;
    private final ObjectMapper objectMapper;

    public ApplicationWorkflowService(BizApplicationMapper applicationMapper,
                                      BizItemMapper itemMapper,
                                      BizItemStepMapper stepMapper,
                                      BizApprovalRecordMapper recordMapper,
                                      SysUserMapper userMapper,
                                      ApplicationReminderService reminderService,
                                      MaterialChecklistService materialChecklistService,
                                      BizApplicationMaterialMapper applicationMaterialMapper,
                                      ApproverResolver approverResolver,
                                      ObjectMapper objectMapper,
                                      MaterialAttachmentService materialAttachmentService) {
        this.applicationMapper = applicationMapper;
        this.itemMapper = itemMapper;
        this.stepMapper = stepMapper;
        this.recordMapper = recordMapper;
        this.userMapper = userMapper;
        this.reminderService = reminderService;
        this.materialChecklistService = materialChecklistService;
        this.applicationMaterialMapper = applicationMaterialMapper;
        this.approverResolver = approverResolver;
        this.objectMapper = objectMapper;
        this.materialAttachmentService = materialAttachmentService;
    }

    public WorkflowActionResult approve(long operatorId, boolean admin, long applicationId, String remark) {
        BizApplication application = requireApplication(applicationId);
        requireApprover(application, operatorId, admin);
        ApplicationStateMachine.assertTransit(application.getStatus(), ApplicationStateMachine.Action.APPROVE);
        List<String> missingUploads = unuploadedMaterials(application);
        if (!missingUploads.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "学生尚未上传必需附件：" + String.join("、", missingUploads));
        }
        List<String> pendingPaper = unconfirmedPaperMaterials(application);
        if (!pendingPaper.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "请先确认学生的线下纸质材料提交情况：" + String.join("、", pendingPaper));
        }
        List<BizItemStep> steps = listSteps(application.getItemId());
        int current = application.getCurrentStepNo() == null ? 1 : application.getCurrentStepNo();
        // 末节点判定仅看审批类节点：取当前节点之后的下一个非发起节点
        BizItemStep nextApproval = steps.stream()
                .filter(step -> !ApproverResolver.isInitiatorNode(step))
                .filter(step -> step.getStepNo() != null && step.getStepNo() > current)
                .findFirst()
                .orElse(null);
        boolean lastStep = nextApproval == null;
        int targetStatus = lastStep ? 3 : 2;
        int nextStep = lastStep ? current : nextApproval.getStepNo();
        UpdateWrapper<BizApplication> update = new UpdateWrapper<BizApplication>()
                .eq("id", applicationId)
                .eq("status", application.getStatus())
                .set("status", targetStatus)
                .set("current_step_no", nextStep)
                .set("updated_at", LocalDateTime.now());
        if (lastStep) {
            update.set("finished_at", LocalDateTime.now());
        }
        boolean updated = applicationMapper.update(null, update) > 0;
        if (!updated) {
            throw conflict();
        }
        insertRecord(application, current, steps, operatorId,
                ApplicationStateMachine.Action.APPROVE.code(), remark);
        String message = lastStep
                ? "审批通过，全部节点已完成"
                : "已同意，进入第 " + nextStep + " 步";
        String reminderContent = lastStep
                ? "办件 " + application.getAppNo() + " 已审批通过，全部节点已完成"
                : "办件 " + application.getAppNo() + " 已进入第 " + nextStep + " 步"
                        + stepSuffix(steps, nextStep);
        reminderService.notifyNodeReached(applicationId, application.getUserId(), reminderContent);
        return result(application, ApplicationStateMachine.Action.APPROVE,
                targetStatus, nextStep, message);
    }

    public WorkflowActionResult reject(long operatorId, boolean admin, long applicationId, String remark) {
        if (remark == null || remark.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "驳回必须填写原因");
        }
        BizApplication application = requireApplication(applicationId);
        requireApprover(application, operatorId, admin);
        ApplicationStateMachine.assertTransit(application.getStatus(), ApplicationStateMachine.Action.REJECT);
        boolean updated = applicationMapper.update(null, new UpdateWrapper<BizApplication>()
                .eq("id", applicationId)
                .eq("status", application.getStatus())
                .set("status", 4)
                .set("reject_reason", remark.trim())
                .set("updated_at", LocalDateTime.now())) > 0;
        if (!updated) {
            throw conflict();
        }
        List<BizItemStep> steps = listSteps(application.getItemId());
        int current = application.getCurrentStepNo() == null ? 1 : application.getCurrentStepNo();
        insertRecord(application, current, steps, operatorId,
                ApplicationStateMachine.Action.REJECT.code(), remark);
        reminderService.notifyNodeReached(applicationId, application.getUserId(),
                "办件 " + application.getAppNo() + " 已被驳回：" + remark.trim()
                        + "，请修改后重新提交");
        return result(application, ApplicationStateMachine.Action.REJECT, 4, current,
                "已驳回：" + remark.trim());
    }

    public WorkflowActionResult withdraw(long userId, long applicationId) {
        BizApplication application = requireApplication(applicationId);
        requireOwner(application, userId);
        ApplicationStateMachine.assertTransit(application.getStatus(), ApplicationStateMachine.Action.WITHDRAW);
        boolean updated = applicationMapper.update(null, new UpdateWrapper<BizApplication>()
                .eq("id", applicationId)
                .eq("status", application.getStatus())
                .set("status", 6)
                .set("updated_at", LocalDateTime.now())) > 0;
        if (!updated) {
            throw conflict();
        }
        List<BizItemStep> steps = listSteps(application.getItemId());
        int current = application.getCurrentStepNo() == null ? 1 : application.getCurrentStepNo();
        insertRecord(application, current, steps, userId,
                ApplicationStateMachine.Action.WITHDRAW.code(), "申请人撤回");
        return result(application, ApplicationStateMachine.Action.WITHDRAW, 6, current, "已撤回办件");
    }

    public WorkflowActionResult resubmit(long userId, long applicationId) {
        BizApplication application = requireApplication(applicationId);
        requireOwner(application, userId);
        ApplicationStateMachine.assertTransit(application.getStatus(), ApplicationStateMachine.Action.RESUBMIT);
        BizItem item = itemMapper.selectById(application.getItemId());
        int expectedDays = item == null || item.getExpectedDays() == null ? 10 : item.getExpectedDays();
        List<BizItemStep> steps = listSteps(application.getItemId());
        BizItemStep firstStep = steps.stream()
                .filter(step -> !ApproverResolver.isInitiatorNode(step))
                .findFirst()
                .orElse(null);
        BizItemStep fallbackStep = steps.isEmpty() ? null : steps.get(steps.size() - 1);
        int startStepNo = firstStep != null ? firstStep.getStepNo()
                : (fallbackStep == null ? 1 : fallbackStep.getStepNo());
        boolean updated = applicationMapper.update(null, new UpdateWrapper<BizApplication>()
                .eq("id", applicationId)
                .eq("status", 4)
                .set("status", 1)
                .set("current_step_no", startStepNo)
                .set("reject_reason", null)
                .set("submitted_at", LocalDateTime.now())
                .set("deadline_date", LocalDate.now().plusDays(expectedDays))
                .set("updated_at", LocalDateTime.now())) > 0;
        if (!updated) {
            throw conflict();
        }
        insertRecord(application, startStepNo, steps, userId,
                ApplicationStateMachine.Action.RESUBMIT.code(), "申请人重新提交");
        reminderService.notifyNodeReached(applicationId, application.getUserId(),
                "办件 " + application.getAppNo() + " 已重新提交，进入第 " + startStepNo + " 步"
                        + stepSuffix(steps, startStepNo) + "，预计 " + LocalDate.now().plusDays(expectedDays) + " 前办结");
        return result(application, ApplicationStateMachine.Action.RESUBMIT, 1, startStepNo,
                "已重新提交，等待审核");
    }

    public Map<String, Object> detail(long userId, boolean admin, long applicationId) {
        BizApplication application = requireApplication(applicationId);
        boolean approver = canApprove(application, userId, admin);
        if (!approver && !isOwner(application, userId) && !isCounselor(application, userId)
                && !hasHandled(applicationId, userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该办件");
        }
        BizItem item = itemMapper.selectById(application.getItemId());
        List<BizItemStep> steps = listSteps(application.getItemId());
        List<BizApprovalRecord> records = recordMapper.selectList(new QueryWrapper<BizApprovalRecord>()
                .eq("application_id", applicationId)
                .orderByAsc("id"));

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("applicationId", application.getId());
        view.put("appNo", application.getAppNo());
        view.put("itemId", application.getItemId());
        view.put("itemName", item == null ? null : item.getItemName());
        view.put("status", application.getStatus());
        view.put("statusText", ApplicationStateMachine.statusText(application.getStatus()));
        view.put("currentStepNo", application.getCurrentStepNo());
        view.put("submittedAt", application.getSubmittedAt());
        view.put("deadlineDate", application.getDeadlineDate());
        view.put("finishedAt", application.getFinishedAt());
        view.put("updatedAt", application.getUpdatedAt());
        view.put("rejectReason", application.getRejectReason());
        view.put("steps", steps);
        view.put("records", records);
        SysUser applicant = application.getUserId() == null ? null : userMapper.selectById(application.getUserId());
        view.put("applicantName", applicant == null ? null : applicant.getRealName());
        view.put("applicantNo", applicant == null ? null
                : (applicant.getStudentNo() != null ? applicant.getStudentNo() : applicant.getWorkNo()));
        enrichSubmission(view, application, item, applicant);
        view.put("allowedActions", allowedActions(application, userId, approver));
        return view;
    }

    /**
     * 审批页展示学生提交的信息：申请表字段（按 form_schema 顺序带中文标签）+ 材料清单与已备状态。
     */
    private void enrichSubmission(Map<String, Object> view, BizApplication application, BizItem item,
                                  SysUser applicant) {
        Map<String, Object> parsed = parseFormData(application.getFormData());
        Map<String, Object> values = asMap(parsed.get("values"));
        String summary = parsed.get("summary") == null ? null : String.valueOf(parsed.get("summary"));
        view.put("submittedFrom", parsed.get("submittedFrom"));
        view.put("formFields", buildFormFields(item, values, summary));
        view.put("materials", buildMaterials(application, item, applicant, values, parsed.get("materials")));
    }

    private Map<String, Object> parseFormData(String formData) {
        if (formData == null || formData.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode node = objectMapper.readTree(formData);
            if (node == null || !node.isObject()) {
                return Map.of();
            }
            return objectMapper.convertValue(node, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private List<Map<String, Object>> buildFormFields(BizItem item, Map<String, Object> values, String summary) {
        List<Map<String, Object>> fields = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        if (item != null && item.getFormSchema() != null && !item.getFormSchema().isBlank()) {
            try {
                JsonNode schema = objectMapper.readTree(item.getFormSchema());
                if (schema != null && schema.isArray()) {
                    for (JsonNode node : schema) {
                        String key = node.path("key").asText(null);
                        if (key == null || key.isBlank() || used.contains(key)) {
                            continue;
                        }
                        Object value = values.get(key);
                        if (value == null || String.valueOf(value).isBlank()) {
                            continue;
                        }
                        fields.add(formField(key, node.path("label").asText(key),
                                String.valueOf(value), node.path("type").asText("text")));
                        used.add(key);
                    }
                }
            } catch (Exception ignored) {
                // 表单配置异常时退回按值输出
            }
        }
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (used.contains(entry.getKey()) || entry.getValue() == null
                    || String.valueOf(entry.getValue()).isBlank()) {
                continue;
            }
            fields.add(formField(entry.getKey(), entry.getKey(), String.valueOf(entry.getValue()), "text"));
        }
        if (fields.isEmpty() && summary != null && !summary.isBlank()) {
            fields.add(formField("summary", "申请说明", summary, "text"));
        }
        return fields;
    }

    private Map<String, Object> formField(String key, String label, String value, String type) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("key", key);
        field.put("label", label);
        field.put("value", value);
        field.put("type", type);
        return field;
    }

    private List<Map<String, Object>> buildMaterials(BizApplication application, BizItem item, SysUser applicant,
                                                     Map<String, Object> values, Object declaredRaw) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (applicant == null || item == null) {
            return list;
        }
        List<String> declared = new ArrayList<>();
        if (declaredRaw instanceof List<?> rawList) {
            rawList.stream().filter(Objects::nonNull).map(String::valueOf)
                    .filter(text -> !text.isBlank()).forEach(declared::add);
        }
        Map<Long, BizApplicationMaterial> confirmMap = new LinkedHashMap<>();
        Set<Long> confirmerIds = new HashSet<>();
        for (BizApplicationMaterial row : listApplicationMaterials(application.getId())) {
            if (row.getMaterialId() != null) {
                confirmMap.put(row.getMaterialId(), row);
                if (row.getConfirmUserId() != null) {
                    confirmerIds.add(row.getConfirmUserId());
                }
            }
        }
        Map<Long, String> confirmerNames = new LinkedHashMap<>();
        if (!confirmerIds.isEmpty()) {
            try {
                for (SysUser user : userMapper.selectBatchIds(confirmerIds)) {
                    confirmerNames.put(user.getId(), approverResolver.displayName(user));
                }
            } catch (Exception ignored) {
                // 确认人姓名查询失败不影响材料展示
            }
        }
        try {
            MaterialChecklistResult checklist = materialChecklistService.generate(applicant.getId(), item.getId(),
                    textOf(values.get("difficultyLevel")), textOf(values.get("enrollmentStatus")));
            if (checklist == null) {
                return list;
            }
            Map<Long, Map<String, Object>> uploads = materialAttachmentService.attachmentsByMaterial(application.getId());
            if (uploads == null) {
                uploads = Map.of();
            }
            for (MaterialChecklistItem material : checklist.items()) {
                boolean auto = material.autoCollected();
                boolean isDeclared = declared.stream().anyMatch(name ->
                        name.contains(material.name()) || material.name().contains(name));
                Map<String, Object> upload = uploads.get(material.materialId());
                if (!material.required() && !auto && !isDeclared && upload == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("materialId", material.materialId());
                row.put("name", material.name());
                row.put("copies", material.copies());
                row.put("needSeal", material.needSeal());
                row.put("required", material.required());
                row.put("autoCollected", auto);
                row.put("declared", isDeclared);
                row.put("offlinePaper", material.offlinePaper());
                row.put("needUpload", material.needUpload());
                row.put("attachments", upload == null ? List.of() : List.of(upload));
                row.put("source", material.source());
                row.put("state", auto ? "AUTO_COLLECTED"
                        : (isDeclared || upload != null ? "DECLARED" : "MISSING"));
                BizApplicationMaterial confirm = confirmMap.get(material.materialId());
                int confirmStatus = confirm == null || confirm.getStatus() == null ? 0 : confirm.getStatus();
                row.put("confirmStatus", confirmStatus);
                row.put("confirmStatusText", materialConfirmText(confirmStatus));
                row.put("confirmRemark", confirm == null ? null : confirm.getVerifyRemark());
                row.put("confirmedBy", confirm == null || confirm.getConfirmUserId() == null
                        ? null : confirmerNames.get(confirm.getConfirmUserId()));
                row.put("confirmedAt", confirm == null ? null : confirm.getConfirmedAt());
                list.add(row);
            }
        } catch (Exception e) {
            log.warn("审批页材料信息组装失败 applicationId={}: {}", application.getId(), e.getMessage());
        }
        return list;
    }

    /**
     * 辅导员/审批人确认学生线下纸质材料是否已提交（status：1 已提交 / 2 未提交）。
     */
    public Map<String, Object> confirmMaterial(long operatorId, boolean admin, long applicationId,
                                               long materialId, int status, String remark) {
        if (status != 1 && status != 2) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "确认状态仅支持 1（已提交）或 2（未提交）");
        }
        BizApplication application = requireApplication(applicationId);
        if (!admin && !isCounselor(application, operatorId) && !canApprove(application, operatorId, admin)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅辅导员、当前节点审批人或管理员可确认纸质材料");
        }
        Integer appStatus = application.getStatus();
        if (appStatus == null || (appStatus != 1 && appStatus != 2)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "办件不在办理中，无法确认纸质材料");
        }
        BizItem item = itemMapper.selectById(application.getItemId());
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + application.getItemId());
        }
        MaterialChecklistItem target = checklistOf(application, item).stream()
                .filter(material -> material.materialId() == materialId)
                .findFirst()
                .orElse(null);
        if (target == null || !target.offlinePaper()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该材料无需线下纸质确认");
        }
        BizApplicationMaterial record = applicationMaterialMapper.selectOne(
                new QueryWrapper<BizApplicationMaterial>()
                        .eq("application_id", applicationId)
                        .eq("material_id", materialId)
                        .last("limit 1"));
        LocalDateTime now = LocalDateTime.now();
        String trimmedRemark = remark == null || remark.isBlank() ? null : remark.trim();
        if (record == null) {
            record = new BizApplicationMaterial();
            record.setApplicationId(applicationId);
            record.setMaterialId(materialId);
            record.setStatus(status);
            record.setVerifyRemark(trimmedRemark);
            record.setConfirmUserId(operatorId);
            record.setConfirmedAt(now);
            applicationMaterialMapper.insert(record);
        } else {
            record.setStatus(status);
            record.setVerifyRemark(trimmedRemark);
            record.setConfirmUserId(operatorId);
            record.setConfirmedAt(now);
            applicationMaterialMapper.updateById(record);
        }
        SysUser operator = userMapper.selectById(operatorId);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("applicationId", applicationId);
        view.put("materialId", materialId);
        view.put("name", target.name());
        view.put("status", status);
        view.put("statusText", materialConfirmText(status));
        view.put("remark", trimmedRemark);
        view.put("confirmedBy", operator == null ? null : approverResolver.displayName(operator));
        view.put("confirmedAt", now);
        view.put("message", status == 1
                ? "已确认《" + target.name() + "》纸质材料已提交"
                : "已标记《" + target.name() + "》纸质材料未提交");
        log.info("纸质材料确认 appNo={} material={} status={} by={}",
                application.getAppNo(), target.name(), status, operatorId);
        return view;
    }

    /** 尚未上传电子佐证的必需材料名称（needUpload 且未归集、无附件）。 */
    private List<String> unuploadedMaterials(BizApplication application) {
        BizItem item = itemMapper.selectById(application.getItemId());
        if (item == null) {
            return List.of();
        }
        List<MaterialChecklistItem> items = checklistOf(application, item);
        if (items.isEmpty()) {
            return List.of();
        }
        Map<Long, Map<String, Object>> uploads = materialAttachmentService.attachmentsByMaterial(application.getId());
        if (uploads == null) {
            uploads = Map.of();
        }
        Map<Long, Map<String, Object>> finalUploads = uploads;
        return items.stream()
                .filter(material -> material.required() && material.needUpload()
                        && !material.autoCollected() && !finalUploads.containsKey(material.materialId()))
                .map(MaterialChecklistItem::name)
                .toList();
    }

    /** 仍需辅导员确认（未标记已提交）的必需线下纸质材料名称。 */
    private List<String> unconfirmedPaperMaterials(BizApplication application) {
        BizItem item = itemMapper.selectById(application.getItemId());
        if (item == null) {
            return List.of();
        }
        List<MaterialChecklistItem> items = checklistOf(application, item);
        if (items.isEmpty()) {
            return List.of();
        }
        Set<Long> confirmed = new HashSet<>();
        for (BizApplicationMaterial row : listApplicationMaterials(application.getId())) {
            if (row.getStatus() != null && row.getStatus() == 1 && row.getMaterialId() != null) {
                confirmed.add(row.getMaterialId());
            }
        }
        return items.stream()
                .filter(material -> material.required() && material.offlinePaper()
                        && !material.autoCollected() && !confirmed.contains(material.materialId()))
                .map(MaterialChecklistItem::name)
                .toList();
    }

    private List<MaterialChecklistItem> checklistOf(BizApplication application, BizItem item) {
        if (item == null || application.getUserId() == null) {
            return List.of();
        }
        Map<String, Object> values = asMap(parseFormData(application.getFormData()).get("values"));
        try {
            MaterialChecklistResult result = materialChecklistService.generate(application.getUserId(), item.getId(),
                    textOf(values.get("difficultyLevel")), textOf(values.get("enrollmentStatus")));
            return result == null ? List.of() : result.items();
        } catch (Exception e) {
            // E4 fail-closed：材料校验异常时拒绝审批并提示重试，绝不按“材料齐全”放行
            log.warn("材料清单计算失败 applicationId={}: {}", application.getId(), e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "材料清单校验失败，请稍后重试");
        }
    }

    private List<BizApplicationMaterial> listApplicationMaterials(long applicationId) {
        try {
            List<BizApplicationMaterial> rows = applicationMaterialMapper.selectList(
                    new QueryWrapper<BizApplicationMaterial>().eq("application_id", applicationId));
            return rows == null ? List.of() : rows;
        } catch (Exception e) {
            return List.of();
        }
    }

    private String materialConfirmText(int status) {
        return switch (status) {
            case 1 -> "已确认提交";
            case 2 -> "未提交";
            default -> "待确认";
        };
    }

    private String textOf(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value);
    }

    private List<Map<String, Object>> allowedActions(BizApplication application, long userId, boolean canApprove) {
        List<Map<String, Object>> actions = new ArrayList<>();
        int status = application.getStatus() == null ? 0 : application.getStatus();
        if (canApprove) {
            addAction(actions, ApplicationStateMachine.Action.APPROVE, status);
            addAction(actions, ApplicationStateMachine.Action.REJECT, status);
        }
        if (application.getUserId() != null && application.getUserId() == userId) {
            addAction(actions, ApplicationStateMachine.Action.WITHDRAW, status);
            addAction(actions, ApplicationStateMachine.Action.RESUBMIT, status);
        }
        return actions;
    }

    private void addAction(List<Map<String, Object>> actions, ApplicationStateMachine.Action action, int status) {
        if (ApplicationStateMachine.canTransit(status, action)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", action.code());
            item.put("label", action.label());
            actions.add(item);
        }
    }

    private void insertRecord(BizApplication application, int stepNo, List<BizItemStep> steps,
                              long handlerUserId, int action, String remark) {
        BizApprovalRecord record = new BizApprovalRecord();
        record.setApplicationId(application.getId());
        record.setStepNo(stepNo);
        record.setStepName(stepName(steps, stepNo));
        record.setHandlerUserId(handlerUserId);
        record.setAction(action);
        record.setRemark(remark);
        record.setHandledAt(LocalDateTime.now());
        recordMapper.insert(record);
        log.info("审批动作 appNo={} action={} step={} by={}",
                application.getAppNo(), action, stepNo, handlerUserId);
    }

    private String stepName(List<BizItemStep> steps, int stepNo) {
        return steps.stream()
                .filter(step -> step.getStepNo() != null && step.getStepNo() == stepNo)
                .map(BizItemStep::getStepName)
                .findFirst()
                .orElse(null);
    }

    private String stepSuffix(List<BizItemStep> steps, int stepNo) {
        String name = stepName(steps, stepNo);
        return name == null ? "" : "（" + name + "）";
    }

    private List<BizItemStep> listSteps(long itemId) {
        return stepMapper.selectList(new QueryWrapper<BizItemStep>()
                .eq("item_id", itemId)
                .orderByAsc("step_no"));
    }

    private void requireApprover(BizApplication application, long operatorId, boolean admin) {
        if (canApprove(application, operatorId, admin)) {
            return;
        }
        BizItemStep step = currentStep(application);
        int handlerType = ApproverResolver.handlerTypeOf(step);
        String message = switch (handlerType) {
            case ApproverResolver.HANDLER_ORG -> "当前节点由承办部门处理，仅该部门业务教师或管理员可审批此办件";
            case ApproverResolver.HANDLER_ROLE -> "当前节点由指定角色处理，仅该角色成员或管理员可审批此办件";
            case ApproverResolver.HANDLER_USER -> "当前节点由指定成员处理，仅该成员或管理员可审批此办件";
            case ApproverResolver.HANDLER_SYSTEM -> "当前节点为系统自动节点，仅管理员可处理";
            default -> "仅该学生的辅导员或管理员可审批此办件";
        };
        throw new BusinessException(ErrorCode.FORBIDDEN, message);
    }

    /**
     * 审批人判定（B3）：管理员全部放行；其余按当前节点处理人配置统一解析
     * （部门含子部门 / 角色×组织范围 / 指定成员 / 申请人辅导员 / 系统节点仅管理员）。
     */
    private boolean canApprove(BizApplication application, long operatorId, boolean admin) {
        if (admin) {
            return true;
        }
        BizItemStep step = currentStep(application);
        if (step == null) {
            return isCounselor(application, operatorId);
        }
        SysUser applicant = application.getUserId() == null ? null : userMapper.selectById(application.getUserId());
        return approverResolver.canHandleStep(step, operatorId, applicant);
    }

    private BizItemStep currentStep(BizApplication application) {
        List<BizItemStep> steps = listSteps(application.getItemId());
        int current = application.getCurrentStepNo() == null ? 1 : application.getCurrentStepNo();
        return steps.stream()
                .filter(step -> step.getStepNo() != null && step.getStepNo() == current)
                .findFirst()
                .orElse(null);
    }

    private boolean isCounselor(BizApplication application, long operatorId) {
        if (application.getUserId() == null) {
            return false;
        }
        SysUser owner = userMapper.selectById(application.getUserId());
        return owner != null && owner.getCounselorId() != null
                && owner.getCounselorId() == operatorId;
    }

    /** 曾作为审批人处理过该办件（同意/驳回/转交记录）的教师，在办件流转到后续节点后仍可查看进度。 */
    private boolean hasHandled(long applicationId, long userId) {
        Long count = recordMapper.selectCount(new QueryWrapper<BizApprovalRecord>()
                .eq("application_id", applicationId)
                .eq("handler_user_id", userId)
                .in("action", List.of(1, 2, 3)));
        return count != null && count > 0;
    }

    private BizApplication requireApplication(long applicationId) {
        BizApplication application = applicationMapper.selectById(applicationId);
        if (application == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "办件不存在：" + applicationId);
        }
        return application;
    }

    private void requireOwner(BizApplication application, long userId) {
        if (!isOwner(application, userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作该办件");
        }
    }

    private boolean isOwner(BizApplication application, long userId) {
        return application.getUserId() != null && application.getUserId() == userId;
    }

    private WorkflowActionResult result(BizApplication application, ApplicationStateMachine.Action action,
                                        int status, int stepNo, String message) {
        return new WorkflowActionResult(application.getId(), application.getAppNo(),
                action.code(), action.label(), status,
                ApplicationStateMachine.statusText(status), stepNo, message);
    }

    private BusinessException conflict() {
        return new BusinessException(ErrorCode.PARAM_ERROR, "办件状态已变化，请刷新后重试");
    }
}
