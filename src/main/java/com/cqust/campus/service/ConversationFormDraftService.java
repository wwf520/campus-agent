package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对话表单草稿：按事项 form_schema 合并多轮槽位，Redis 保存结构化字段值。
 * 该服务只管理草稿，不创建办件；提交必须由用户在表单页显式确认。
 */
@Service
public class ConversationFormDraftService {

    private static final String DRAFT_KEY_PREFIX = "chat:form-draft:";
    private static final Duration DRAFT_TTL = Duration.ofHours(24);
    private static final Pattern DATE = Pattern.compile(
            "(?:(20\\d{2})\\s*[年./-]\\s*)?(\\d{1,2})[月./-](\\d{1,2})日?");

    private final BizItemMapper itemMapper;
    private final FormSchemaService formSchemaService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public ConversationFormDraftService(BizItemMapper itemMapper,
                                        FormSchemaService formSchemaService,
                                        StringRedisTemplate redisTemplate,
                                        ObjectMapper objectMapper) {
        this.itemMapper = itemMapper;
        this.formSchemaService = formSchemaService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 合并一次预填；sessionId 为空时仅返回预览，不保存。
     */
    public Map<String, Object> fill(long userId, Long sessionId, String itemCode,
                                    Map<String, String> slots, String reason,
                                    List<String> providedMaterials) {
        BizItem item = requireItem(itemCode);
        return fill(userId, sessionId, item, slots, reason, providedMaterials);
    }

    public Map<String, Object> fill(long userId, Long sessionId, BizItem item,
                                    Map<String, String> slots, String reason,
                                    List<String> providedMaterials) {
        Map<String, Object> previous = sessionId == null ? null : get(sessionId, item.getId());
        Map<String, String> values = previousValues(previous);
        Set<String> chatKeys = new LinkedHashSet<>(previousMaterials(previous, "chatFilledKeys"));
        Map<String, Object> form = formSchemaService.buildForm(userId, item.getId());
        List<Map<String, Object>> fields = fields(form);

        Map<String, String> safeSlots = slots == null ? Map.of() : slots;
        List<String> missing = new ArrayList<>();
        int filled = 0;
        for (Map<String, Object> field : fields) {
            String key = String.valueOf(field.get("key"));
            String current = values.get(key);
            String next = slotValue(key, safeSlots);
            if (isBlank(next) && "reason".equals(key)) {
                next = reason;
            }
            if (!isBlank(next)) {
                current = next.trim();
                chatKeys.add(key);
            }
            Object prefill = field.get("prefillValue");
            if (!isBlank(prefill)) {
                current = String.valueOf(prefill);
            }
            if (!isBlank(current)) {
                values.put(key, current.trim());
                filled++;
            }
            boolean required = Boolean.TRUE.equals(field.get("required"));
            boolean readonly = Boolean.TRUE.equals(field.get("readonly"));
            if (required && !readonly && isBlank(current)) {
                missing.add(String.valueOf(field.get("label")));
            }
        }

        List<String> materials = mergeMaterials(previousMaterials(previous), providedMaterials);
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("sessionId", sessionId);
        draft.put("itemId", item.getId());
        draft.put("itemCode", item.getItemCode());
        draft.put("itemName", item.getItemName());
        draft.put("values", values);
        draft.put("missingFields", missing);
        draft.put("chatFilledKeys", new ArrayList<>(chatKeys));
        draft.put("providedMaterials", materials);
        draft.put("updatedAt", LocalDateTime.now().withNano(0).toString());
        if (sessionId != null) {
            save(sessionId, item.getId(), draft);
        }
        return view(draft);
    }

    public Map<String, Object> get(long sessionId, long itemId) {
        Object raw = redisTemplate.opsForHash().get(redisKey(sessionId), String.valueOf(itemId));
        if (raw == null) {
            return null;
        }
        try {
            return objectMapper.readValue(String.valueOf(raw), new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "会话表单草稿格式异常，请重新预填");
        }
    }

    /**
     * 返回含预填统计和跳转地址的视图；Redis 中的存储结构不包含冗余视图字段。
     */
    public Map<String, Object> view(Map<String, Object> draft) {
        if (draft == null) {
            return null;
        }
        Map<String, Object> view = new LinkedHashMap<>(draft);
        Map<String, String> values = previousValues(draft);
        List<String> missing = missingFields(draft);
        view.put("fieldCount", values.size());
        view.put("missingCount", missing.size());
        view.put("ready", missing.isEmpty());
        List<String> chatKeys = previousMaterials(draft, "chatFilledKeys");
        view.put("chatFilledKeys", chatKeys);
        Object sessionId = draft.get("sessionId");
        Object itemId = draft.get("itemId");
        if (sessionId != null && itemId != null) {
            view.put("path", "/form?itemId=" + itemId + "&sessionId=" + sessionId);
        }
        Map<String, Object> formDraft = new LinkedHashMap<>();
        formDraft.put("sessionId", sessionId == null ? 0 : sessionId);
        formDraft.put("itemId", itemId == null ? 0 : itemId);
        formDraft.put("itemName", String.valueOf(draft.get("itemName")));
        formDraft.put("fieldCount", values.size());
        formDraft.put("missingCount", missing.size());
        formDraft.put("missingFields", missing);
        formDraft.put("chatFilledKeys", chatKeys);
        formDraft.put("ready", missing.isEmpty());
        formDraft.put("path", String.valueOf(view.getOrDefault("path", "")));
        view.put("formDraft", formDraft);
        return view;
    }

    public Map<String, String> values(Map<String, Object> draft) {
        return previousValues(draft);
    }

    public List<String> missingFields(Map<String, Object> draft) {
        return previousMaterials(draft, "missingFields");
    }

    public List<String> providedMaterials(Map<String, Object> draft) {
        return previousMaterials(draft, "providedMaterials");
    }

    public void clear(long sessionId, long itemId) {
        redisTemplate.opsForHash().delete(redisKey(sessionId), String.valueOf(itemId));
    }

    public void clearSession(long sessionId) {
        redisTemplate.delete(redisKey(sessionId));
    }

    private Map<String, String> previousValues(Map<String, Object> draft) {
        Map<String, String> values = new LinkedHashMap<>();
        if (draft == null || !(draft.get("values") instanceof Map<?, ?> raw)) {
            return values;
        }
        raw.forEach((key, value) -> {
            if (key != null && value != null && !isBlank(value)) {
                values.put(String.valueOf(key), String.valueOf(value));
            }
        });
        return values;
    }

    private List<String> previousMaterials(Map<String, Object> draft) {
        return previousMaterials(draft, "providedMaterials");
    }

    private List<String> previousMaterials(Map<String, Object> draft, String field) {
        if (draft == null || !(draft.get(field) instanceof List<?> raw)) {
            return new ArrayList<>();
        }
        return raw.stream().filter(value -> value != null && !isBlank(value))
                .map(String::valueOf).toList();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> fields(Map<String, Object> form) {
        Object fields = form.get("fields");
        if (!(fields instanceof List<?>)) {
            return List.of();
        }
        return (List<Map<String, Object>>) fields;
    }

    private String slotValue(String key, Map<String, String> slots) {
        return blankToNull(slots.get(key));
    }

    /**
     * 读取该会话中最近更新且仍有缺失必填项的草稿，用于多轮对话续填。
     */
    public Map<String, Object> latestPending(long sessionId) {
        Map<Object, Object> entries;
        try {
            entries = redisTemplate.opsForHash().entries(redisKey(sessionId));
        } catch (Exception e) {
            return null;
        }
        if (entries == null || entries.isEmpty()) {
            return null;
        }
        Map<String, Object> latest = null;
        for (Object raw : entries.values()) {
            if (raw == null) {
                continue;
            }
            try {
                Map<String, Object> draft = objectMapper.readValue(String.valueOf(raw),
                        new TypeReference<LinkedHashMap<String, Object>>() {
                        });
                if (missingFields(draft).isEmpty()) {
                    continue;
                }
                if (latest == null || String.valueOf(draft.getOrDefault("updatedAt", ""))
                        .compareTo(String.valueOf(latest.getOrDefault("updatedAt", ""))) >= 0) {
                    latest = draft;
                }
            } catch (Exception ignored) {
                // 单个草稿损坏不影响其它草稿
            }
        }
        return latest;
    }

    /**
     * 返回仍有缺失的必填字段定义（key/label/type/options），供对话抽取器按 schema 抽取。
     */
    public List<Map<String, Object>> missingFieldDefs(long userId, long itemId, Map<String, String> values) {
        Map<String, Object> form = formSchemaService.buildForm(userId, itemId);
        Map<String, String> current = values == null ? Map.of() : values;
        List<Map<String, Object>> defs = new ArrayList<>();
        for (Map<String, Object> field : fields(form)) {
            String key = String.valueOf(field.get("key"));
            boolean required = Boolean.TRUE.equals(field.get("required"));
            boolean readonly = Boolean.TRUE.equals(field.get("readonly"));
            if (required && !readonly && isBlank(current.get(key))) {
                Map<String, Object> def = new LinkedHashMap<>();
                def.put("key", key);
                def.put("label", field.get("label"));
                def.put("type", field.get("type"));
                def.put("options", field.get("options"));
                defs.add(def);
            }
        }
        return defs;
    }

    /**
     * 将时间原文拆成结构化起止日期；缺年份时按当前年份补齐，非法日期跳过。
     */
    public Map<String, String> splitDates(Map<String, String> slots) {
        Map<String, String> result = new LinkedHashMap<>(slots == null ? Map.of() : slots);
        String timeRange = result.get("timeRange");
        if (isBlank(timeRange)) {
            return result;
        }
        Matcher matcher = DATE.matcher(timeRange);
        List<String> dates = new ArrayList<>();
        int currentYear = LocalDate.now().getYear();
        while (matcher.find()) {
            try {
                int year = matcher.group(1) == null ? currentYear : Integer.parseInt(matcher.group(1));
                dates.add(LocalDate.of(year, Integer.parseInt(matcher.group(2)),
                        Integer.parseInt(matcher.group(3))).toString());
            } catch (Exception ignored) {
                // 非法日期直接跳过
            }
        }
        if (!dates.isEmpty()) {
            result.put("startDate", dates.get(0));
        }
        if (dates.size() > 1) {
            result.put("endDate", dates.get(1));
        }
        return result;
    }

    private List<String> mergeMaterials(List<String> oldMaterials, List<String> newMaterials) {
        Set<String> merged = new LinkedHashSet<>();
        if (oldMaterials != null) {
            merged.addAll(oldMaterials);
        }
        if (newMaterials != null) {
            newMaterials.stream().filter(material -> !isBlank(material)).map(String::trim).forEach(merged::add);
        }
        return new ArrayList<>(merged);
    }

    private void save(long sessionId, long itemId, Map<String, Object> draft) {
        try {
            String key = redisKey(sessionId);
            redisTemplate.opsForHash().put(key, String.valueOf(itemId), objectMapper.writeValueAsString(draft));
            redisTemplate.expire(key, DRAFT_TTL);
        } catch (Exception e) {
            if (e instanceof BusinessException businessException) {
                throw businessException;
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "会话表单草稿保存失败，请稍后重试");
        }
    }

    private BizItem requireItem(String itemCode) {
        BizItem item = itemMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<BizItem>()
                .eq("item_code", itemCode)
                .eq("status", 1)
                .last("limit 1"));
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "未找到事项：" + itemCode);
        }
        return item;
    }

    private String redisKey(long sessionId) {
        return DRAFT_KEY_PREFIX + sessionId;
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private boolean isBlank(Object value) {
        return value == null || String.valueOf(value).trim().isEmpty();
    }
}
