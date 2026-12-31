package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.KnowledgeLifecycleResult;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 生命周期单测：审核生效触发同文号旧版本失效隔离、缺向量时重建、失效清理索引。
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeLifecycleServiceTest {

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

    private KnowledgeLifecycleService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeLifecycleService(documentMapper, chunkMapper,
                pgVectorRepository, esChunkRepository, aiModelFactory);
    }

    private KbDocument document(long id, String docNo, int status) {
        KbDocument document = new KbDocument();
        document.setId(id);
        document.setTitle("测试办法");
        document.setDocNo(docNo);
        document.setStatus(status);
        return document;
    }

    private KbChunk chunk(long id, long documentId) {
        KbChunk chunk = new KbChunk();
        chunk.setId(id);
        chunk.setDocumentId(documentId);
        chunk.setContent("内容" + id);
        chunk.setStatus(0);
        return chunk;
    }

    @Test
    void approveReplacesOldVersionAndIsolatesIt() {
        KbDocument target = document(4, "TEST-001", 0);
        KbDocument oldVersion = document(3, "TEST-001", 1);
        when(documentMapper.selectById(4L)).thenReturn(target);
        when(documentMapper.selectList(any())).thenReturn(List.of(oldVersion));
        when(documentMapper.updateById(any(KbDocument.class))).thenReturn(1);
        when(chunkMapper.update(any(), any())).thenReturn(1);
        when(chunkMapper.selectList(any())).thenReturn(List.of(chunk(31, 4), chunk(32, 4)));
        when(pgVectorRepository.countByDocumentId(4L)).thenReturn(2);
        when(esChunkRepository.indexChunks(any(KbDocument.class), anyList())).thenReturn(2);
        when(pgVectorRepository.deleteByDocumentId(3L)).thenReturn(7);
        when(esChunkRepository.deleteByDocumentId(3L)).thenReturn(7L);

        KnowledgeLifecycleResult result = service.approve(4L);

        assertEquals("ACTIVE", result.status());
        assertEquals(List.of(3L), result.offlinedDocumentIds());
        assertEquals(2, result.chunkCount());
        assertEquals(2, result.esIndexed());
        assertEquals(1, target.getStatus());
        assertEquals(0, oldVersion.getStatus());
        verify(pgVectorRepository).deleteByDocumentId(3L);
        verify(esChunkRepository).deleteByDocumentId(3L);
        verify(pgVectorRepository, never())
                .upsert(anyLong(), anyLong(), anyString(), any(float[].class), anyString());
    }

    @Test
    void approveRebuildsMissingVectors() {
        KbDocument target = document(4, "TEST-001", 0);
        when(documentMapper.selectById(4L)).thenReturn(target);
        when(documentMapper.selectList(any())).thenReturn(List.of());
        when(documentMapper.updateById(any(KbDocument.class))).thenReturn(1);
        when(chunkMapper.update(any(), any())).thenReturn(1);
        when(chunkMapper.selectList(any())).thenReturn(List.of(chunk(31, 4)));
        when(pgVectorRepository.countByDocumentId(4L)).thenReturn(0);
        when(aiModelFactory.embeddingModel()).thenReturn(embeddingModel);
        when(aiModelFactory.embeddingModelName()).thenReturn("text-embedding-v4");
        when(aiModelFactory.embeddingDimension()).thenReturn(8);
        when(embeddingModel.embed("内容31")).thenReturn(Response.from(Embedding.from(new float[8])));
        when(pgVectorRepository.upsert(anyLong(), eq(4L), anyString(), any(float[].class), eq("text-embedding-v4")))
                .thenReturn(1);
        when(esChunkRepository.indexChunks(any(KbDocument.class), anyList())).thenReturn(1);

        KnowledgeLifecycleResult result = service.approve(4L);

        assertEquals(1, result.embeddingWritten());
        assertEquals(0, result.embeddingFailed());
        verify(pgVectorRepository).upsert(eq(31L), eq(4L), eq("内容31"), any(float[].class), eq("text-embedding-v4"));
    }

    @Test
    void offlineClearsStatusAndIndexes() {
        KbDocument document = document(5, "TEST-002", 1);
        when(documentMapper.selectById(5L)).thenReturn(document);
        when(documentMapper.updateById(any(KbDocument.class))).thenReturn(1);
        when(chunkMapper.update(any(), any())).thenReturn(1);
        when(pgVectorRepository.deleteByDocumentId(5L)).thenReturn(3);
        when(esChunkRepository.deleteByDocumentId(5L)).thenReturn(3L);
        when(chunkMapper.selectCount(any())).thenReturn(3L);

        KnowledgeLifecycleResult result = service.offline(5L);

        assertEquals("OFFLINE", result.status());
        assertEquals(0, document.getStatus());
        verify(pgVectorRepository).deleteByDocumentId(5L);
        verify(esChunkRepository).deleteByDocumentId(5L);
    }
}
