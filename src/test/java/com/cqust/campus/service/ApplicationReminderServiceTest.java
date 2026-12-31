package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizReminder;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizReminderMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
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
 * 节点提醒单测：节点变化落库、临期扫描幂等、派发状态流转、归属校验。
 */
@ExtendWith(MockitoExtension.class)
class ApplicationReminderServiceTest {

    @Mock
    private BizReminderMapper reminderMapper;
    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private SysUserMapper userMapper;

    private ApplicationReminderService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationReminderService(reminderMapper, applicationMapper, userMapper);
    }

    private BizApplication application(long id, int status, LocalDate deadline) {
        BizApplication application = new BizApplication();
        application.setId(id);
        application.setAppNo("AP20261210000000001");
        application.setUserId(2L);
        application.setItemId(1L);
        application.setStatus(status);
        application.setCurrentStepNo(1);
        application.setDeadlineDate(deadline);
        return application;
    }

    @Test
    void notifyNodeReachedInsertsPendingReminder() {
        service.notifyNodeReached(9L, 2L, "办件已进入第 2 步");

        ArgumentCaptor<BizReminder> captor = ArgumentCaptor.forClass(BizReminder.class);
        verify(reminderMapper).insert(captor.capture());
        BizReminder reminder = captor.getValue();
        assertEquals(9L, reminder.getApplicationId());
        assertEquals(2L, reminder.getUserId());
        assertEquals(ApplicationReminderService.TYPE_NODE_REACHED, reminder.getReminderType());
        assertEquals(0, reminder.getStatus());
        assertTrue(reminder.getContent().contains("第 2 步"));
        assertTrue(reminder.getRemindAt() != null);
    }

    @Test
    void scanDeadlineSoonCreatesReminderForNearDeadline() {
        BizApplication near = application(9L, 2, LocalDate.now().plusDays(1));
        BizApplication far = application(10L, 1, LocalDate.now().plusDays(1));
        when(applicationMapper.selectList(any())).thenReturn(List.of(near, far));
        when(reminderMapper.selectCount(any())).thenReturn(0L);

        int created = service.scanDeadlineSoon(LocalDate.now().plusDays(2));

        assertEquals(2, created);
        ArgumentCaptor<BizReminder> captor = ArgumentCaptor.forClass(BizReminder.class);
        verify(reminderMapper, times(2)).insert(captor.capture());
        BizReminder reminder = captor.getAllValues().get(0);
        assertEquals(ApplicationReminderService.TYPE_DEADLINE_SOON, reminder.getReminderType());
        assertTrue(reminder.getContent().contains("剩余 1 天"));
    }

    @Test
    void scanDeadlineSoonSkipsDuplicateSameDay() {
        when(applicationMapper.selectList(any()))
                .thenReturn(List.of(application(9L, 1, LocalDate.now())));
        when(reminderMapper.selectCount(any())).thenReturn(1L);

        int created = service.scanDeadlineSoon(LocalDate.now().plusDays(2));

        assertEquals(0, created);
        verify(reminderMapper, never()).insert(any(BizReminder.class));
    }

    @Test
    void dispatchDueMarksSentAndMocksChannels() {
        BizReminder reminder = new BizReminder();
        reminder.setId(5L);
        reminder.setUserId(2L);
        reminder.setReminderType(ApplicationReminderService.TYPE_NODE_REACHED);
        reminder.setContent("测试提醒");
        reminder.setStatus(0);
        reminder.setRemindAt(LocalDateTime.now().minusMinutes(1));
        when(reminderMapper.selectList(any())).thenReturn(List.of(reminder));
        when(reminderMapper.update(any(), any())).thenReturn(1);
        SysUser user = new SysUser();
        user.setId(2L);
        user.setPhone("13812345678");
        when(userMapper.selectById(2L)).thenReturn(user);

        int sent = service.dispatchDue();

        assertEquals(1, sent);
        verify(reminderMapper, times(1)).update(any(), any());
    }

    @Test
    void dispatchDueSkipsAlreadySentByConcurrent() {
        BizReminder reminder = new BizReminder();
        reminder.setId(5L);
        reminder.setUserId(2L);
        reminder.setStatus(0);
        when(reminderMapper.selectList(any())).thenReturn(List.of(reminder));
        when(reminderMapper.update(any(), any())).thenReturn(0);

        int sent = service.dispatchDue();

        assertEquals(0, sent);
        verify(userMapper, never()).selectById(any());
    }

    @Test
    void markReadRejectsOtherUser() {
        BizReminder reminder = new BizReminder();
        reminder.setId(5L);
        reminder.setUserId(99L);
        reminder.setStatus(1);
        when(reminderMapper.selectById(5L)).thenReturn(reminder);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.markRead(2L, 5L));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), exception.getCode());
    }

    @Test
    void markReadUpdatesStatusForOwner() {
        BizReminder reminder = new BizReminder();
        reminder.setId(5L);
        reminder.setUserId(2L);
        reminder.setStatus(1);
        when(reminderMapper.selectById(5L)).thenReturn(reminder);

        service.markRead(2L, 5L);

        verify(reminderMapper).update(any(), any());
    }

    @Test
    void unreadCountTreatsPendingAndSentAsUnread() {
        when(reminderMapper.selectCount(any())).thenReturn(3L);

        assertEquals(3L, service.unreadCount(2L));
    }

    @Test
    void triggerScanReportsCounts() {
        when(applicationMapper.selectList(any())).thenReturn(List.of());
        when(reminderMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.triggerScan();

        assertEquals(0, result.get("deadlineCreated"));
        assertEquals(0, result.get("dispatched"));
    }
}
