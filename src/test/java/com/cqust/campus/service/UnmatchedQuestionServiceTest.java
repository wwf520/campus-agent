package com.cqust.campus.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.UnmatchedQuestion;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.UnmatchedQuestionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 未命中问题单测：哈希聚合、频次累加、处理动作与统计。
 */
@ExtendWith(MockitoExtension.class)
class UnmatchedQuestionServiceTest {

    @Mock
    private UnmatchedQuestionMapper unmatchedMapper;
    @Mock
    private SysUserMapper userMapper;

    private UnmatchedQuestionService service;

    @BeforeEach
    void setUp() {
        service = new UnmatchedQuestionService(unmatchedMapper, userMapper);
    }

    @Test
    void recordCreatesNewAggregatedRow() {
        when(unmatchedMapper.selectOne(any())).thenReturn(null);

        service.record("今天天气怎么样？", 1);

        ArgumentCaptor<UnmatchedQuestion> captor = ArgumentCaptor.forClass(UnmatchedQuestion.class);
        verify(unmatchedMapper).insert(captor.capture());
        UnmatchedQuestion row = captor.getValue();
        assertEquals(64, row.getQuestionHash().length());
        assertTrue(row.getQuestionHash().matches("[0-9a-f]{64}"));
        assertEquals(1, row.getReason());
        assertEquals(1, row.getOccurCount());
        assertEquals(0, row.getStatus());
        assertEquals("今天天气怎么样？", row.getQuestion());
    }

    @Test
    void recordIncrementsExistingAndReopensHandled() {
        UnmatchedQuestion existing = new UnmatchedQuestion();
        existing.setId(7L);
        existing.setStatus(1);
        when(unmatchedMapper.selectOne(any())).thenReturn(existing);

        service.record("今天天气怎么样", 1);

        verify(unmatchedMapper, never()).insert(any(UnmatchedQuestion.class));
        verify(unmatchedMapper).update(any(), any());
    }

    @Test
    void recordSameNormalizedQuestionSharesHash() {
        when(unmatchedMapper.selectOne(any())).thenReturn(null);

        service.record("今天 天气怎么样？", 1);
        ArgumentCaptor<UnmatchedQuestion> first = ArgumentCaptor.forClass(UnmatchedQuestion.class);
        verify(unmatchedMapper).insert(first.capture());

        service.record("今天天气怎么样", 1);
        ArgumentCaptor<UnmatchedQuestion> second = ArgumentCaptor.forClass(UnmatchedQuestion.class);
        verify(unmatchedMapper, org.mockito.Mockito.times(2)).insert(second.capture());

        assertEquals(first.getAllValues().get(0).getQuestionHash(),
                second.getAllValues().get(1).getQuestionHash());
    }

    @Test
    void handleRejectsInvalidStatus() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.handle(1L, 7L, 3, "x"));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void handleWritesOperatorAndNote() {
        UnmatchedQuestion row = new UnmatchedQuestion();
        row.setId(7L);
        row.setStatus(0);
        when(unmatchedMapper.selectById(7L)).thenReturn(row);

        service.handle(1L, 7L, 1, "已补充政策文档");

        verify(unmatchedMapper).update(any(), any());
    }

    @Test
    void handleUnknownQuestionThrowsNotFound() {
        when(unmatchedMapper.selectById(9L)).thenReturn(null);
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.handle(1L, 9L, 2, null));
        assertEquals(ErrorCode.NOT_FOUND.getCode(), error.getCode());
    }

    @Test
    void reopenSetsPending() {
        UnmatchedQuestion row = new UnmatchedQuestion();
        row.setId(7L);
        row.setStatus(2);
        when(unmatchedMapper.selectById(7L)).thenReturn(row);

        service.reopen(7L);

        verify(unmatchedMapper).update(any(), any());
    }

    @Test
    void summaryAggregatesCountsAndOccurrences() {
        when(unmatchedMapper.selectMaps(any())).thenReturn(List.of(
                Map.of("status", 0, "c", 2L, "total_occur", 5L),
                Map.of("status", 1, "c", 1L, "total_occur", 3L)));

        Map<String, Object> summary = service.summary();

        assertEquals(2L, summary.get("pending"));
        assertEquals(1L, summary.get("handled"));
        assertEquals(0L, summary.get("ignored"));
        assertEquals(3L, summary.get("totalCount"));
        assertEquals(8L, summary.get("totalOccur"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageMapsTextsAndHandlerNames() {
        Page<UnmatchedQuestion> page = new Page<>(1, 10);
        UnmatchedQuestion row = new UnmatchedQuestion();
        row.setId(7L);
        row.setQuestion("今天天气怎么样");
        row.setReason(1);
        row.setOccurCount(3);
        row.setStatus(1);
        row.setFirstSeenAt(LocalDateTime.now().minusDays(1));
        row.setLastSeenAt(LocalDateTime.now());
        row.setHandleNote("已补充知识库");
        row.setHandledBy(1L);
        page.setRecords(List.of(row));
        page.setTotal(1);
        when(unmatchedMapper.selectPage(any(), any())).thenReturn(page);
        SysUser admin = new SysUser();
        admin.setId(1L);
        admin.setWorkNo("ADMIN001");
        admin.setRealName("系统管理员");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(admin));

        Map<String, Object> result = service.page(null, null, 1, 10);

        assertEquals(1L, result.get("total"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals("无召回", rows.get(0).get("reasonText"));
        assertEquals("已处理", rows.get(0).get("statusText"));
        assertEquals("系统管理员", rows.get(0).get("handlerName"));
        assertEquals(3, rows.get(0).get("occurCount"));
    }
}
