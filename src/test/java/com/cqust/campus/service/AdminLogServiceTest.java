package com.cqust.campus.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.QaFeedback;
import com.cqust.campus.domain.entity.QaRetrievalLog;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.EvalResultMapper;
import com.cqust.campus.mapper.QaFeedbackMapper;
import com.cqust.campus.mapper.QaRetrievalLogMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 日志与评测页单测：问答日志组装与详情解析、评价关联、评测批次聚合。
 */
@ExtendWith(MockitoExtension.class)
class AdminLogServiceTest {

    @Mock
    private QaRetrievalLogMapper retrievalLogMapper;
    @Mock
    private QaFeedbackMapper feedbackMapper;
    @Mock
    private ChatMessageMapper messageMapper;
    @Mock
    private EvalResultMapper evalResultMapper;

    private AdminLogService service;

    @BeforeEach
    void setUp() {
        service = new AdminLogService(retrievalLogMapper, feedbackMapper, messageMapper,
                evalResultMapper, new ObjectMapper());
    }

    private QaRetrievalLog log(long id, Long messageId, int status, String intent) {
        QaRetrievalLog row = new QaRetrievalLog();
        row.setId(id);
        row.setSessionId(3L);
        row.setMessageId(messageId);
        row.setQuestion("助学金申请条件是什么？");
        row.setIntent(intent);
        row.setAnswerStatus(status);
        row.setTopScore(new BigDecimal("0.1809"));
        row.setLatencyMs(5230);
        row.setTopChunks("[{\"chunkId\":19,\"rank\":1,\"rerankScore\":0.1809}]");
        row.setCreatedAt(LocalDateTime.now());
        return row;
    }

    @Test
    @SuppressWarnings("unchecked")
    void qaPageMapsFeedbackAndTexts() {
        Page<QaRetrievalLog> page = new Page<>(1, 10);
        page.setRecords(List.of(log(1L, 20L, 2, "OTHER"), log(2L, null, 1, "POLICY_QA")));
        page.setTotal(2);
        when(retrievalLogMapper.selectPage(any(), any())).thenReturn(page);
        QaFeedback feedback = new QaFeedback();
        feedback.setId(1L);
        feedback.setMessageId(20L);
        feedback.setRating(0);
        feedback.setComment("答非所问");
        when(feedbackMapper.selectList(any())).thenReturn(List.of(feedback));

        Map<String, Object> result = service.qaPage(null, null, null, 1, 10);

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals(2, rows.size());
        assertEquals("其他", rows.get(0).get("intentText"));
        assertEquals("低置信", rows.get(0).get("answerStatusText"));
        assertEquals(0, rows.get(0).get("feedbackRating"));
        assertEquals("答非所问", rows.get(0).get("feedbackComment"));
        assertEquals("正常", rows.get(1).get("answerStatusText"));
        assertEquals(null, rows.get(1).get("feedbackRating"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void qaDetailParsesChunksReferencesAndFeedback() {
        when(retrievalLogMapper.selectById(1L)).thenReturn(log(1L, 20L, 2, "POLICY_QA"));
        ChatMessage message = new ChatMessage();
        message.setId(20L);
        message.setContent("根据《办法》第三条，申请条件包括……");
        message.setReferencesJson("[{\"chunkId\":19,\"docTitle\":\"国家助学金评审办法\",\"clauseNo\":\"第三条\"}]");
        when(messageMapper.selectById(20L)).thenReturn(message);
        QaFeedback feedback = new QaFeedback();
        feedback.setMessageId(20L);
        feedback.setRating(1);
        feedback.setComment("很有用");
        when(feedbackMapper.selectOne(any())).thenReturn(feedback);

        Map<String, Object> detail = service.qaDetail(1L);

        List<Map<String, Object>> chunks = (List<Map<String, Object>>) detail.get("topChunks");
        assertEquals(1, chunks.size());
        assertEquals(19, chunks.get(0).get("chunkId"));
        List<Map<String, Object>> references = (List<Map<String, Object>>) detail.get("references");
        assertEquals("第三条", references.get(0).get("clauseNo"));
        assertTrue(String.valueOf(detail.get("answerSnippet")).contains("申请条件"));
        Map<String, Object> feedbackView = (Map<String, Object>) detail.get("feedback");
        assertEquals(1, feedbackView.get("rating"));
    }

    @Test
    void qaDetailUnknownThrowsNotFound() {
        when(retrievalLogMapper.selectById(99L)).thenReturn(null);
        BusinessException error = assertThrows(BusinessException.class, () -> service.qaDetail(99L));
        assertEquals(ErrorCode.NOT_FOUND.getCode(), error.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void feedbackPageJoinsMessageSnippet() {
        Page<QaFeedback> page = new Page<>(1, 10);
        QaFeedback feedback = new QaFeedback();
        feedback.setId(1L);
        feedback.setMessageId(20L);
        feedback.setSessionId(3L);
        feedback.setRating(1);
        feedback.setTags("准确");
        feedback.setComment("引用清晰");
        page.setRecords(List.of(feedback));
        page.setTotal(1);
        when(feedbackMapper.selectPage(any(), any())).thenReturn(page);
        ChatMessage message = new ChatMessage();
        message.setId(20L);
        message.setContent("根据政策第三条，助学金的申请条件如下……");
        when(messageMapper.selectBatchIds(any())).thenReturn(List.of(message));

        Map<String, Object> result = service.feedbackPage(null, 1, 10);

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals("有帮助", rows.get(0).get("ratingText"));
        assertTrue(String.valueOf(rows.get(0).get("messageSnippet")).contains("申请条件"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void evalBatchesAggregatesByBatchAndScheme() {
        when(evalResultMapper.selectMaps(any())).thenReturn(List.of(
                Map.of("batch_no", "P1-11-20261209145329", "scheme", "VECTOR_ONLY",
                        "c", 12L, "hit", 1.0, "ms", 473.7, "t", LocalDateTime.now()),
                Map.of("batch_no", "P1-11-20261209145329", "scheme", "HYBRID_RERANK",
                        "c", 12L, "hit", 1.0, "ms", 672.1, "t", LocalDateTime.now())));

        List<Map<String, Object>> batches = service.evalBatches();

        assertEquals(1, batches.size());
        assertEquals("P1-11-20261209145329", batches.get(0).get("batchNo"));
        List<Map<String, Object>> schemes = (List<Map<String, Object>>) batches.get(0).get("schemes");
        assertEquals(2, schemes.size());
        assertEquals(100.0, schemes.get(0).get("hitRate"));
        assertEquals("混合检索 + 重排", schemes.get(1).get("schemeText"));
    }
}
