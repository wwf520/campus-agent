package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.ai.kb.VectorHit;
import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RerankClient;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.mapper.KbChunkMapper;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 混合检索编排单测：RRF 排序、重排生效与降级回退、单路故障降级。
 */
@ExtendWith(MockitoExtension.class)
class HybridRetrievalServiceTest {

    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private EmbeddingModel embeddingModel;
    @Mock
    private PgVectorRepository pgVectorRepository;
    @Mock
    private EsChunkRepository esChunkRepository;
    @Mock
    private KbChunkMapper chunkMapper;
    @Mock
    private MetadataFilterResolver metadataFilterResolver;
    @Mock
    private RerankClient rerankClient;

    private HybridRetrievalService service;

    @BeforeEach
    void setUp() {
        service = new HybridRetrievalService(aiModelFactory, pgVectorRepository, esChunkRepository,
                chunkMapper, metadataFilterResolver, rerankClient, new RetrievalProperties());
    }

    private KbChunk chunk(long id) {
        KbChunk chunk = new KbChunk();
        chunk.setId(id);
        chunk.setDocumentId(3L);
        chunk.setChapter("第一章 总则");
        chunk.setClauseNo("第" + id + "条");
        chunk.setTitle("标题" + id);
        chunk.setContent("内容" + id);
        return chunk;
    }

    private Map<String, Object> bm25(long chunkId, double score) {
        return Map.of("chunk_id", chunkId, "_score", score);
    }

    private void stubTwoWayRecall() {
        when(metadataFilterResolver.resolveDocumentIds(any())).thenReturn(null);
        when(aiModelFactory.embeddingModel()).thenReturn(embeddingModel);
        when(embeddingModel.embed("助学金申请条件"))
                .thenReturn(Response.from(Embedding.from(new float[1024])));
        when(pgVectorRepository.search(any(float[].class), anyInt(), any())).thenReturn(List.of(
                new VectorHit(1L, 3L, "内容1", 0.90),
                new VectorHit(2L, 3L, "内容2", 0.80),
                new VectorHit(3L, 3L, "内容3", 0.70)));
        when(esChunkRepository.search(anyString(), anyInt(), any())).thenReturn(List.of(
                bm25(3L, 5.0), bm25(4L, 4.0)));
        when(chunkMapper.selectBatchIds(anyCollection()))
                .thenReturn(List.of(chunk(1), chunk(2), chunk(3), chunk(4)));
    }

    @Test
    void appliesRerankOrderAndScores() {
        stubTwoWayRecall();
        // RRF 顺序：chunk3（两路均命中）→ chunk1 → chunk2 → chunk4
        when(rerankClient.rerank(anyString(), anyList(), anyInt())).thenReturn(List.of(
                new RerankClient.RerankResult(0, 0.95),
                new RerankClient.RerankResult(1, 0.90)));

        HybridRetrievalResult result = service.search("助学金申请条件", 3);

        assertTrue(result.rerankApplied());
        assertEquals(3, result.vectorHitCount());
        assertEquals(2, result.bm25HitCount());
        assertEquals(2, result.hits().size());
        HybridHit first = result.hits().get(0);
        assertEquals(3L, first.chunkId());
        assertEquals(1, first.rank());
        assertEquals(3, first.vectorRank());
        assertEquals(1, first.bm25Rank());
        assertEquals(0.95, first.rerankScore());
        assertEquals(1L, result.hits().get(1).chunkId());
    }

    @Test
    void fallsBackToRrfOrderWhenRerankUnavailable() {
        stubTwoWayRecall();
        when(rerankClient.rerank(anyString(), anyList(), anyInt())).thenReturn(List.of());

        HybridRetrievalResult result = service.search("助学金申请条件", 4);

        assertFalse(result.rerankApplied());
        assertEquals(List.of(3L, 1L, 2L, 4L),
                result.hits().stream().map(HybridHit::chunkId).toList());
        assertNull(result.hits().get(0).rerankScore());
        assertTrue(result.hits().get(0).rrfScore() > result.hits().get(1).rrfScore());
    }

    @Test
    void degradesToBm25WhenEmbeddingFails() {
        when(metadataFilterResolver.resolveDocumentIds(any())).thenReturn(null);
        when(aiModelFactory.embeddingModel()).thenReturn(embeddingModel);
        when(embeddingModel.embed(anyString())).thenThrow(new RuntimeException("embedding down"));
        when(esChunkRepository.search(anyString(), anyInt(), any())).thenReturn(List.of(
                bm25(3L, 5.0), bm25(4L, 4.0)));
        when(chunkMapper.selectBatchIds(anyCollection()))
                .thenReturn(List.of(chunk(3), chunk(4)));
        when(rerankClient.rerank(anyString(), anyList(), anyInt())).thenReturn(List.of());

        HybridRetrievalResult result = service.search("助学金申请条件", null);

        assertEquals(0, result.vectorHitCount());
        assertEquals(2, result.bm25HitCount());
        assertEquals(2, result.hits().size());
        assertEquals(3L, result.hits().get(0).chunkId());
        assertEquals(0, result.hits().get(0).vectorRank());
        assertEquals(1, result.hits().get(0).bm25Rank());
        assertEquals(0.0, result.hits().get(0).vectorScore());
    }

    @Test
    void appliesMetadataPrefilterToBothRecallPaths() {
        when(metadataFilterResolver.resolveDocumentIds(any())).thenReturn(List.of(3L));
        when(aiModelFactory.embeddingModel()).thenReturn(embeddingModel);
        when(embeddingModel.embed("助学金申请条件"))
                .thenReturn(Response.from(Embedding.from(new float[1024])));
        when(pgVectorRepository.search(any(float[].class), anyInt(), eq(List.of(3L))))
                .thenReturn(List.of(new VectorHit(1L, 3L, "内容1", 0.90)));
        when(esChunkRepository.search(anyString(), anyInt(), eq(List.of(3L))))
                .thenReturn(List.of(bm25(1L, 5.0)));
        when(chunkMapper.selectBatchIds(anyCollection())).thenReturn(List.of(chunk(1)));
        when(rerankClient.rerank(anyString(), anyList(), anyInt())).thenReturn(List.of());

        RetrievalFilter filter = new RetrievalFilter("2025-2026", "本科", null, null);
        HybridRetrievalResult result = service.search("助学金申请条件", 5, filter);

        assertEquals(filter, result.filter());
        assertEquals(1, result.vectorHitCount());
        assertEquals(1, result.bm25HitCount());
        assertEquals(1, result.hits().size());
        assertEquals(1L, result.hits().get(0).chunkId());
    }

    @Test
    void returnsEmptyWhenMetadataFilterMatchesNoDocument() {
        when(metadataFilterResolver.resolveDocumentIds(any())).thenReturn(List.of());

        HybridRetrievalResult result = service.search("助学金申请条件", 5,
                new RetrievalFilter("2024-2025", null, null, null));

        assertTrue(result.hits().isEmpty());
        assertEquals(0, result.vectorHitCount());
        assertEquals(0, result.bm25HitCount());
        verifyNoInteractions(pgVectorRepository, esChunkRepository, aiModelFactory);
    }
}
