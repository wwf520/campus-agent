package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.EvalResult;
import com.cqust.campus.domain.entity.QaFeedback;
import com.cqust.campus.domain.entity.QaRetrievalLog;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.EvalResultMapper;
import com.cqust.campus.mapper.QaFeedbackMapper;
import com.cqust.campus.mapper.QaRetrievalLogMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * P4-04 日志与效果评测：问答日志（引用/耗时/状态）、用户评价、检索评测批次聚合。
 */
@Service
public class AdminLogService {

    private static final Logger log = LoggerFactory.getLogger(AdminLogService.class);
    private static final Map<String, String> INTENT_TEXT = new LinkedHashMap<>();
    private static final Map<String, String> SCHEME_TEXT = new LinkedHashMap<>();

    static {
        INTENT_TEXT.put("POLICY_QA", "政策咨询");
        INTENT_TEXT.put("PROCESS_APPLY", "流程办理");
        INTENT_TEXT.put("MATERIAL_PREP", "材料准备");
        INTENT_TEXT.put("PROGRESS_QUERY", "进度查询");
        INTENT_TEXT.put("OTHER", "其他");
        SCHEME_TEXT.put("VECTOR_ONLY", "纯向量检索");
        SCHEME_TEXT.put("BM25_ONLY", "仅关键词检索");
        SCHEME_TEXT.put("HYBRID_RRF", "混合检索 RRF");
        SCHEME_TEXT.put("HYBRID_RERANK", "混合检索 + 重排");
        SCHEME_TEXT.put("LLM_ONLY", "纯大模型");
        SCHEME_TEXT.put("RETRIEVAL_ONLY", "仅检索");
        SCHEME_TEXT.put("HYBRID_AGENT", "混合检索 + 工具");
        SCHEME_TEXT.put("RAG_VECTOR", "仅向量检索 RAG");
        SCHEME_TEXT.put("RAG_HYBRID", "混合检索 RAG");
        SCHEME_TEXT.put("RAG_HYBRID_TOOLS", "混合检索 + 重排 + 工具");
    }

    private final QaRetrievalLogMapper retrievalLogMapper;
    private final QaFeedbackMapper feedbackMapper;
    private final ChatMessageMapper messageMapper;
    private final EvalResultMapper evalResultMapper;
    private final ObjectMapper objectMapper;

    public AdminLogService(QaRetrievalLogMapper retrievalLogMapper,
                           QaFeedbackMapper feedbackMapper,
                           ChatMessageMapper messageMapper,
                           EvalResultMapper evalResultMapper,
                           ObjectMapper objectMapper) {
        this.retrievalLogMapper = retrievalLogMapper;
        this.feedbackMapper = feedbackMapper;
        this.messageMapper = messageMapper;
        this.evalResultMapper = evalResultMapper;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> qaPage(Integer answerStatus, String intent, String keyword,
                                      long current, long size) {
        Page<QaRetrievalLog> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        QueryWrapper<QaRetrievalLog> query = new QueryWrapper<>();
        if (answerStatus != null) {
            query.eq("answer_status", answerStatus);
        }
        if (intent != null && !intent.isBlank()) {
            query.eq("intent", intent.trim().toUpperCase(Locale.ROOT));
        }
        if (keyword != null && !keyword.isBlank()) {
            query.like("question", keyword.trim());
        }
        query.orderByDesc("id");
        Page<QaRetrievalLog> result = retrievalLogMapper.selectPage(page, query);

        Map<Long, QaFeedback> feedbackByMessage = loadFeedback(result.getRecords().stream()
                .map(QaRetrievalLog::getMessageId).filter(java.util.Objects::nonNull).distinct().toList());

        List<Map<String, Object>> rows = new ArrayList<>();
        for (QaRetrievalLog row : result.getRecords()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("sessionId", row.getSessionId());
            item.put("messageId", row.getMessageId());
            item.put("question", row.getQuestion());
            item.put("rewrittenQuestion", row.getRewrittenQuestion());
            item.put("intent", row.getIntent());
            item.put("intentText", INTENT_TEXT.getOrDefault(row.getIntent(), "其他"));
            item.put("answerStatus", row.getAnswerStatus());
            item.put("answerStatusText", answerStatusText(row.getAnswerStatus()));
            item.put("topScore", row.getTopScore());
            item.put("latencyMs", row.getLatencyMs());
            item.put("createdAt", row.getCreatedAt());
            QaFeedback feedback = row.getMessageId() == null ? null : feedbackByMessage.get(row.getMessageId());
            item.put("feedbackRating", feedback == null ? null : feedback.getRating());
            item.put("feedbackComment", feedback == null ? null : feedback.getComment());
            rows.add(item);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", result.getTotal());
        view.put("size", result.getSize());
        view.put("current", result.getCurrent());
        return view;
    }

    public Map<String, Object> qaDetail(long id) {
        QaRetrievalLog row = retrievalLogMapper.selectById(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "问答日志不存在：" + id);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", row.getId());
        view.put("sessionId", row.getSessionId());
        view.put("messageId", row.getMessageId());
        view.put("userId", row.getUserId());
        view.put("question", row.getQuestion());
        view.put("rewrittenQuestion", row.getRewrittenQuestion());
        view.put("intent", row.getIntent());
        view.put("intentText", INTENT_TEXT.getOrDefault(row.getIntent(), "其他"));
        view.put("answerStatus", row.getAnswerStatus());
        view.put("answerStatusText", answerStatusText(row.getAnswerStatus()));
        view.put("topScore", row.getTopScore());
        view.put("latencyMs", row.getLatencyMs());
        view.put("createdAt", row.getCreatedAt());
        view.put("topChunks", parseJson(row.getTopChunks()));

        ChatMessage message = row.getMessageId() == null ? null : messageMapper.selectById(row.getMessageId());
        view.put("answerSnippet", message == null ? null : truncate(message.getContent(), 800));
        view.put("references", message == null ? List.of() : parseJson(message.getReferencesJson()));

        QaFeedback feedback = row.getMessageId() == null ? null
                : feedbackMapper.selectOne(new QueryWrapper<QaFeedback>()
                .eq("message_id", row.getMessageId())
                .orderByDesc("id")
                .last("limit 1"));
        if (feedback == null) {
            view.put("feedback", null);
        } else {
            Map<String, Object> feedbackView = new LinkedHashMap<>();
            feedbackView.put("rating", feedback.getRating());
            feedbackView.put("tags", feedback.getTags());
            feedbackView.put("comment", feedback.getComment());
            feedbackView.put("createdAt", feedback.getCreatedAt());
            view.put("feedback", feedbackView);
        }
        return view;
    }

    public Map<String, Object> feedbackPage(Integer rating, long current, long size) {
        Page<QaFeedback> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        QueryWrapper<QaFeedback> query = new QueryWrapper<>();
        if (rating != null) {
            query.eq("rating", rating);
        }
        query.orderByDesc("id");
        Page<QaFeedback> result = feedbackMapper.selectPage(page, query);

        List<Long> messageIds = result.getRecords().stream()
                .map(QaFeedback::getMessageId).filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, ChatMessage> messages = messageIds.isEmpty() ? Map.of()
                : messageMapper.selectBatchIds(messageIds).stream()
                .collect(Collectors.toMap(ChatMessage::getId, message -> message, (a, b) -> a));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (QaFeedback feedback : result.getRecords()) {
            ChatMessage message = feedback.getMessageId() == null ? null : messages.get(feedback.getMessageId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", feedback.getId());
            item.put("messageId", feedback.getMessageId());
            item.put("sessionId", feedback.getSessionId());
            item.put("rating", feedback.getRating());
            item.put("ratingText", feedback.getRating() != null && feedback.getRating() == 1 ? "有帮助" : "没帮助");
            item.put("tags", feedback.getTags());
            item.put("comment", feedback.getComment());
            item.put("createdAt", feedback.getCreatedAt());
            item.put("messageSnippet", message == null ? null : truncate(message.getContent(), 160));
            rows.add(item);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", result.getTotal());
        view.put("size", result.getSize());
        view.put("current", result.getCurrent());
        return view;
    }

    /**
     * 评测批次聚合：按 batch_no + scheme 计算命中率与平均耗时。
     */
    public List<Map<String, Object>> evalBatches() {
        List<Map<String, Object>> rows = evalResultMapper.selectMaps(new QueryWrapper<EvalResult>()
                .select("batch_no AS batch_no", "scheme AS scheme", "COUNT(*) AS c",
                        "AVG(retrieval_hit) AS hit", "AVG(latency_ms) AS ms", "MAX(created_at) AS t")
                .isNotNull("batch_no")
                .groupBy("batch_no", "scheme"));

        Map<String, Map<String, Object>> batches = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String batchNo = String.valueOf(valueIgnoreCase(row, "batch_no"));
            String scheme = String.valueOf(valueIgnoreCase(row, "scheme"));
            Map<String, Object> batch = batches.computeIfAbsent(batchNo, key -> {
                Map<String, Object> created = new LinkedHashMap<>();
                created.put("batchNo", key);
                created.put("schemes", new ArrayList<Map<String, Object>>());
                return created;
            });
            Object lastSeen = valueIgnoreCase(row, "t");
            if (lastSeen != null) {
                batch.put("lastAt", lastSeen);
            }
            Object count = valueIgnoreCase(row, "c");
            Object hit = valueIgnoreCase(row, "hit");
            Object latency = valueIgnoreCase(row, "ms");
            Map<String, Object> schemeView = new LinkedHashMap<>();
            schemeView.put("scheme", scheme);
            schemeView.put("schemeText", SCHEME_TEXT.getOrDefault(scheme, scheme));
            schemeView.put("cases", count == null ? 0 : ((Number) count).longValue());
            schemeView.put("hitRate", hit == null ? null
                    : Math.round(((Number) hit).doubleValue() * 1000.0) / 10.0);
            schemeView.put("avgLatencyMs", latency == null ? null
                    : Math.round(((Number) latency).doubleValue()));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> schemes = (List<Map<String, Object>>) batch.get("schemes");
            schemes.add(schemeView);
        }
        List<Map<String, Object>> result = new ArrayList<>(batches.values());
        result.sort((a, b) -> String.valueOf(b.get("batchNo")).compareTo(String.valueOf(a.get("batchNo"))));
        return result;
    }

    private Object valueIgnoreCase(Map<String, Object> row, String key) {
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private Map<Long, QaFeedback> loadFeedback(List<Long> messageIds) {
        if (messageIds.isEmpty()) {
            return Map.of();
        }
        return feedbackMapper.selectList(new QueryWrapper<QaFeedback>()
                        .in("message_id", messageIds)
                        .orderByAsc("id"))
                .stream()
                .collect(Collectors.toMap(QaFeedback::getMessageId, feedback -> feedback, (a, b) -> b));
    }

    private Object parseJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (Exception e) {
            log.debug("JSON 解析失败: {}", e.getMessage());
            return json;
        }
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private String answerStatusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case 1 -> "正常";
            case 2 -> "低置信";
            case 3 -> "未命中";
            default -> "未知";
        };
    }
}
