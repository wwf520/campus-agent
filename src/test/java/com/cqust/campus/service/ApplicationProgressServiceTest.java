package com.cqust.campus.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 进度查询单测：我的办件分页组装与动态时间线事件合并。
 */
@ExtendWith(MockitoExtension.class)
class ApplicationProgressServiceTest {

    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private BizApprovalRecordMapper recordMapper;
    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private BizItemStepMapper stepMapper;
    @Mock
    private com.cqust.campus.mapper.SysUserMapper userMapper;
    @Mock
    private com.cqust.campus.mapper.SysOrgMapper orgMapper;
    @Mock
    private ApplicationWorkflowService workflowService;
    @Mock
    private ApproverResolver approverResolver;

    private ApplicationProgressService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationProgressService(applicationMapper, recordMapper, itemMapper, stepMapper,
                userMapper, orgMapper, workflowService, approverResolver);
    }

    private BizApplication application(long id, long itemId, int status, int step) {
        BizApplication application = new BizApplication();
        application.setId(id);
        application.setAppNo("AP2026121000000000" + id);
        application.setUserId(2L);
        application.setItemId(itemId);
        application.setStatus(status);
        application.setCurrentStepNo(step);
        application.setSubmittedAt(LocalDateTime.now().minusDays(2));
        application.setUpdatedAt(LocalDateTime.now());
        application.setDeadlineDate(LocalDate.now().plusDays(5));
        return application;
    }

    private BizItem item(long id, String name) {
        BizItem item = new BizItem();
        item.setId(id);
        item.setItemName(name);
        return item;
    }

    private List<BizItemStep> steps(long itemId, int count) {
        return java.util.stream.IntStream.rangeClosed(1, count).mapToObj(no -> {
            BizItemStep step = new BizItemStep();
            step.setItemId(itemId);
            step.setStepNo(no);
            step.setStepName("步骤" + no);
            return step;
        }).toList();
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageMyAssemblesProgressAndActions() {
        Page<BizApplication> page = new Page<>(1, 10);
        page.setRecords(List.of(
                application(1L, 10L, 3, 5),
                application(2L, 11L, 4, 1)));
        page.setTotal(2);
        when(applicationMapper.selectPage(any(), any())).thenReturn(page);
        when(itemMapper.selectBatchIds(any())).thenReturn(List.of(
                item(10L, "国家助学金申请"), item(11L, "请假申请")));
        when(stepMapper.selectList(any())).thenReturn(List.of(
                steps(10L, 1).get(0), steps(10L, 1).get(0), steps(10L, 1).get(0),
                steps(10L, 1).get(0), steps(10L, 1).get(0),
                steps(11L, 1).get(0), steps(11L, 1).get(0), steps(11L, 1).get(0)));

        Map<String, Object> result = service.pageMy(2L, null, null, 1, 10);

        assertEquals(2L, result.get("total"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals(2, rows.size());
        Map<String, Object> passed = rows.get(0);
        assertEquals("国家助学金申请", passed.get("itemName"));
        assertEquals("已通过", passed.get("statusText"));
        assertEquals(100, passed.get("progressPercent"));
        assertTrue(((List<?>) passed.get("allowedActions")).isEmpty());

        Map<String, Object> rejected = rows.get(1);
        assertEquals("已驳回", rejected.get("statusText"));
        assertEquals(0, rejected.get("progressPercent"));
        List<Map<String, Object>> actions = (List<Map<String, Object>>) rejected.get("allowedActions");
        assertEquals(1, actions.size());
        assertEquals("重提", actions.get(0).get("label"));
    }

    @Test
    void deleteCanceledRejectsNonCanceled() {
        BizApplication application = application(9L, 10L, 3, 5);
        application.setUserId(2L);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        com.cqust.campus.common.exception.BusinessException error =
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.cqust.campus.common.exception.BusinessException.class,
                        () -> service.deleteCanceled(2L, 9L));
        assertEquals(com.cqust.campus.common.api.ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void deleteCanceledRejectsOtherUser() {
        BizApplication application = application(9L, 10L, 6, 1);
        application.setUserId(99L);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        com.cqust.campus.common.exception.BusinessException error =
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.cqust.campus.common.exception.BusinessException.class,
                        () -> service.deleteCanceled(2L, 9L));
        assertEquals(com.cqust.campus.common.api.ErrorCode.FORBIDDEN.getCode(), error.getCode());
    }

    @Test
    void deleteCanceledRemovesOwnedCanceledApplication() {
        BizApplication application = application(9L, 10L, 6, 1);
        application.setUserId(2L);
        when(applicationMapper.selectById(9L)).thenReturn(application);
        when(applicationMapper.deleteById(9L)).thenReturn(1);

        service.deleteCanceled(2L, 9L);

        org.mockito.Mockito.verify(applicationMapper).deleteById(9L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void timelineMergesSubmitRecordsCurrentAndDeadline() {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("applicationId", 9L);
        detail.put("status", 2);
        detail.put("currentStepNo", 2);
        detail.put("submittedAt", LocalDateTime.now().minusHours(5));
        detail.put("updatedAt", LocalDateTime.now().minusHours(1));
        detail.put("deadlineDate", LocalDate.now().plusDays(3));
        detail.put("steps", steps(10L, 3));
        BizApprovalRecord record = new BizApprovalRecord();
        record.setStepNo(1);
        record.setAction(1);
        record.setRemark("材料齐全");
        record.setHandledAt(LocalDateTime.now().minusHours(3));
        detail.put("records", List.of(record));
        detail.put("allowedActions", List.of());
        when(workflowService.detail(2L, false, 9L)).thenReturn(detail);

        Map<String, Object> result = service.timeline(2L, false, 9L);

        List<Map<String, Object>> events = (List<Map<String, Object>>) result.get("events");
        assertEquals(4, events.size());
        assertEquals("SUBMIT", events.get(0).get("type"));
        assertEquals("APPROVE", events.get(1).get("type"));
        assertEquals("CURRENT", events.get(2).get("type"));
        assertTrue(String.valueOf(events.get(2).get("title")).contains("第 2 步"));
        assertEquals("DEADLINE", events.get(3).get("type"));
        assertEquals("预计办结日期", events.get(3).get("title"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void timelineOmitsCurrentForFinishedApplication() {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("applicationId", 9L);
        detail.put("status", 3);
        detail.put("currentStepNo", 5);
        detail.put("submittedAt", LocalDateTime.now().minusDays(3));
        detail.put("updatedAt", LocalDateTime.now().minusDays(1));
        detail.put("deadlineDate", LocalDate.now());
        detail.put("steps", steps(10L, 5));
        BizApprovalRecord approve = new BizApprovalRecord();
        approve.setStepNo(5);
        approve.setAction(1);
        approve.setHandledAt(LocalDateTime.now().minusDays(1));
        detail.put("records", List.of(approve));
        detail.put("allowedActions", List.of());
        when(workflowService.detail(2L, false, 9L)).thenReturn(detail);

        Map<String, Object> result = service.timeline(2L, false, 9L);

        List<Map<String, Object>> events = (List<Map<String, Object>>) result.get("events");
        assertEquals(2, events.size());
        assertEquals("SUBMIT", events.get(0).get("type"));
        assertEquals("APPROVE", events.get(1).get("type"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pagePendingFiltersByCounselorStudents() {
        com.cqust.campus.domain.entity.SysUser student = new com.cqust.campus.domain.entity.SysUser();
        student.setId(2L);
        student.setCounselorId(5L);
        student.setRealName("李文锐");
        com.cqust.campus.domain.entity.SysUser counselor = new com.cqust.campus.domain.entity.SysUser();
        counselor.setId(5L);
        when(userMapper.selectById(5L)).thenReturn(counselor);
        when(approverResolver.roleRelations(5L)).thenReturn(List.of());
        Page<BizApplication> page = new Page<>(1, 10);
        page.setRecords(List.of(application(1L, 10L, 1, 2)));
        page.setTotal(1);
        when(applicationMapper.selectPage(any(), any())).thenReturn(page);
        when(itemMapper.selectBatchIds(any())).thenReturn(List.of(item(10L, "国家助学金申请")));
        when(stepMapper.selectList(any())).thenReturn(steps(10L, 5));
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(student));

        Map<String, Object> result = service.pagePending(5L, false, 1, 10);

        assertEquals(1L, result.get("total"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals("国家助学金申请", rows.get(0).get("itemName"));
        assertEquals("李文锐", rows.get(0).get("applicantName"));
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.QueryWrapper> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.QueryWrapper.class);
        verify(applicationMapper).selectPage(any(), captor.capture());
        assertTrue(captor.getValue().getCustomSqlSegment().contains("cu.counselor_id = 5"));
    }

    @Test
    void pagePendingUsesSqlPagingAndReturnsEmptyWhenNoMatch() {
        when(userMapper.selectById(5L)).thenReturn(null);
        when(approverResolver.roleRelations(5L)).thenReturn(List.of());
        Page<BizApplication> page = new Page<>(1, 10);
        page.setRecords(List.of());
        page.setTotal(0);
        when(applicationMapper.selectPage(any(), any())).thenReturn(page);

        Map<String, Object> result = service.pagePending(5L, false, 1, 10);

        assertEquals(0L, result.get("total"));
        assertEquals(List.of(), result.get("records"));
        verify(applicationMapper, never()).selectList(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void pagePendingBuildsOrgRoleMemberAndCounselorSqlConditions() {
        com.cqust.campus.domain.entity.SysUser teacher = new com.cqust.campus.domain.entity.SysUser();
        teacher.setId(8L);
        teacher.setOrgId(1L);
        when(userMapper.selectById(8L)).thenReturn(teacher);
        when(approverResolver.isStaff(8L)).thenReturn(true);
        when(approverResolver.ancestorOrgIds(1L)).thenReturn(List.of(1L, 99L));
        com.cqust.campus.domain.entity.SysUserRole relation = new com.cqust.campus.domain.entity.SysUserRole();
        relation.setUserId(8L);
        relation.setRoleId(9L);
        relation.setOrgId(2L);
        when(approverResolver.roleRelations(8L)).thenReturn(List.of(relation));
        when(approverResolver.orgSubtreeIds(2L)).thenReturn(new java.util.LinkedHashSet<>(List.of(2L, 22L)));
        Page<BizApplication> page = new Page<>(1, 10);
        page.setRecords(List.of());
        page.setTotal(0);
        when(applicationMapper.selectPage(any(), any())).thenReturn(page);

        service.pagePending(8L, false, 1, 10);

        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.QueryWrapper> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.QueryWrapper.class);
        verify(applicationMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getCustomSqlSegment();
        assertTrue(sql.contains("handler_org_id IN (1,99)"));
        assertTrue(sql.contains("handler_role_id = 9"));
        assertTrue(sql.contains("au.org_id IN (2,22)"));
        assertTrue(sql.contains("handler_user_id = 8"));
        assertTrue(sql.contains("cu.counselor_id = 8"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageHandledListsApplicationsApprovedByOperatorIncludingPassedOnes() {
        BizApprovalRecord first = new BizApprovalRecord();
        first.setApplicationId(1L);
        first.setHandlerUserId(8L);
        first.setAction(1);
        first.setHandledAt(LocalDateTime.now().minusDays(1));
        BizApprovalRecord duplicate = new BizApprovalRecord();
        duplicate.setApplicationId(1L);
        duplicate.setHandlerUserId(8L);
        duplicate.setAction(1);
        duplicate.setHandledAt(LocalDateTime.now().minusDays(1));
        BizApprovalRecord second = new BizApprovalRecord();
        second.setApplicationId(2L);
        second.setHandlerUserId(8L);
        second.setAction(1);
        second.setHandledAt(LocalDateTime.now().minusHours(2));
        when(recordMapper.selectList(any())).thenReturn(List.of(first, duplicate, second));
        Page<BizApplication> page = new Page<>(1, 10);
        page.setRecords(List.of(application(2L, 10L, 3, 5)));
        page.setTotal(1);
        when(applicationMapper.selectPage(any(), any())).thenReturn(page);
        when(itemMapper.selectBatchIds(any())).thenReturn(List.of(item(10L, "国家助学金申请")));
        when(stepMapper.selectList(any())).thenReturn(steps(10L, 5));
        com.cqust.campus.domain.entity.SysUser applicant = new com.cqust.campus.domain.entity.SysUser();
        applicant.setId(2L);
        applicant.setRealName("李文锐");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(applicant));

        Map<String, Object> result = service.pageHandled(8L, 1, null, 1, 10);

        assertEquals(1L, result.get("total"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals(1, rows.size());
        assertEquals("国家助学金申请", rows.get(0).get("itemName"));
        assertEquals("已通过", rows.get(0).get("statusText"));
        assertEquals("李文锐", rows.get(0).get("applicantName"));
        assertEquals(1, rows.get(0).get("myAction"));
        assertEquals("已通过", rows.get(0).get("myStatusText"));
        assertEquals(second.getHandledAt(), rows.get(0).get("myHandledAt"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageHandledUsesOwnLatestActionAndFiltersByAction() {
        BizApprovalRecord approved = new BizApprovalRecord();
        approved.setId(1L);
        approved.setApplicationId(5L);
        approved.setHandlerUserId(8L);
        approved.setAction(1);
        approved.setHandledAt(LocalDateTime.now().minusHours(2));
        BizApprovalRecord rejected = new BizApprovalRecord();
        rejected.setId(2L);
        rejected.setApplicationId(5L);
        rejected.setHandlerUserId(8L);
        rejected.setAction(2);
        rejected.setHandledAt(LocalDateTime.now().minusHours(1));
        when(recordMapper.selectList(any())).thenReturn(List.of(approved, rejected));

        Map<String, Object> filteredOut = service.pageHandled(8L, 1, null, 1, 10);
        assertEquals(0L, filteredOut.get("total"));
        verify(applicationMapper, never()).selectPage(any(), any());

        Page<BizApplication> page = new Page<>(1, 10);
        page.setRecords(List.of(application(5L, 10L, 2, 1)));
        page.setTotal(1);
        when(applicationMapper.selectPage(any(), any())).thenReturn(page);
        when(itemMapper.selectBatchIds(any())).thenReturn(List.of(item(10L, "请假申请")));
        when(stepMapper.selectList(any())).thenReturn(steps(10L, 3));
        com.cqust.campus.domain.entity.SysUser applicant = new com.cqust.campus.domain.entity.SysUser();
        applicant.setId(2L);
        applicant.setRealName("李文锐");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(applicant));

        Map<String, Object> result = service.pageHandled(8L, 2, null, 1, 10);

        assertEquals(1L, result.get("total"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals(1, rows.size());
        assertEquals(2, rows.get(0).get("myAction"));
        assertEquals("已驳回", rows.get(0).get("myStatusText"));
        assertEquals(rejected.getHandledAt(), rows.get(0).get("myHandledAt"));
        assertEquals("审核中", rows.get(0).get("statusText"));
    }

    @Test
    void pageHandledEmptyWhenOperatorNeverApproved() {
        when(recordMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.pageHandled(8L, null, null, 1, 10);

        assertEquals(0L, result.get("total"));
        assertEquals(List.of(), result.get("records"));
        verify(applicationMapper, never()).selectPage(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void timelineShowsTeacherNamesForApprovedAndCurrentNodes() {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("applicationId", 9L);
        detail.put("status", 2);
        detail.put("currentStepNo", 2);
        detail.put("submittedAt", LocalDateTime.now().minusHours(5));
        detail.put("updatedAt", LocalDateTime.now().minusHours(1));
        detail.put("deadlineDate", LocalDate.now().plusDays(3));
        List<BizItemStep> steps = new java.util.ArrayList<>(steps(10L, 3));
        steps.get(1).setHandlerOrgId(1L);
        detail.put("steps", steps);
        BizApprovalRecord record = new BizApprovalRecord();
        record.setStepNo(1);
        record.setAction(1);
        record.setHandlerUserId(5L);
        record.setRemark("材料齐全");
        record.setHandledAt(LocalDateTime.now().minusHours(3));
        detail.put("records", List.of(record));
        detail.put("allowedActions", List.of());
        when(workflowService.detail(2L, false, 9L)).thenReturn(detail);
        com.cqust.campus.domain.entity.SysUser teacher = new com.cqust.campus.domain.entity.SysUser();
        teacher.setId(5L);
        teacher.setRealName("王辅导员");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(teacher));
        when(approverResolver.displayName(teacher)).thenReturn("王辅导员");
        when(approverResolver.handlerLabel(any(), any())).thenReturn("李老师（学院初审）");

        Map<String, Object> result = service.timeline(2L, false, 9L);

        List<Map<String, Object>> events = (List<Map<String, Object>>) result.get("events");
        Map<String, Object> approve = events.stream()
                .filter(item -> "APPROVE".equals(item.get("type"))).findFirst().orElseThrow();
        assertEquals("审批人：王辅导员；材料齐全", approve.get("description"));
        Map<String, Object> current = events.stream()
                .filter(item -> "CURRENT".equals(item.get("type"))).findFirst().orElseThrow();
        assertEquals("待 李老师（学院初审） 处理", current.get("description"));
    }
}
