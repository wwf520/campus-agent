package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizReminder;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizReminderMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * P3-09 节点提醒：节点变化即写 biz_reminder；定时扫描临期办件；
 * 定时派发待发送提醒（站内信与短信均为 Mock，写日志并更新状态）。
 */
@Service
public class ApplicationReminderService {

    public static final String TYPE_NODE_REACHED = "NODE_REACHED";
    public static final String TYPE_DEADLINE_SOON = "DEADLINE_SOON";
    public static final String TYPE_MATERIAL_MISSING = "MATERIAL_MISSING";

    private static final Logger log = LoggerFactory.getLogger(ApplicationReminderService.class);

    private final BizReminderMapper reminderMapper;
    private final BizApplicationMapper applicationMapper;
    private final SysUserMapper userMapper;

    public ApplicationReminderService(BizReminderMapper reminderMapper,
                                      BizApplicationMapper applicationMapper,
                                      SysUserMapper userMapper) {
        this.reminderMapper = reminderMapper;
        this.applicationMapper = applicationMapper;
        this.userMapper = userMapper;
    }

    /**
     * 节点变化提醒（提交、推进、通过、驳回、重提），立即到期、由派发任务发出。
     */
    public void notifyNodeReached(long applicationId, long userId, String content) {
        create(applicationId, userId, TYPE_NODE_REACHED, content, dueNow());
        log.info("节点提醒已创建 applicationId={} userId={} content={}", applicationId, userId, content);
    }

    /**
     * 扫描临期办件（默认截止前 2 天），同一办件同一天只生成一条，避免重复打扰。
     */
    @Scheduled(cron = "0 0 8 * * *")
    public int scanDeadlineSoon() {
        return scanDeadlineSoon(LocalDate.now().plusDays(2));
    }

    public int scanDeadlineSoon(LocalDate threshold) {
        List<BizApplication> candidates = applicationMapper.selectList(new QueryWrapper<BizApplication>()
                .in("status", List.of(1, 2))
                .isNotNull("deadline_date")
                .le("deadline_date", threshold));
        int created = 0;
        LocalDateTime dayStart = LocalDate.now().atStartOfDay();
        for (BizApplication application : candidates) {
            Long exists = reminderMapper.selectCount(new QueryWrapper<BizReminder>()
                    .eq("application_id", application.getId())
                    .eq("reminder_type", TYPE_DEADLINE_SOON)
                    .ge("created_at", dayStart));
            if (exists != null && exists > 0) {
                continue;
            }
            long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), application.getDeadlineDate());
            String content = "办件 " + application.getAppNo() + " 将于 " + application.getDeadlineDate()
                    + " 到期（剩余 " + Math.max(daysLeft, 0) + " 天），请及时跟进办理";
            create(application.getId(), application.getUserId(), TYPE_DEADLINE_SOON,
                    content, dueNow());
            created++;
        }
        if (created > 0) {
            log.info("临期扫描完成，新增 {} 条截止提醒", created);
        }
        return created;
    }

    /**
     * 派发到期提醒：status 0 待发送 → 1 已发送，站内信与短信双通道 Mock。
     */
    @Scheduled(fixedDelay = 60000)
    public int dispatchDue() {
        List<BizReminder> due = reminderMapper.selectList(new QueryWrapper<BizReminder>()
                .eq("status", 0)
                .le("remind_at", LocalDateTime.now())
                .orderByAsc("id")
                .last("limit 100"));
        int sent = 0;
        for (BizReminder reminder : due) {
            boolean updated = reminderMapper.update(null, new UpdateWrapper<BizReminder>()
                    .eq("id", reminder.getId())
                    .eq("status", 0)
                    .set("status", 1)
                    .set("sent_at", LocalDateTime.now())) > 0;
            if (!updated) {
                continue;
            }
            sendInAppMock(reminder);
            sendSmsMock(reminder);
            sent++;
        }
        return sent;
    }

    public List<Map<String, Object>> listByUser(long userId, Long applicationId, boolean unreadOnly) {
        List<BizReminder> reminders = reminderMapper.selectList(new QueryWrapper<BizReminder>()
                .eq("user_id", userId)
                .eq(applicationId != null, "application_id", applicationId)
                .in(unreadOnly, "status", List.of(0, 1))
                .orderByDesc("id"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BizReminder reminder : reminders) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", reminder.getId());
            row.put("applicationId", reminder.getApplicationId());
            row.put("reminderType", reminder.getReminderType());
            row.put("typeText", typeText(reminder.getReminderType()));
            row.put("content", reminder.getContent());
            row.put("remindAt", reminder.getRemindAt());
            row.put("status", reminder.getStatus());
            row.put("statusText", statusText(reminder.getStatus()));
            row.put("sentAt", reminder.getSentAt());
            row.put("createdAt", reminder.getCreatedAt());
            rows.add(row);
        }
        return rows;
    }

    public long unreadCount(long userId) {
        Long count = reminderMapper.selectCount(new QueryWrapper<BizReminder>()
                .eq("user_id", userId)
                .in("status", List.of(0, 1)));
        return count == null ? 0 : count;
    }

    public void markRead(long userId, long reminderId) {
        BizReminder reminder = reminderMapper.selectById(reminderId);
        if (reminder == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "提醒不存在：" + reminderId);
        }
        if (reminder.getUserId() == null || reminder.getUserId() != userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作该提醒");
        }
        if (reminder.getStatus() != null && reminder.getStatus() == 2) {
            return;
        }
        reminderMapper.update(null, new UpdateWrapper<BizReminder>()
                .eq("id", reminderId)
                .ne("status", 2)
                .set("status", 2));
    }

    /**
     * 管理员手动触发一次扫描与派发，便于演示与联调。
     */
    public Map<String, Object> triggerScan() {
        int deadlineCreated = scanDeadlineSoon();
        int dispatched = dispatchDue();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deadlineCreated", deadlineCreated);
        result.put("dispatched", dispatched);
        return result;
    }

    private void create(long applicationId, long userId, String type, String content, LocalDateTime remindAt) {
        BizReminder reminder = new BizReminder();
        reminder.setApplicationId(applicationId);
        reminder.setUserId(userId);
        reminder.setReminderType(type);
        reminder.setContent(content);
        reminder.setRemindAt(remindAt);
        reminder.setStatus(0);
        reminderMapper.insert(reminder);
    }

    /**
     * 立即提醒的语义是“已到期”：提前 1 秒规避 MySQL DATETIME 秒级四舍五入，
     * 保证同一派发轮次能捞到刚创建的提醒。
     */
    private LocalDateTime dueNow() {
        return LocalDateTime.now().minusSeconds(1);
    }

    private void sendInAppMock(BizReminder reminder) {
        log.info("[站内信Mock] 用户 {} 收到提醒（{}）：{}",
                reminder.getUserId(), reminder.getReminderType(), reminder.getContent());
    }

    private void sendSmsMock(BizReminder reminder) {
        SysUser user = userMapper.selectById(reminder.getUserId());
        String phone = user == null ? null : user.getPhone();
        String masked = maskPhone(phone);
        log.info("[短信Mock] 手机号 {}：{}", masked, reminder.getContent());
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "未绑定";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private String typeText(String type) {
        if (TYPE_NODE_REACHED.equals(type)) {
            return "节点提醒";
        }
        if (TYPE_DEADLINE_SOON.equals(type)) {
            return "时限提醒";
        }
        if (TYPE_MATERIAL_MISSING.equals(type)) {
            return "材料提醒";
        }
        return "系统提醒";
    }

    private String statusText(Integer status) {
        if (status == null) {
            return "待发送";
        }
        return switch (status) {
            case 0 -> "待发送";
            case 1 -> "已发送";
            case 2 -> "已读";
            default -> "未知";
        };
    }
}
