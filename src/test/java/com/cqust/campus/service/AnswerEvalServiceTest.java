package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.ai.tools.ToolGateway;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.EvalCase;
import com.cqust.campus.mapper.EvalCaseMapper;
import com.cqust.campus.mapper.EvalResultMapper;
import com.cqust.campus.mapper.KbChunkMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 生成对照评测单测：用例校验、异步任务启动与返回结构。
 */
@ExtendWith(MockitoExtension.class)
class AnswerEvalServiceTest {

    @Mock
    private EvalCaseMapper evalCaseMapper;
    @Mock
    private EvalResultMapper evalResultMapper;
    @Mock
    private KbChunkMapper chunkMapper;
    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private PgVectorRepository pgVectorRepository;
    @Mock
    private EsChunkRepository esChunkRepository;
    @Mock
    private HybridRetrievalService hybridRetrievalService;
    @Mock
    private ToolGateway toolGateway;
    @Mock
    private RetrievalProperties retrievalProperties;
    @Mock
    private TaskExecutor taskExecutor;

    private AnswerEvalService service;

    @BeforeEach
    void setUp() {
        service = new AnswerEvalService(evalCaseMapper, evalResultMapper, chunkMapper, aiModelFactory,
                pgVectorRepository, esChunkRepository, hybridRetrievalService, toolGateway,
                retrievalProperties, new ObjectMapper(), taskExecutor);
    }

    @Test
    void startRejectsWhenNoCases() {
        when(evalCaseMapper.selectList(any())).thenReturn(List.of());
        BusinessException error = assertThrows(BusinessException.class, () -> service.start(12));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void startReturnsBatchAndDispatchesAsyncTask() {
        EvalCase evalCase = new EvalCase();
        evalCase.setId(1L);
        evalCase.setQuestion("申请国家助学金需要什么条件？");
        evalCase.setExpectedChunks("[{\"clauseNo\":\"第三条\",\"chunkId\":18}]");
        when(evalCaseMapper.selectList(any())).thenReturn(List.of(evalCase));

        Map<String, Object> result = service.start(12);

        assertTrue(String.valueOf(result.get("batchNo")).startsWith("P5-02-"));
        assertEquals(1, result.get("caseCount"));
        assertEquals("RUNNING", result.get("status"));
        verify(taskExecutor).execute(any(Runnable.class));
    }
}
