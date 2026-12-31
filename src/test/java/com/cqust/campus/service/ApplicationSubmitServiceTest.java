package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 办件提交单测：编号与状态机初始化、重复办件返回、锁占用、必填与手机号校验。
 */
@ExtendWith(MockitoExtension.class)
class ApplicationSubmitServiceTest {

    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private BizItemStepMapper stepMapper;
    @Mock
    private FormSchemaService formSchemaService;
    @Mock
    private ApplicationPrecheckService precheckService;
    @Mock
    private ApplicationReminderService reminderService;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private MaterialAttachmentService materialAttachmentService;

    private ApplicationSubmitService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationSubmitService(itemMapper, applicationMapper, stepMapper,
                org.mockito.Mockito.mock(com.cqust.campus.mapper.SysUserMapper.class),
                formSchemaService, precheckService, reminderService, redisTemplate, new ObjectMapper(),
                materialAttachmentService);
        org.mockito.Mockito.lenient().when(precheckService.checkEligibility(any(), anyMap()))
                .thenReturn(ApplicationPrecheckService.EligibilityResult.pass("资格校验通过"));
        org.mockito.Mockito.lenient().when(precheckService.checkMaterials(anyLong(), any(), anyMap(), any(), any()))
                .thenReturn(ApplicationPrecheckService.MaterialResult.pass(List.of()));
        org.mockito.Mockito.lenient().when(materialAttachmentService.validateForSubmit(anyLong(), anyLong(), any()))
                .thenReturn(Map.of());
    }

    private BizItem item() {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemName("国家助学金申请");
        item.setStatus(1);
        item.setOnlineAvailable(1);
        item.setExpectedDays(15);
        return item;
    }

    private Map<String, Object> formDefinition() {
        Map<String, Object> name = new LinkedHashMap<>();
        name.put("key", "name");
        name.put("label", "姓名");
        name.put("type", "text");
        name.put("required", false);
        name.put("readonly", true);
        name.put("prefillValue", "李文锐");
        Map<String, Object> phone = new LinkedHashMap<>();
        phone.put("key", "phone");
        phone.put("label", "联系电话");
        phone.put("type", "phonenum");
        phone.put("required", true);
        phone.put("readonly", false);
        Map<String, Object> reason = new LinkedHashMap<>();
        reason.put("key", "reason");
        reason.put("label", "申请理由");
        reason.put("type", "textarea");
        reason.put("required", true);
        reason.put("readonly", false);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("profile", Map.of("name", "李文锐"));
        result.put("fields", List.of(name, phone, reason));
        return result;
    }

    private BizApplication existing() {
        BizApplication application = new BizApplication();
        application.setId(88L);
        application.setAppNo("AP202612100800000001");
        application.setUserId(2L);
        application.setItemId(1L);
        application.setStatus(1);
        application.setCurrentStepNo(1);
        application.setDeadlineDate(LocalDate.now().plusDays(15));
        return application;
    }

    private void stubLock(Boolean acquired) {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(acquired);
    }

    @Test
    void submitsApplicationWithNumberAndInitialState() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        when(applicationMapper.selectOne(any())).thenReturn(null);
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        when(applicationMapper.insert(any(BizApplication.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, BizApplication.class).setId(100L);
            return 1;
        });

        ApplicationSubmitResult result = service.submit(2L, 1L,
                Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金"));

        assertFalse(result.duplicate());
        assertEquals(100L, result.applicationId());
        assertTrue(result.appNo().startsWith("AP"));
        assertEquals(20, result.appNo().length());
        assertEquals(1, result.status());
        assertEquals(1, result.currentStepNo());
        assertEquals(LocalDate.now().plusDays(15).toString(), result.deadlineDate());

        ArgumentCaptor<BizApplication> captor = ArgumentCaptor.forClass(BizApplication.class);
        verify(applicationMapper).insert(captor.capture());
        assertEquals(1, captor.getValue().getStatus());
        assertEquals(1, captor.getValue().getCurrentStepNo());
        assertTrue(captor.getValue().getFormData().contains("13800138000"));
        verify(redisTemplate).delete(eq("biz:submit:2:1"));
    }

    @Test
    void submitsStartingAtFirstApprovalStepSkippingInitiator() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        when(applicationMapper.selectOne(any())).thenReturn(null);
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        BizItemStep initiator = new BizItemStep();
        initiator.setStepNo(1);
        initiator.setStepName("学生提交申请");
        initiator.setStepType(1);
        BizItemStep review = new BizItemStep();
        review.setStepNo(2);
        review.setStepName("学院初审");
        review.setStepType(2);
        review.setHandlerType(1);
        review.setHandlerOrgId(1L);
        when(stepMapper.selectList(any())).thenReturn(List.of(initiator, review));
        when(applicationMapper.insert(any(BizApplication.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, BizApplication.class).setId(101L);
            return 1;
        });

        ApplicationSubmitResult result = service.submit(2L, 1L,
                Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金"));

        assertEquals(1, result.status());
        assertEquals(2, result.currentStepNo());
        ArgumentCaptor<BizApplication> captor = ArgumentCaptor.forClass(BizApplication.class);
        verify(applicationMapper).insert(captor.capture());
        assertEquals(2, captor.getValue().getCurrentStepNo());
        verify(reminderService).notifyNodeReached(org.mockito.ArgumentMatchers.eq(101L),
                org.mockito.ArgumentMatchers.eq(2L),
                org.mockito.ArgumentMatchers.contains("第 2 步（学院初审）"));
    }

    @Test
    void rejectsDuplicateSubmissionInSameAcademicYear() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        BizApplication approved = existing();
        approved.setStatus(3);
        approved.setAcademicYear("2025-2026");
        when(applicationMapper.selectOne(any())).thenReturn(null, approved);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(2L, 1L,
                        Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金")));

        assertTrue(error.getMessage().contains("每学年仅可申请一次"));
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void returnsExistingWhenActiveApplicationPresent() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        when(applicationMapper.selectOne(any())).thenReturn(existing());

        ApplicationSubmitResult result = service.submit(2L, 1L,
                Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金"));

        assertTrue(result.duplicate());
        assertEquals("AP202612100800000001", result.appNo());
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void lockBusyWithActiveApplicationReturnsDuplicate() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(false);
        when(applicationMapper.selectOne(any())).thenReturn(existing());

        ApplicationSubmitResult result = service.submit(2L, 1L,
                Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金"));

        assertTrue(result.duplicate());
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void lockBusyWithoutApplicationRejects() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(false);
        when(applicationMapper.selectOne(any())).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(2L, 1L,
                        Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金")));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("提交处理中"));
    }

    @Test
    void rejectsMissingRequiredFields() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(2L, 1L, Map.of()));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("申请理由"));
        assertTrue(error.getMessage().contains("联系电话"));
    }

    @Test
    void rejectsInvalidPhone() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(2L, 1L,
                        Map.of("phone", "123", "reason", "家庭经济困难，申请国家助学金")));

        assertTrue(error.getMessage().contains("格式不正确"));
    }

    @Test
    void rejectsWhenEligibilityPrecheckFails() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        when(precheckService.checkEligibility(any(), anyMap())).thenReturn(
                ApplicationPrecheckService.EligibilityResult.reject(List.of(), List.of("需完成家庭经济困难认定"),
                        "暂不满足办理条件：需完成家庭经济困难认定。"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(2L, 1L,
                        Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金")));

        assertTrue(error.getMessage().contains("暂不满足办理条件"));
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void rejectsWhenMaterialsIncomplete() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        when(precheckService.checkMaterials(anyLong(), any(), anyMap(), any(), any())).thenReturn(
                ApplicationPrecheckService.MaterialResult.reject(List.of("身份证复印件"), List.of("身份证复印件")));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(2L, 1L,
                        Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金")));

        assertTrue(error.getMessage().contains("材料不完整"));
        assertTrue(error.getMessage().contains("身份证复印件"));
        verify(applicationMapper, never()).insert(any(BizApplication.class));
    }

    @Test
    void passesProvidedMaterialsIntoMaterialPrecheck() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        when(applicationMapper.selectOne(any())).thenReturn(null);
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        when(applicationMapper.insert(any(BizApplication.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, BizApplication.class).setId(100L);
            return 1;
        });

        service.submit(2L, 1L,
                Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金"),
                List.of("身份证复印件", "国家助学金申请表"));

        verify(precheckService).checkMaterials(eq(2L), any(), anyMap(),
                eq(List.of("身份证复印件", "国家助学金申请表")), any());
        ArgumentCaptor<BizApplication> captor = ArgumentCaptor.forClass(BizApplication.class);
        verify(applicationMapper).insert(captor.capture());
        assertTrue(captor.getValue().getFormData().contains("\"materials\":[\"身份证复印件\",\"国家助学金申请表\"]"));
    }

    @Test
    void ignoresClientOverrideOnReadonlyProfileFields() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        when(applicationMapper.selectOne(any())).thenReturn(null);
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        when(applicationMapper.insert(any(BizApplication.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, BizApplication.class).setId(100L);
            return 1;
        });

        // 客户端伪造只读档案字段 name，并顺带检查资格校验拿到的是档案值
        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", "冒名顶替");
        values.put("phone", "13800138000");
        values.put("reason", "家庭经济困难，申请国家助学金");
        service.submit(2L, 1L, values);

        ArgumentCaptor<BizApplication> captor = ArgumentCaptor.forClass(BizApplication.class);
        verify(applicationMapper).insert(captor.capture());
        assertTrue(captor.getValue().getFormData().contains("\"name\":\"李文锐\""));
        assertFalse(captor.getValue().getFormData().contains("冒名顶替"));
    }

    @Test
    void submitsWithUploadedAttachmentsAndBindsToApplication() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(2L, 1L)).thenReturn(formDefinition());
        stubLock(true);
        when(applicationMapper.selectOne(any())).thenReturn(null);
        when(applicationMapper.selectCount(any())).thenReturn(0L);
        when(applicationMapper.insert(any(BizApplication.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, BizApplication.class).setId(100L);
            return 1;
        });
        com.cqust.campus.domain.entity.SysAttachment attachment = new com.cqust.campus.domain.entity.SysAttachment();
        attachment.setId(77L);
        attachment.setBizType(MaterialAttachmentService.BIZ_TYPE);
        attachment.setUploaderId(2L);
        attachment.setFileName("低保证明.pdf");
        Map<Long, com.cqust.campus.domain.entity.SysAttachment> validated = Map.of(12L, attachment);
        when(materialAttachmentService.validateForSubmit(2L, 1L, Map.of(12L, 77L))).thenReturn(validated);

        service.submit(2L, 1L,
                Map.of("phone", "13800138000", "reason", "家庭经济困难，申请国家助学金"),
                List.of("身份证复印件"), Map.of(12L, 77L));

        verify(precheckService).checkMaterials(eq(2L), any(), anyMap(),
                eq(List.of("身份证复印件")), eq(java.util.Set.of(12L)));
        verify(materialAttachmentService).bindToApplication(100L, validated);
    }
}
