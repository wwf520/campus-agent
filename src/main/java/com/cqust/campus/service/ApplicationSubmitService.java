package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysAttachment;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * P3-07 办件提交：服务端必填校验 → Redis 幂等锁（10s）→ 进行中办件去重 →
 * AP+时间戳+随机数编号（撞号重试）→ 状态机初始化（status=1、当前节点 1、预计办结日期）。
 */
@Service
public class ApplicationSubmitService {

    private static final Logger log = LoggerFactory.getLogger(ApplicationSubmitService.class);
    private static final DateTimeFormatter APP_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String LOCK_PREFIX = "biz:submit:";
    private static final Duration LOCK_TTL = Duration.ofSeconds(10);

    private final BizItemMapper itemMapper;
    private final BizApplicationMapper applicationMapper;
    private final BizItemStepMapper stepMapper;
    private final SysUserMapper userMapper;
    private final FormSchemaService formSchemaService;
    private final ApplicationPrecheckService precheckService;
    private final ApplicationReminderService reminderService;
    private final MaterialAttachmentService materialAttachmentService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public ApplicationSubmitService(BizItemMapper itemMapper,
                                    BizApplicationMapper applicationMapper,
                                    BizItemStepMapper stepMapper,
                                    SysUserMapper userMapper,
                                    FormSchemaService formSchemaService,
                                    ApplicationPrecheckService precheckService,
                                    ApplicationReminderService reminderService,
                                    StringRedisTemplate redisTemplate,
                                    ObjectMapper objectMapper,
                                    MaterialAttachmentService materialAttachmentService) {
        this.itemMapper = itemMapper;
        this.applicationMapper = applicationMapper;
        this.stepMapper = stepMapper;
        this.userMapper = userMapper;
        this.formSchemaService = formSchemaService;
        this.precheckService = precheckService;
        this.reminderService = reminderService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.materialAttachmentService = materialAttachmentService;
    }

    public ApplicationSubmitResult submit(long userId, long itemId, Map<String, String> values) {
        return submit(userId, itemId, values, null, null);
    }

    public ApplicationSubmitResult submit(long userId, long itemId, Map<String, String> values,
                                          List<String> providedMaterials) {
        return submit(userId, itemId, values, providedMaterials, null);
    }

    public ApplicationSubmitResult submit(long userId, long itemId, Map<String, String> values,
                                          List<String> providedMaterials,
                                          Map<Long, Long> materialAttachments) {
        BizItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + itemId);
        }
        if (item.getStatus() == null || item.getStatus() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该事项已停用，暂不可提交");
        }
        if (item.getOnlineAvailable() != null && item.getOnlineAvailable() == 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该事项仅支持线下办理");
        }
        Map<String, Object> form = formSchemaService.buildForm(userId, itemId);
        Map<String, String> merged = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        List<String> overridden = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> fields = (List<Map<String, Object>>) form.get("fields");
        for (Map<String, Object> field : fields) {
            String key = String.valueOf(field.get("key"));
            boolean required = Boolean.TRUE.equals(field.get("required"));
            boolean readonly = Boolean.TRUE.equals(field.get("readonly"));
            Object prefill = field.get("prefillValue");
            String prefillText = prefill == null ? "" : String.valueOf(prefill);
            String value;
            if (readonly) {
                // 档案预填字段只信服务端档案：忽略客户端传值，防止自报困难等级/学籍等绕过资格与材料校验
                String clientValue = values == null ? null : values.get(key);
                if (clientValue != null && !clientValue.isBlank() && !clientValue.trim().equals(prefillText.trim())) {
                    overridden.add(key);
                }
                value = prefillText;
            } else {
                value = values == null ? null : values.get(key);
                if (value == null || value.isBlank()) {
                    value = prefillText;
                }
            }
            if (required && !readonly) {
                if (value.isBlank()) {
                    missing.add(String.valueOf(field.get("label")));
                } else if ("phonenum".equals(field.get("type")) && !value.matches("^1\\d{10}$")) {
                    missing.add(String.valueOf(field.get("label")) + "（格式不正确）");
                }
            }
            merged.put(key, value);
        }
        if (!overridden.isEmpty()) {
            log.warn("提交时忽略客户端对档案字段的覆盖 userId={} itemId={} keys={}",
                    userId, itemId, overridden);
        }
        if (!missing.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请补充必填项：" + String.join("、", missing));
        }
        // FR-1405 双预检：资格条件 + 必需材料完整性，任一不通过都不产生办件记录
        ApplicationPrecheckService.EligibilityResult eligibility =
                precheckService.checkEligibility(item, merged);
        if (!eligibility.eligible()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, eligibility.message());
        }
        Map<Long, SysAttachment> validatedAttachments =
                materialAttachmentService.validateForSubmit(userId, itemId, materialAttachments);
        ApplicationPrecheckService.MaterialResult materials = precheckService.checkMaterials(
                userId, item, merged, providedMaterials,
                validatedAttachments.isEmpty() ? null : validatedAttachments.keySet());
        if (!materials.complete()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    materials.message() + " 请先在材料清单确认已备齐后再提交");
        }

        String lockKey = LOCK_PREFIX + userId + ":" + itemId;
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", LOCK_TTL);
        if (Boolean.FALSE.equals(locked)) {
            BizApplication existing = findActive(userId, itemId);
            if (existing != null) {
                return duplicateResult(existing, item);
            }
            BizApplication sameYear = findSameYear(userId, itemId, academicYearOf(item));
            if (sameYear != null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "本学年已申请过该事项（编号 " + sameYear.getAppNo() + "），同一事项每学年仅可申请一次");
            }
            throw new BusinessException(ErrorCode.PARAM_ERROR, "提交处理中，请稍候再试");
        }
        try {
            BizApplication existing = findActive(userId, itemId);
            if (existing != null) {
                return duplicateResult(existing, item);
            }
            BizApplication sameYear = findSameYear(userId, itemId, academicYearOf(item));
            if (sameYear != null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "本学年已申请过该事项（编号 " + sameYear.getAppNo() + "，状态："
                                + statusText(sameYear.getStatus())
                                + "），同一事项每学年仅可申请一次；如需继续办理请使用原办件撤回/重提");
            }
            // B4：发起节点（如“学生提交申请”）不走审批，提交后直接定位到首个非发起节点
            List<BizItemStep> steps = stepMapper.selectList(new QueryWrapper<BizItemStep>()
                    .eq("item_id", itemId)
                    .orderByAsc("step_no"));
            BizItemStep firstStep = steps.stream()
                    .filter(step -> !ApproverResolver.isInitiatorNode(step))
                    .findFirst()
                    .orElse(null);
            BizItemStep fallbackStep = steps.isEmpty() ? null : steps.get(steps.size() - 1);
            int startStepNo = firstStep != null ? firstStep.getStepNo()
                    : (fallbackStep == null ? 1 : fallbackStep.getStepNo());
            String firstStepName = firstStep != null ? firstStep.getStepName()
                    : (fallbackStep == null ? null : fallbackStep.getStepName());
            BizApplication application = buildApplication(userId, item, form, merged, providedMaterials, startStepNo);
            applicationMapper.insert(application);
            materialAttachmentService.bindToApplication(application.getId(), validatedAttachments);
            reminderService.notifyNodeReached(application.getId(), userId,
                    "办件 " + application.getAppNo() + " 已提交成功，进入第 " + startStepNo + " 步"
                            + (firstStepName == null ? "" : "（" + firstStepName + "）")
                            + "，预计 " + application.getDeadlineDate() + " 前办结");
            SysUser owner = userMapper.selectById(userId);
            if (owner != null && owner.getCounselorId() != null) {
                reminderService.notifyNodeReached(application.getId(), owner.getCounselorId(),
                        "学生 " + (owner.getRealName() == null ? owner.getStudentNo() : owner.getRealName())
                                + " 提交了「" + item.getItemName() + "」申请，待您审批");
            }
            log.info("办件提交成功 userId={} itemId={} appNo={}", userId, itemId, application.getAppNo());
            return new ApplicationSubmitResult(application.getId(), application.getAppNo(),
                    application.getStatus(), statusText(application.getStatus()),
                    application.getCurrentStepNo(),
                    application.getDeadlineDate() == null ? null : application.getDeadlineDate().toString(),
                    item.getItemName(), false,
                    "提交成功，预计 " + application.getDeadlineDate() + " 前办结");
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    private BizApplication buildApplication(long userId, BizItem item,
                                            Map<String, Object> form, Map<String, String> values,
                                            List<String> providedMaterials, int startStepNo) {
        BizApplication application = new BizApplication();
        application.setAppNo(nextAppNo());
        application.setUserId(userId);
        application.setItemId(item.getId());
        application.setAcademicYear(academicYearOf(item));
        application.setStatus(1);
        application.setCurrentStepNo(startStepNo);
        application.setSubmittedAt(LocalDateTime.now());
        int expectedDays = item.getExpectedDays() == null ? 10 : item.getExpectedDays();
        application.setDeadlineDate(LocalDate.now().plusDays(expectedDays));
        try {
            Map<String, Object> formData = new LinkedHashMap<>();
            formData.put("values", values);
            formData.put("profile", form.get("profile"));
            formData.put("materials", providedMaterials == null ? List.of() : providedMaterials);
            formData.put("submittedFrom", "WEB");
            application.setFormData(objectMapper.writeValueAsString(formData));
        } catch (Exception e) {
            application.setFormData(null);
        }
        return application;
    }

    private String nextAppNo() {
        for (int attempt = 0; attempt < 3; attempt++) {
            String candidate = "AP" + LocalDateTime.now().format(APP_NO_FORMAT)
                    + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
            Long exists = applicationMapper.selectCount(new QueryWrapper<BizApplication>()
                    .eq("app_no", candidate));
            if (exists == null || exists == 0) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.SYSTEM_ERROR, "办件编号生成失败，请重试");
    }

    private String academicYearOf(BizItem item) {
        return item.getAcademicYear() == null || item.getAcademicYear().isBlank()
                ? "2025-2026" : item.getAcademicYear().trim();
    }

    private BizApplication findActive(long userId, long itemId) {
        return applicationMapper.selectOne(new QueryWrapper<BizApplication>()
                .eq("user_id", userId)
                .eq("item_id", itemId)
                .in("status", List.of(0, 1, 2))
                .orderByDesc("id")
                .last("limit 1"));
    }

    /** E1：同一事项同一学年仅允许一个办件（含已通过/已驳回/已取消）。 */
    private BizApplication findSameYear(long userId, long itemId, String academicYear) {
        return applicationMapper.selectOne(new QueryWrapper<BizApplication>()
                .eq("user_id", userId)
                .eq("item_id", itemId)
                .eq("academic_year", academicYear)
                .orderByDesc("id")
                .last("limit 1"));
    }

    private ApplicationSubmitResult duplicateResult(BizApplication existing, BizItem item) {
        return new ApplicationSubmitResult(existing.getId(), existing.getAppNo(),
                existing.getStatus(), statusText(existing.getStatus()),
                existing.getCurrentStepNo(),
                existing.getDeadlineDate() == null ? null : existing.getDeadlineDate().toString(),
                item.getItemName(), true,
                "你已有该事项的进行中办件（" + existing.getAppNo() + "），请勿重复提交");
    }

    private String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case 0 -> "草稿";
            case 1 -> "已提交";
            case 2 -> "审核中";
            case 3 -> "已通过";
            case 4 -> "已驳回";
            case 5 -> "已办结";
            case 6 -> "已取消";
            default -> "未知";
        };
    }
}
