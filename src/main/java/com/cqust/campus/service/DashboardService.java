package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.domain.entity.QaFeedback;
import com.cqust.campus.domain.entity.QaRetrievalLog;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.ChatSessionMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import com.cqust.campus.mapper.QaFeedbackMapper;
import com.cqust.campus.mapper.QaRetrievalLogMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * P4-01 数据驾驶舱：咨询量、办理量、检索命中率、平均办理时限四指标 +
 * 近 7 天趋势、办件状态/意图分布、热门事项 Top5。
 */
@Service
public class DashboardService {

    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("MM-dd");
    private static final Map<String, String> INTENT_TEXT = new LinkedHashMap<>();

    static {
        INTENT_TEXT.put("POLICY_QA", "政策咨询");
        INTENT_TEXT.put("PROCESS_APPLY", "流程办理");
        INTENT_TEXT.put("MATERIAL_PREP", "材料准备");
        INTENT_TEXT.put("PROGRESS_QUERY", "进度查询");
        INTENT_TEXT.put("OTHER", "其他");
    }

    private final ChatSessionMapper chatSessionMapper;
    private final ChatMessageMapper chatMessageMapper;
    private final BizApplicationMapper applicationMapper;
    private final BizItemMapper itemMapper;
    private final QaRetrievalLogMapper retrievalLogMapper;
    private final KbDocumentMapper documentMapper;
    private final QaFeedbackMapper feedbackMapper;

    public DashboardService(ChatSessionMapper chatSessionMapper,
                            ChatMessageMapper chatMessageMapper,
                            BizApplicationMapper applicationMapper,
                            BizItemMapper itemMapper,
                            QaRetrievalLogMapper retrievalLogMapper,
                            KbDocumentMapper documentMapper,
                            QaFeedbackMapper feedbackMapper) {
        this.chatSessionMapper = chatSessionMapper;
        this.chatMessageMapper = chatMessageMapper;
        this.applicationMapper = applicationMapper;
        this.itemMapper = itemMapper;
        this.retrievalLogMapper = retrievalLogMapper;
        this.documentMapper = documentMapper;
        this.feedbackMapper = feedbackMapper;
    }

    public Map<String, Object> overview() {
        LocalDate today = LocalDate.now();
        LocalDateTime weekStart = today.minusDays(6).atStartOfDay();

        long consultTotal = count(chatSessionMapper.selectCount(null));
        long consultWeek = count(chatSessionMapper.selectCount(new QueryWrapper<ChatSession>()
                .ge("created_at", weekStart)));
        long applicationTotal = count(applicationMapper.selectCount(null));
        long applicationWeek = count(applicationMapper.selectCount(new QueryWrapper<BizApplication>()
                .ge("submitted_at", weekStart)));
        long logTotal = count(retrievalLogMapper.selectCount(null));
        long logHit = count(retrievalLogMapper.selectCount(new QueryWrapper<QaRetrievalLog>()
                .ne("answer_status", 3)));
        Double hitRate = logTotal == 0 ? null : Math.round(logHit * 1000.0 / logTotal) / 10.0;
        BigDecimal avgMinutes = avgHandleMinutes();

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("consultTotal", consultTotal);
        metrics.put("consultWeek", consultWeek);
        metrics.put("applicationTotal", applicationTotal);
        metrics.put("applicationWeek", applicationWeek);
        metrics.put("hitRate", hitRate);
        metrics.put("hitLogTotal", logTotal);
        metrics.put("hitLogHit", logHit);
        metrics.put("avgHandleMinutes", avgMinutes == null ? null : avgMinutes.doubleValue());
        metrics.put("avgHandleText", formatMinutes(avgMinutes));

        Map<String, Object> trend = new LinkedHashMap<>();
        List<String> dates = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            dates.add(today.minusDays(i).format(DAY_LABEL));
        }
        Map<String, Long> consultByDay = groupCountByDay(chatMessageMapper.selectMaps(
                new QueryWrapper<ChatMessage>()
                        .select("DATE(created_at) AS d", "COUNT(*) AS c")
                        .eq("role", "user")
                        .ge("created_at", weekStart)
                        .groupBy("DATE(created_at)")));
        Map<String, Long> applicationByDay = groupCountByDay(applicationMapper.selectMaps(
                new QueryWrapper<BizApplication>()
                        .select("DATE(submitted_at) AS d", "COUNT(*) AS c")
                        .ge("submitted_at", weekStart)
                        .groupBy("DATE(submitted_at)")));
        List<Long> consultSeries = new ArrayList<>();
        List<Long> applicationSeries = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            String key = today.minusDays(i).toString();
            consultSeries.add(consultByDay.getOrDefault(key, 0L));
            applicationSeries.add(applicationByDay.getOrDefault(key, 0L));
        }
        trend.put("dates", dates);
        trend.put("consult", consultSeries);
        trend.put("application", applicationSeries);

        List<Map<String, Object>> statusDistribution = statusDistribution();
        List<Map<String, Object>> intentDistribution = intentDistribution();
        List<Map<String, Object>> topItems = topItems();

        long kbActive = count(documentMapper.selectCount(new QueryWrapper<KbDocument>().eq("status", 1)));
        long kbTotal = count(documentMapper.selectCount(null));
        long feedbackTotal = count(feedbackMapper.selectCount(null));
        long feedbackHelpful = count(feedbackMapper.selectCount(new QueryWrapper<QaFeedback>()
                .eq("rating", 1)));

        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("kbActive", kbActive);
        extras.put("kbTotal", kbTotal);
        extras.put("feedbackTotal", feedbackTotal);
        extras.put("feedbackHelpful", feedbackHelpful);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("metrics", metrics);
        view.put("trend", trend);
        view.put("statusDistribution", statusDistribution);
        view.put("intentDistribution", intentDistribution);
        view.put("topItems", topItems);
        view.put("extras", extras);
        view.put("generatedAt", LocalDateTime.now());
        return view;
    }

    private BigDecimal avgHandleMinutes() {
        List<Map<String, Object>> rows = applicationMapper.selectMaps(new QueryWrapper<BizApplication>()
                .select("AVG(TIMESTAMPDIFF(MINUTE, submitted_at, COALESCE(finished_at, updated_at))) AS m")
                .in("status", List.of(3, 5))
                .isNotNull("submitted_at"));
        if (rows.isEmpty()) {
            return null;
        }
        Object value = valueIgnoreCase(rows.get(0), "m");
        if (value == null) {
            return null;
        }
        return new BigDecimal(String.valueOf(value));
    }

    private List<Map<String, Object>> statusDistribution() {
        List<Map<String, Object>> rows = applicationMapper.selectMaps(new QueryWrapper<BizApplication>()
                .select("status AS status", "COUNT(*) AS c")
                .groupBy("status"));
        Map<Integer, Long> counts = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object status = valueIgnoreCase(row, "status");
            Object count = valueIgnoreCase(row, "c");
            if (status != null && count != null) {
                counts.put(((Number) status).intValue(), ((Number) count).longValue());
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (int status = 1; status <= 6; status++) {
            Long value = counts.get(status);
            if (value != null && value > 0) {
                result.add(namedValue(ApplicationStateMachine.statusText(status), value));
            }
        }
        Long draft = counts.get(0);
        if (draft != null && draft > 0) {
            result.add(namedValue(ApplicationStateMachine.statusText(0), draft));
        }
        return result;
    }

    private List<Map<String, Object>> intentDistribution() {
        List<Map<String, Object>> rows = chatMessageMapper.selectMaps(new QueryWrapper<ChatMessage>()
                .select("intent AS intent", "COUNT(*) AS c")
                .eq("role", "user")
                .isNotNull("intent")
                .groupBy("intent"));
        Map<String, Long> counts = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object intent = valueIgnoreCase(row, "intent");
            Object count = valueIgnoreCase(row, "c");
            if (intent != null && count != null) {
                counts.put(String.valueOf(intent).toUpperCase(Locale.ROOT), ((Number) count).longValue());
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<String, String> entry : INTENT_TEXT.entrySet()) {
            Long value = counts.get(entry.getKey());
            if (value != null && value > 0) {
                result.add(namedValue(entry.getValue(), value));
            }
        }
        return result;
    }

    private List<Map<String, Object>> topItems() {
        List<Map<String, Object>> rows = applicationMapper.selectMaps(new QueryWrapper<BizApplication>()
                .select("item_id AS item_id", "COUNT(*) AS c")
                .groupBy("item_id")
                .orderByDesc("c")
                .last("limit 5"));
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> itemIds = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object itemId = valueIgnoreCase(row, "item_id");
            if (itemId != null) {
                itemIds.add(((Number) itemId).longValue());
            }
        }
        Map<Long, String> names = itemIds.isEmpty() ? Map.of()
                : itemMapper.selectBatchIds(itemIds).stream()
                .collect(Collectors.toMap(BizItem::getId, BizItem::getItemName, (a, b) -> a));
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object itemId = valueIgnoreCase(row, "item_id");
            Object count = valueIgnoreCase(row, "c");
            if (itemId == null || count == null) {
                continue;
            }
            String name = names.getOrDefault(((Number) itemId).longValue(), "事项#" + itemId);
            result.add(namedValue(name, ((Number) count).longValue()));
        }
        return result;
    }

    private Map<String, Long> groupCountByDay(List<Map<String, Object>> rows) {
        Map<String, Long> result = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object day = valueIgnoreCase(row, "d");
            Object count = valueIgnoreCase(row, "c");
            if (day == null || count == null) {
                continue;
            }
            String key = String.valueOf(day);
            result.put(key.substring(0, 10), ((Number) count).longValue());
        }
        return result;
    }

    private Map<String, Object> namedValue(String name, long value) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("value", value);
        return item;
    }

    private Object valueIgnoreCase(Map<String, Object> row, String key) {
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private long count(Long value) {
        return value == null ? 0 : value;
    }

    private String formatMinutes(BigDecimal minutes) {
        if (minutes == null) {
            return "—";
        }
        double value = minutes.doubleValue();
        if (value < 1) {
            return "1 分钟内";
        }
        if (value < 60) {
            return String.format(Locale.ROOT, "%.0f 分钟", value);
        }
        if (value < 24 * 60) {
            return String.format(Locale.ROOT, "%.1f 小时", value / 60);
        }
        return String.format(Locale.ROOT, "%.1f 天", value / (24 * 60));
    }
}
