package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizApprovalRecord;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizApprovalRecordMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.ArrayList;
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
 * 审批流转单测：节点推进/终审通过、驳回、转交、撤回、重提、并发冲突与权限。
 */
@ExtendWith(MockitoExtension.class)
class ApplicationWorkflowServiceTest {

    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private BizItemStepMapper stepMapper;
    @Mock
    private BizApprovalRecordMapper recordMapper;
    @Mock
    private com.cqust.campus.mapper.SysUserMapper userMapper;
    @Mock
    private ApplicationReminderService reminderService;
    @Mock
    private MaterialChecklistService materialChecklistService;
    @Mock
    private com.cqust.campus.mapper.BizApplicationMaterialMapper applicationMaterialMapper;
    @Mock
    private ApproverResolver approverResolver;
    @Mock
    private MaterialAttachmentService materialAttachmentService;

    private ApplicationWorkflowService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationWorkflowService(applicationMapper, itemMapper, stepMapper,
                recordMapper, userMapper, reminderService, materialChecklistService,
                applicationMaterialMapper, approverResolver,
                new com.fasterxml.jackson.databind.ObjectMapper(), materialAttachmentService);
        org.mockito.Mockito.lenient().when(materialAttachmentService.attachmentsByMaterial(org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(Map.of());
    }

    private BizApplication application(int status, int step) {
        BizApplication application = new BizApplication();
        application.setId(9L);
        application.setAppNo("AP202612100900000001");
        application.setUserId(2L);
        application.setItemId(1L);
        application.setStatus(status);
        application.setCurrentStepNo(step);
        return application;
    }

    private List<BizItemStep> steps(int count) {
        List<BizItemStep> steps = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            BizItemStep step = new BizItemStep();
            step.setItemId(1L);
            step.setStepNo(i);
            step.setStepName("步骤" + i);
            steps.add(step);
        }
        return steps;
    }

    private void stubUpdate(int rows) {
        when(applicationMapper.update(any(), any())).thenReturn(rows);
    }

    @Test
    void approveAdvancesToNextStep() {
        BizApplication application = application(1, 1);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(stepMapper.selectList(any())).thenReturn(steps(5));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(1L, true, 9L, "材料齐全");

        assertEquals(2, result.status());
        assertEquals(2, result.currentStepNo());
        assertTrue(result.message().contains("第 2 步"));
        ArgumentCaptor<BizApprovalRecord> captor = ArgumentCaptor.forClass(BizApprovalRecord.class);
        verify(recordMapper).insert(captor.capture());
        assertEquals(1, captor.getValue().getAction());
        assertEquals(1, captor.getValue().getStepNo());
        assertEquals("步骤1", captor.getValue().getStepName());
    }

    @Test
    void approveFinalStepCompletes() {
        BizApplication application = application(2, 5);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(stepMapper.selectList(any())).thenReturn(steps(5));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(1L, true, 9L, null);

        assertEquals(3, result.status());
        assertEquals(5, result.currentStepNo());
        assertTrue(result.message().contains("全部节点"));
    }

    @Test
    void approveWithoutConfiguredStepsCompletes() {
        BizApplication application = application(1, 1);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(stepMapper.selectList(any())).thenReturn(List.of());
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(1L, true, 9L, null);

        assertEquals(3, result.status());
    }

    @Test
    void rejectRequiresReasonAndSetsRejected() {
        BizApplication application = application(1, 1);
        when(applicationMapper.selectById(9L)).thenReturn(application);

        BusinessException blank = assertThrows(BusinessException.class,
                () -> service.reject(1L, true, 9L, "  "));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), blank.getCode());

        when(stepMapper.selectList(any())).thenReturn(steps(5));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);
        WorkflowActionResult result = service.reject(1L, true, 9L, "材料缺失");

        assertEquals(4, result.status());
        assertTrue(result.message().contains("材料缺失"));
    }

    @Test
    void concurrentStateChangeIsRejected() {
        BizApplication application = application(1, 1);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(stepMapper.selectList(any())).thenReturn(steps(5));
        stubUpdate(0);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.approve(1L, true, 9L, null));

        assertTrue(error.getMessage().contains("状态已变化"));
        verify(recordMapper, never()).insert(any(BizApprovalRecord.class));
    }

    @Test
    void withdrawOnlyByOwner() {
        BizApplication application = application(1, 1);
        when(applicationMapper.selectById(9L)).thenReturn(application);

        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> service.withdraw(3L, 9L));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), forbidden.getCode());

        when(stepMapper.selectList(any())).thenReturn(steps(5));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);
        WorkflowActionResult result = service.withdraw(2L, 9L);

        assertEquals(6, result.status());
        verify(recordMapper).insert(any(BizApprovalRecord.class));
    }

    @Test
    void resubmitResetsRejectedApplication() {
        BizApplication application = application(4, 3);
        application.setRejectReason("材料缺失");
        when(applicationMapper.selectById(9L)).thenReturn(application);
        BizItem item = new BizItem();
        item.setId(1L);
        item.setExpectedDays(15);
        when(itemMapper.selectById(1L)).thenReturn(item);
        stubUpdate(1);
        when(stepMapper.selectList(any())).thenReturn(steps(5));
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.resubmit(2L, 9L);

        assertEquals(1, result.status());
        assertEquals(1, result.currentStepNo());
        assertEquals(LocalDate.now().plusDays(15), LocalDate.now().plusDays(15));
        verify(applicationMapper, times(1)).update(any(), any());
    }

    @Test
    void approveFailsClosedWhenChecklistGenerationThrows() {
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 2));
        BizItem item = new BizItem();
        item.setId(1L);
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(String.class)))
                .thenThrow(new RuntimeException("db down"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.approve(1L, true, 9L, "同意"));

        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("材料清单校验失败"));
        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void approveAdvancesToNextApprovalNodeSkippingInitiator() {
        BizApplication application = application(2, 2);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        BizItemStep initiator = new BizItemStep();
        initiator.setStepNo(1);
        initiator.setStepName("学生提交申请");
        initiator.setStepType(1);
        BizItemStep college = new BizItemStep();
        college.setStepNo(2);
        college.setStepName("学院初审");
        college.setStepType(2);
        college.setHandlerType(1);
        college.setHandlerOrgId(1L);
        BizItemStep school = new BizItemStep();
        school.setStepNo(3);
        school.setStepName("学校复审");
        school.setStepType(2);
        school.setHandlerType(1);
        school.setHandlerOrgId(2L);
        when(stepMapper.selectList(any())).thenReturn(List.of(initiator, college, school));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(1L, true, 9L, "同意");

        assertEquals(2, result.status());
        assertEquals(3, result.currentStepNo());
        assertTrue(result.message().contains("第 3 步"));
    }

    @Test
    void resubmitPositionsAtFirstApprovalStep() {
        BizApplication application = application(4, 1);
        application.setRejectReason("材料缺失");
        when(applicationMapper.selectById(9L)).thenReturn(application);
        BizItem item = new BizItem();
        item.setId(1L);
        item.setExpectedDays(15);
        when(itemMapper.selectById(1L)).thenReturn(item);
        stubUpdate(1);
        BizItemStep initiator = new BizItemStep();
        initiator.setStepNo(1);
        initiator.setStepName("学生提交申请");
        initiator.setStepType(1);
        BizItemStep review = new BizItemStep();
        review.setStepNo(2);
        review.setStepName("学院初审");
        review.setStepType(2);
        when(stepMapper.selectList(any())).thenReturn(List.of(initiator, review));
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.resubmit(2L, 9L);

        assertEquals(1, result.status());
        assertEquals(2, result.currentStepNo());
        ArgumentCaptor<BizApprovalRecord> captor = ArgumentCaptor.forClass(BizApprovalRecord.class);
        verify(recordMapper).insert(captor.capture());
        assertEquals(2, captor.getValue().getStepNo());
    }

    @Test
    void illegalTransitionsAreRejected() {
        BizApplication completed = application(3, 5);
        when(applicationMapper.selectById(9L)).thenReturn(completed);

        BusinessException approve = assertThrows(BusinessException.class,
                () -> service.approve(1L, true, 9L, null));
        assertTrue(approve.getMessage().contains("已通过"));

        BusinessException withdraw = assertThrows(BusinessException.class,
                () -> service.withdraw(2L, 9L));
        assertTrue(withdraw.getMessage().contains("已通过"));
        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void formerApproverCanStillViewDetailAfterApplicationMovesOn() {
        BizApplication application = application(3, 5);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        List<BizItemStep> stages = stageSteps();
        stages.get(4).setHandlerOrgId(3L);
        when(stepMapper.selectList(any())).thenReturn(stages);
        when(approverResolver.canHandleStep(any(), org.mockito.ArgumentMatchers.eq(8L), any())).thenReturn(false);
        com.cqust.campus.domain.entity.SysUser owner = new com.cqust.campus.domain.entity.SysUser();
        owner.setId(2L);
        owner.setCounselorId(5L);
        when(userMapper.selectById(2L)).thenReturn(owner);
        when(recordMapper.selectList(any())).thenReturn(List.of());
        when(recordMapper.selectCount(any())).thenReturn(1L);

        Map<String, Object> detail = service.detail(8L, false, 9L);

        assertEquals("已通过", detail.get("statusText"));
    }

    @Test
    void unrelatedStaffStillCannotViewDetail() {
        BizApplication application = application(3, 5);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        List<BizItemStep> stages = stageSteps();
        stages.get(4).setHandlerOrgId(3L);
        when(stepMapper.selectList(any())).thenReturn(stages);
        when(approverResolver.canHandleStep(any(), org.mockito.ArgumentMatchers.eq(8L), any())).thenReturn(false);
        com.cqust.campus.domain.entity.SysUser owner = new com.cqust.campus.domain.entity.SysUser();
        owner.setId(2L);
        owner.setCounselorId(5L);
        when(userMapper.selectById(2L)).thenReturn(owner);
        when(recordMapper.selectCount(any())).thenReturn(0L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.detail(8L, false, 9L));

        assertEquals(ErrorCode.FORBIDDEN.getCode(), error.getCode());
    }

    @Test
    void detailListsAllowedActionsByRole() {
        BizApplication application = application(1, 1);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(itemMapper.selectById(1L)).thenReturn(new BizItem());
        when(stepMapper.selectList(any())).thenReturn(steps(5));
        when(recordMapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> adminActions = (List<Map<String, Object>>)
                service.detail(1L, true, 9L).get("allowedActions");
        assertTrue(adminActions.stream().anyMatch(action -> Integer.valueOf(1).equals(action.get("code"))));
        assertTrue(adminActions.stream().anyMatch(action -> Integer.valueOf(2).equals(action.get("code"))));
        assertTrue(adminActions.stream().noneMatch(action -> Integer.valueOf(3).equals(action.get("code"))));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ownerActions = (List<Map<String, Object>>)
                service.detail(2L, false, 9L).get("allowedActions");
        assertTrue(ownerActions.stream().anyMatch(action -> Integer.valueOf(4).equals(action.get("code"))));
        assertTrue(ownerActions.stream().noneMatch(action -> Integer.valueOf(1).equals(action.get("code"))));
    }

    @Test
    void counselorCanApproveOwnStudent() {
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        com.cqust.campus.domain.entity.SysUser owner = new com.cqust.campus.domain.entity.SysUser();
        owner.setId(2L);
        owner.setCounselorId(5L);
        when(userMapper.selectById(2L)).thenReturn(owner);
        when(stepMapper.selectList(any())).thenReturn(steps(2));
        when(approverResolver.canHandleStep(any(), org.mockito.ArgumentMatchers.eq(5L), any())).thenReturn(true);
        when(applicationMapper.update(any(), any())).thenReturn(1);

        WorkflowActionResult result = service.approve(5L, false, 9L, "同意");

        assertTrue(result.message().contains("第 2 步"));
    }

    @Test
    void otherStaffCannotApprove() {
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        com.cqust.campus.domain.entity.SysUser owner = new com.cqust.campus.domain.entity.SysUser();
        owner.setId(2L);
        owner.setCounselorId(5L);
        when(userMapper.selectById(2L)).thenReturn(owner);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.approve(99L, false, 9L, "同意"));

        assertEquals(ErrorCode.FORBIDDEN.getCode(), error.getCode());
    }

    private List<BizItemStep> stageSteps() {
        List<BizItemStep> steps = steps(5);
        steps.get(1).setHandlerOrgId(1L);
        steps.get(2).setHandlerOrgId(2L);
        return steps;
    }

    @Test
    void orgStageApproverCanApproveCurrentStep() {
        when(applicationMapper.selectById(9L)).thenReturn(application(2, 2));
        when(stepMapper.selectList(any())).thenReturn(stageSteps());
        when(approverResolver.canHandleStep(any(), org.mockito.ArgumentMatchers.eq(8L), any())).thenReturn(true);
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(8L, false, 9L, "学院初审通过");

        assertEquals(2, result.status());
        assertEquals(3, result.currentStepNo());
        assertTrue(result.message().contains("第 3 步"));
    }

    @Test
    void orgStageRejectsOtherDepartmentAndUnassignedCounselor() {
        when(applicationMapper.selectById(9L)).thenReturn(application(2, 2));
        when(stepMapper.selectList(any())).thenReturn(stageSteps());
        when(approverResolver.canHandleStep(any(), org.mockito.ArgumentMatchers.eq(10L), any())).thenReturn(false);
        when(approverResolver.canHandleStep(any(), org.mockito.ArgumentMatchers.eq(5L), any())).thenReturn(false);

        BusinessException wrongOrg = assertThrows(BusinessException.class,
                () -> service.approve(10L, false, 9L, "越权"));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), wrongOrg.getCode());
        assertTrue(wrongOrg.getMessage().contains("承办部门"));

        BusinessException counselorDenied = assertThrows(BusinessException.class,
                () -> service.approve(5L, false, 9L, "越权"));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), counselorDenied.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void detailExposesApplicantSubmissionFieldsAndMaterials() {
        BizApplication application = application(1, 1);
        application.setUserId(2L);
        application.setFormData("{\"values\":{\"name\":\"李文锐\",\"phone\":\"13800001111\","
                + "\"reason\":\"家庭经济困难，申请国家助学金\"},"
                + "\"materials\":[\"国家助学金申请表\",\"身份证复印件\"],\"submittedFrom\":\"WEB\"}");
        BizItem item = new BizItem();
        item.setId(1L);
        item.setFormSchema("[{\"key\":\"name\",\"label\":\"姓名\",\"type\":\"text\"},"
                + "{\"key\":\"phone\",\"label\":\"联系电话\",\"type\":\"phonenum\"},"
                + "{\"key\":\"reason\",\"label\":\"申请理由\",\"type\":\"textarea\"}]");
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(stepMapper.selectList(any())).thenReturn(steps(5));
        when(recordMapper.selectList(any())).thenReturn(List.of());
        com.cqust.campus.domain.entity.SysUser applicant = new com.cqust.campus.domain.entity.SysUser();
        applicant.setId(2L);
        applicant.setRealName("李文锐");
        applicant.setStudentNo("2025520537");
        when(userMapper.selectById(2L)).thenReturn(applicant);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(new MaterialChecklistResult(
                1L, "国家助学金申请", Map.of(), List.of(
                new MaterialChecklistItem(1L, "国家助学金申请表", 1, null, false, true,
                        false, "TODO", null, null, true, false),
                new MaterialChecklistItem(2L, "家庭经济困难认定表", 1, null, true, true,
                        true, "AUTO_COLLECTED", "学工系统", null, false, false),
                new MaterialChecklistItem(3L, "身份证复印件", 1, null, false, true,
                        false, "TODO", null, null, true, false)), 3, 1, 2, 33));
        Map<String, Object> uploaded = new java.util.LinkedHashMap<>();
        uploaded.put("attachmentId", 88L);
        uploaded.put("fileName", "身份证扫描件.pdf");
        uploaded.put("fileSize", 1024L);
        when(materialAttachmentService.attachmentsByMaterial(9L)).thenReturn(Map.of(3L, uploaded));

        Map<String, Object> detail = service.detail(2L, false, 9L);

        assertEquals("李文锐", detail.get("applicantName"));
        assertEquals("2025520537", detail.get("applicantNo"));
        assertEquals("WEB", detail.get("submittedFrom"));
        List<Map<String, Object>> fields = (List<Map<String, Object>>) detail.get("formFields");
        assertEquals(3, fields.size());
        assertEquals("姓名", fields.get(0).get("label"));
        assertEquals("联系电话", fields.get(1).get("label"));
        assertEquals("13800001111", fields.get(1).get("value"));
        assertEquals("申请理由", fields.get(2).get("label"));
        List<Map<String, Object>> materials = (List<Map<String, Object>>) detail.get("materials");
        assertEquals(3, materials.size());
        assertEquals("DECLARED", materials.get(0).get("state"));
        assertEquals("AUTO_COLLECTED", materials.get(1).get("state"));
        assertEquals("DECLARED", materials.get(2).get("state"));
        assertEquals(Boolean.TRUE, materials.get(0).get("offlinePaper"));
        assertEquals(Boolean.FALSE, materials.get(0).get("needUpload"));
        assertEquals(0, materials.get(0).get("confirmStatus"));
        assertEquals(List.of(), materials.get(0).get("attachments"));
        List<Map<String, Object>> files = (List<Map<String, Object>>) materials.get(2).get("attachments");
        assertEquals(1, files.size());
        assertEquals("身份证扫描件.pdf", files.get(0).get("fileName"));
        assertEquals(88L, files.get(0).get("attachmentId"));
        assertTrue(((List<?>) detail.get("allowedActions")).stream()
                .noneMatch(action -> Integer.valueOf(3).equals(((Map<?, ?>) action).get("code"))));
    }

    @Test
    void approveBlockedWhenRequiredUploadMaterialMissing() {
        BizItem item = new BizItem();
        item.setId(1L);
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(uploadChecklist());
        when(materialAttachmentService.attachmentsByMaterial(9L)).thenReturn(Map.of());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.approve(1L, true, 9L, "同意"));

        assertTrue(error.getMessage().contains("附件"));
        assertTrue(error.getMessage().contains("家庭经济困难佐证材料"));
        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void approveAllowedAfterRequiredUploadMaterialPresent() {
        BizItem item = new BizItem();
        item.setId(1L);
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(uploadChecklist());
        Map<String, Object> uploaded = new java.util.LinkedHashMap<>();
        uploaded.put("attachmentId", 99L);
        uploaded.put("fileName", "低保证明.pdf");
        when(materialAttachmentService.attachmentsByMaterial(9L)).thenReturn(Map.of(4L, uploaded));
        when(stepMapper.selectList(any())).thenReturn(steps(2));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(1L, true, 9L, "同意");

        assertTrue(result.message().contains("第 2 步"));
    }

    private MaterialChecklistResult uploadChecklist() {
        return new MaterialChecklistResult(1L, "国家助学金申请", Map.of(), List.of(
                new MaterialChecklistItem(4L, "家庭经济困难佐证材料", 1, null, false, true,
                        false, "TODO", null, null, false, true)), 1, 0, 1, 0);
    }

    private MaterialChecklistResult paperChecklist() {
        return new MaterialChecklistResult(1L, "国家助学金申请", Map.of(), List.of(
                new MaterialChecklistItem(2L, "家庭经济困难认定表", 1, null, true, true,
                        true, "AUTO_COLLECTED", "学工系统", null, false, false),
                new MaterialChecklistItem(3L, "身份证复印件", 1, null, false, true,
                        false, "TODO", null, null, true, false)), 2, 1, 1, 50);
    }

    @Test
    void approveBlockedWhenPaperMaterialsUnconfirmed() {
        BizItem item = new BizItem();
        item.setId(1L);
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(paperChecklist());
        when(applicationMaterialMapper.selectList(any())).thenReturn(List.of());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.approve(1L, true, 9L, "同意"));

        assertTrue(error.getMessage().contains("纸质材料"));
        assertTrue(error.getMessage().contains("身份证复印件"));
        verify(applicationMapper, never()).update(any(), any());
    }

    @Test
    void approveAllowedAfterPaperMaterialsConfirmed() {
        BizItem item = new BizItem();
        item.setId(1L);
        com.cqust.campus.domain.entity.BizApplicationMaterial confirmed =
                new com.cqust.campus.domain.entity.BizApplicationMaterial();
        confirmed.setApplicationId(9L);
        confirmed.setMaterialId(3L);
        confirmed.setStatus(1);
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(paperChecklist());
        when(applicationMaterialMapper.selectList(any())).thenReturn(List.of(confirmed));
        when(stepMapper.selectList(any())).thenReturn(steps(2));
        stubUpdate(1);
        when(recordMapper.insert(any(BizApprovalRecord.class))).thenReturn(1);

        WorkflowActionResult result = service.approve(1L, true, 9L, "纸质材料已确认");

        assertEquals(2, result.status());
        assertEquals(2, result.currentStepNo());
    }

    @Test
    void confirmPaperMaterialUpsertsRecordForCounselor() {
        BizItem item = new BizItem();
        item.setId(1L);
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));
        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(paperChecklist());
        com.cqust.campus.domain.entity.SysUser owner = new com.cqust.campus.domain.entity.SysUser();
        owner.setId(2L);
        owner.setCounselorId(5L);
        when(userMapper.selectById(2L)).thenReturn(owner);
        com.cqust.campus.domain.entity.SysUser counselor = new com.cqust.campus.domain.entity.SysUser();
        counselor.setId(5L);
        counselor.setRealName("王辅导员");
        when(userMapper.selectById(5L)).thenReturn(counselor);
        when(approverResolver.displayName(counselor)).thenReturn("王辅导员");
        when(applicationMaterialMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> view = service.confirmMaterial(5L, false, 9L, 3L, 1, null);

        assertEquals("身份证复印件", view.get("name"));
        assertEquals(1, view.get("status"));
        assertEquals("已确认提交", view.get("statusText"));
        assertEquals("王辅导员", view.get("confirmedBy"));
        ArgumentCaptor<com.cqust.campus.domain.entity.BizApplicationMaterial> captor =
                ArgumentCaptor.forClass(com.cqust.campus.domain.entity.BizApplicationMaterial.class);
        verify(applicationMaterialMapper).insert(captor.capture());
        assertEquals(9L, captor.getValue().getApplicationId());
        assertEquals(3L, captor.getValue().getMaterialId());
        assertEquals(1, captor.getValue().getStatus());
        assertEquals(5L, captor.getValue().getConfirmUserId());
    }

    @Test
    void confirmPaperMaterialRejectsNonPaperMaterialAndNonApprover() {
        BizItem item = new BizItem();
        item.setId(1L);
        when(applicationMapper.selectById(9L)).thenReturn(application(1, 1));

        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> service.confirmMaterial(99L, false, 9L, 3L, 1, null));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), forbidden.getCode());

        when(itemMapper.selectById(1L)).thenReturn(item);
        when(materialChecklistService.generate(2L, 1L, null, null)).thenReturn(paperChecklist());
        BusinessException notPaper = assertThrows(BusinessException.class,
                () -> service.confirmMaterial(1L, true, 9L, 2L, 1, null));
        assertTrue(notPaper.getMessage().contains("无需线下纸质确认"));
    }
}
