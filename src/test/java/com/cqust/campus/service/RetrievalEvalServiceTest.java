package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.ai.kb.VectorHit;
import com.cqust.campus.ai.retrieval.EvalSchemeResult;
import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RetrievalEvalReport;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.domain.entity.EvalCase;
import com.cqust.campus.domain.entity.EvalResult;
import com.cqust.campus.mapper.EvalCaseMapper;
import com.cqust.campus.mapper.EvalResultMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 检索评测单测：四方案 Recall@1/3/K 与 MRR 计算、逐用例结果入库。
 */
@ExtendWith(MockitoExtension.class)
class RetrievalEvalServiceTest {

    @Mock
    private EvalCaseMapper evalCaseMapper;
    @Mock
    private EvalResultMapper evalResultMapper;
    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private EmbeddingModel embeddingModel;
    @Mock
    private PgVectorRepository pgVectorRepository;
    @Mock
    private EsChunkRepository esChunkRepository;
    @Mock
    private MetadataFilterResolver metadataFilterResolver;
    @Mock
    private HybridRetrievalService hybridRetrievalService;

    private RetrievalEvalService service;

    @BeforeEach
    void setUp() {
        service = new RetrievalEvalService(evalCaseMapper, evalResultMapper, aiModelFactory,
                pgVectorRepository, esChunkRepository, metadataFilterResolver, hybridRetrievalService,
                new RetrievalProperties(), new ObjectMapper());
    }

    private EvalCase evalCase(long id, String question, long expectedChunkId) {
        EvalCase evalCase = new EvalCase();
        evalCase.setId(id);
        evalCase.setQuestion(question);
        evalCase.setExpectedChunks("[{\"clauseNo\":\"第X条\",\"chunkId\":" + expectedChunkId + "}]");
        evalCase.setStatus(1);
        return evalCase;
    }

    private Map<String, Object> bm25(long chunkId) {
        return Map.of("chunk_id", chunkId, "_score", 1.0);
    }

    private HybridHit hit(long chunkId, int rank) {
        return new HybridHit(chunkId, 3L, null, null, "标题", null, "内容",
                0, 0, 0, 0, 0, null, rank);
    }

    private HybridRetrievalResult hybridResult(String query, long... chunkIds) {
        java.util.List<HybridHit> hits = new java.util.ArrayList<>();
        for (int i = 0; i < chunkIds.length; i++) {
            hits.add(hit(chunkIds[i], i + 1));
        }
        return new HybridRetrievalResult(query, 20, chunkIds.length, 0,
                RetrievalFilter.EMPTY, false, hits);
    }

    @Test
    void computesRecallAndMrrForFourSchemes() {
        when(evalCaseMapper.selectList(any())).thenReturn(List.of(
                evalCase(1, "q1", 11), evalCase(2, "q2", 21)));
        when(metadataFilterResolver.resolveDocumentIds(any())).thenReturn(null);
        when(aiModelFactory.embeddingModel()).thenReturn(embeddingModel);
        when(embeddingModel.embed(anyString())).thenReturn(Response.from(Embedding.from(new float[4])));
        when(pgVectorRepository.search(any(float[].class), anyInt(), any())).thenReturn(
                List.of(new VectorHit(11L, 3L, "c", 0.9), new VectorHit(12L, 3L, "c", 0.8)),
                List.of(new VectorHit(22L, 3L, "c", 0.9), new VectorHit(23L, 3L, "c", 0.8)));
        when(esChunkRepository.search(anyString(), anyInt(), any())).thenReturn(
                List.of(bm25(12), bm25(11)),
                List.of(bm25(21), bm25(24)));
        when(hybridRetrievalService.search(anyString(), anyInt())).thenReturn(
                hybridResult("q1", 12, 11),
                hybridResult("q2", 21));
        when(evalResultMapper.insert(any(EvalResult.class))).thenReturn(1);

        RetrievalEvalReport report = service.run(5);

        assertEquals(2, report.caseCount());
        assertEquals(5, report.k());
        assertTrue(report.batchNo().startsWith("P1-11-"));
        Map<String, EvalSchemeResult> byScheme = report.strategies().stream()
                .collect(Collectors.toMap(EvalSchemeResult::scheme, Function.identity()));

        EvalSchemeResult vector = byScheme.get("VECTOR_ONLY");
        assertEquals(0.5, vector.recallAt1(), 1e-9);
        assertEquals(0.5, vector.recallAt3(), 1e-9);
        assertEquals(0.5, vector.recallAtK(), 1e-9);
        assertEquals(0.5, vector.mrr(), 1e-9);

        EvalSchemeResult bm25 = byScheme.get("BM25_ONLY");
        assertEquals(0.5, bm25.recallAt1(), 1e-9);
        assertEquals(1.0, bm25.recallAt3(), 1e-9);
        assertEquals(0.75, bm25.mrr(), 1e-9);

        EvalSchemeResult rrf = byScheme.get("HYBRID_RRF");
        assertEquals(1.0, rrf.recallAt1(), 1e-9);
        assertEquals(1.0, rrf.mrr(), 1e-9);

        EvalSchemeResult rerank = byScheme.get("HYBRID_RERANK");
        assertEquals(0.5, rerank.recallAt1(), 1e-9);
        assertEquals(1.0, rerank.recallAt3(), 1e-9);
        assertEquals(0.75, rerank.mrr(), 1e-9);

        verify(evalResultMapper, times(8)).insert(any(EvalResult.class));
    }
}
