package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.KbChunkDraft;
import com.cqust.campus.ai.kb.KbIngestCommand;
import com.cqust.campus.ai.kb.KbIngestResult;
import com.cqust.campus.ai.kb.KbPreviewResult;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识库入库单测：MySQL 落库编排 + 向量化重试 + 失败计数。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeIngestServiceTest {

    @Mock
    private KbPreviewService previewService;
    @Mock
    private KbDocumentMapper documentMapper;
    @Mock
    private KbChunkMapper chunkMapper;
    @Mock
    private PgVectorRepository pgVectorRepository;
    @Mock
    private EsChunkRepository esChunkRepository;
    @Mock
    private AiModelFactory aiModelFactory;
    @Mock
    private EmbeddingModel embeddingModel;
    @Mock
    private TransactionTemplate transactionTemplate;

    private final MultipartFile file = mock(MultipartFile.class);
    private KnowledgeIngestService service;

    @BeforeEach
    void setUp() {
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });
        when(aiModelFactory.embeddingModel()).thenReturn(embeddingModel);
        when(aiModelFactory.embeddingModelName()).thenReturn("text-embedding-v4");
        when(aiModelFactory.embeddingDimension()).thenReturn(1024);
        when(esChunkRepository.indexChunks(any(KbDocument.class), anyList())).thenReturn(2);
        when(documentMapper.insert(any(KbDocument.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, KbDocument.class).setId(100L);
            return 1;
        });
        AtomicLong chunkId = new AtomicLong(1);
        when(chunkMapper.insert(any(KbChunk.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, KbChunk.class).setId(chunkId.getAndIncrement());
            return 1;
        });
        service = new KnowledgeIngestService(previewService, documentMapper, chunkMapper,
                pgVectorRepository, esChunkRepository, aiModelFactory,
                org.mockito.Mockito.mock(ObjectStorageService.class), transactionTemplate);
    }

    private KbPreviewResult twoChunks() {
        return new KbPreviewResult("policy.txt", 120, 2, List.of(
                new KbChunkDraft("第一章 总则", "第一条", "标题A", "内容A", null, null),
                new KbChunkDraft("第一章 总则", "第二条", "标题B", "内容B", null, null)));
    }

    @Test
    void retriesEmbeddingOnceAndWritesBothVectors() {
        when(previewService.preview(file)).thenReturn(twoChunks());
        when(embeddingModel.embed("内容A"))
                .thenThrow(new RuntimeException("rate limit"))
                .thenReturn(Response.from(Embedding.from(new float[1024])));
        when(embeddingModel.embed("内容B")).thenReturn(Response.from(Embedding.from(new float[1024])));
        when(pgVectorRepository.upsert(anyLong(), anyLong(), anyString(), any(float[].class), anyString()))
                .thenReturn(1);

        KbIngestResult result = service.ingest(file, new KbIngestCommand(
                "测试办法", null, null, "2025-2026", "本科", "计算机科学与工程学院", "全日制本专科在校学生",
                null, null, null, "V1.0"));

        assertEquals(100L, result.documentId());
        assertEquals(2, result.chunkCount());
        assertEquals(2, result.vectorSuccess());
        assertEquals(0, result.vectorFailed());
        assertEquals(2, result.esSuccess());
        assertEquals(0, result.esFailed());
        verify(embeddingModel, times(2)).embed("内容A");
        verify(embeddingModel, times(1)).embed("内容B");
        verify(pgVectorRepository, times(2)).upsert(anyLong(), eq(100L), anyString(), any(float[].class), eq("text-embedding-v4"));
    }

    @Test
    void countsFailuresWhenEmbeddingKeepsFailing() {
        when(previewService.preview(file)).thenReturn(twoChunks());
        when(embeddingModel.embed(anyString())).thenThrow(new RuntimeException("down"));

        KbIngestResult result = service.ingest(file, new KbIngestCommand(
                "测试办法", null, null, null, null, null, null, null, null, null, null));

        assertEquals(2, result.chunkCount());
        assertEquals(0, result.vectorSuccess());
        assertEquals(2, result.vectorFailed());
        assertEquals(2, result.esSuccess());
        verify(embeddingModel, times(3)).embed("内容A");
        verify(embeddingModel, times(3)).embed("内容B");
        verify(pgVectorRepository, never()).upsert(anyLong(), anyLong(), anyString(), any(float[].class), anyString());
    }
}
