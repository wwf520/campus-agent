package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.ChatMessageMapper;
import com.cqust.campus.mapper.ChatSessionMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import com.cqust.campus.mapper.QaFeedbackMapper;
import com.cqust.campus.mapper.QaRetrievalLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 驾驶舱单测：四指标组装、7 天趋势补零、状态/意图分布与热门事项。
 */
@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock
    private ChatSessionMapper chatSessionMapper;
    @Mock
    private ChatMessageMapper chatMessageMapper;
    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private QaRetrievalLogMapper retrievalLogMapper;
    @Mock
    private KbDocumentMapper documentMapper;
    @Mock
    private QaFeedbackMapper feedbackMapper;

    private DashboardService service;

    @BeforeEach
    void setUp() {
        service = new DashboardService(chatSessionMapper, chatMessageMapper, applicationMapper,
                itemMapper, retrievalLogMapper, documentMapper, feedbackMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void overviewAssemblesMetricsTrendAndDistributions() {
        LocalDate today = LocalDate.now();
        when(chatSessionMapper.selectCount(any())).thenReturn(9L, 3L);
        when(applicationMapper.selectCount(any())).thenReturn(6L, 5L);
        when(retrievalLogMapper.selectCount(any())).thenReturn(10L, 9L);
        when(documentMapper.selectCount(any())).thenReturn(3L, 3L);
        when(feedbackMapper.selectCount(any())).thenReturn(2L, 1L);
        when(chatMessageMapper.selectMaps(any())).thenReturn(
                List.<Map<String, Object>>of(Map.<String, Object>of(
                        "d", java.sql.Date.valueOf(today), "c", 3L)),
                List.<Map<String, Object>>of(Map.<String, Object>of(
                        "intent", "POLICY_QA", "c", 3L)));
        when(applicationMapper.selectMaps(any())).thenReturn(
                List.<Map<String, Object>>of(Map.<String, Object>of("m", new BigDecimal("9.0"))),
                List.<Map<String, Object>>of(Map.<String, Object>of(
                        "d", java.sql.Date.valueOf(today), "c", 2L)),
                List.<Map<String, Object>>of(
                        Map.<String, Object>of("status", 3, "c", 1L),
                        Map.<String, Object>of("status", 6, "c", 4L)),
                List.<Map<String, Object>>of(Map.<String, Object>of("item_id", 2L, "c", 5L)));
        BizItem item = new BizItem();
        item.setId(2L);
        item.setItemName("学生请假办理");
        when(itemMapper.selectBatchIds(any())).thenReturn(List.of(item));

        Map<String, Object> result = service.overview();

        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertEquals(9L, metrics.get("consultTotal"));
        assertEquals(3L, metrics.get("consultWeek"));
        assertEquals(6L, metrics.get("applicationTotal"));
        assertEquals(5L, metrics.get("applicationWeek"));
        assertEquals(90.0, metrics.get("hitRate"));
        assertEquals(10L, metrics.get("hitLogTotal"));
        assertEquals("9 分钟", metrics.get("avgHandleText"));

        Map<String, Object> trend = (Map<String, Object>) result.get("trend");
        List<String> dates = (List<String>) trend.get("dates");
        List<Long> consult = (List<Long>) trend.get("consult");
        List<Long> application = (List<Long>) trend.get("application");
        assertEquals(7, dates.size());
        assertEquals(3L, consult.get(6));
        assertEquals(0L, consult.get(0));
        assertEquals(2L, application.get(6));

        List<Map<String, Object>> status = (List<Map<String, Object>>) result.get("statusDistribution");
        assertEquals(2, status.size());
        assertEquals("已通过", status.get(0).get("name"));
        assertEquals(1L, status.get(0).get("value"));
        assertEquals("已取消", status.get(1).get("name"));
        assertEquals(4L, status.get(1).get("value"));

        List<Map<String, Object>> intents = (List<Map<String, Object>>) result.get("intentDistribution");
        assertEquals(1, intents.size());
        assertEquals("政策咨询", intents.get(0).get("name"));

        List<Map<String, Object>> topItems = (List<Map<String, Object>>) result.get("topItems");
        assertEquals(1, topItems.size());
        assertEquals("学生请假办理", topItems.get(0).get("name"));
        assertEquals(5L, topItems.get(0).get("value"));

        Map<String, Object> extras = (Map<String, Object>) result.get("extras");
        assertEquals(3L, extras.get("kbActive"));
        assertEquals(1L, extras.get("feedbackHelpful"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void emptySourcesYieldNullRateAndDasText() {
        when(chatSessionMapper.selectCount(any())).thenReturn(0L, 0L);
        when(applicationMapper.selectCount(any())).thenReturn(0L, 0L);
        when(retrievalLogMapper.selectCount(any())).thenReturn(0L, 0L);
        when(documentMapper.selectCount(any())).thenReturn(0L, 0L);
        when(feedbackMapper.selectCount(any())).thenReturn(0L, 0L);
        when(chatMessageMapper.selectMaps(any())).thenReturn(
                List.<Map<String, Object>>of(),
                List.<Map<String, Object>>of());
        when(applicationMapper.selectMaps(any())).thenReturn(
                List.<Map<String, Object>>of(),
                List.<Map<String, Object>>of(),
                List.<Map<String, Object>>of(),
                List.<Map<String, Object>>of());

        Map<String, Object> result = service.overview();

        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertEquals(null, metrics.get("hitRate"));
        assertEquals("—", metrics.get("avgHandleText"));
        assertTrue(((List<?>) result.get("statusDistribution")).isEmpty());
        assertTrue(((List<?>) result.get("intentDistribution")).isEmpty());
        assertTrue(((List<?>) result.get("topItems")).isEmpty());
    }
}
