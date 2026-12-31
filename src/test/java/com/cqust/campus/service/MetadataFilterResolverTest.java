package com.cqust.campus.service;

import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 元数据预过滤解析单测：生效文档闸门、结构条件精确匹配、适用对象文档级/条款级并集、条件交集。
 */
@ExtendWith(MockitoExtension.class)
class MetadataFilterResolverTest {

    @Mock
    private KbDocumentMapper documentMapper;
    @Mock
    private KbChunkMapper chunkMapper;

    private MetadataFilterResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new MetadataFilterResolver(documentMapper, chunkMapper);
    }

    private KbDocument document(long id) {
        KbDocument document = new KbDocument();
        document.setId(id);
        return document;
    }

    private KbChunk chunk(long documentId) {
        KbChunk chunk = new KbChunk();
        chunk.setDocumentId(documentId);
        return chunk;
    }

    @Test
    void returnsActiveDocumentIdsWhenFilterEmpty() {
        when(documentMapper.selectList(any())).thenReturn(List.of(document(3)));

        assertEquals(List.of(3L), resolver.resolveDocumentIds(RetrievalFilter.EMPTY));
        verifyNoInteractions(chunkMapper);
    }

    @Test
    void returnsEmptyWhenNoActiveDocument() {
        when(documentMapper.selectList(any())).thenReturn(List.of());

        assertTrue(resolver.resolveDocumentIds(RetrievalFilter.EMPTY).isEmpty());
    }

    @Test
    void resolvesStructuralConditionsToDocumentIds() {
        when(documentMapper.selectList(any()))
                .thenReturn(List.of(document(3)))
                .thenReturn(List.of(document(3)));

        List<Long> ids = resolver.resolveDocumentIds(new RetrievalFilter("2025-2026", "本科", null, null));

        assertEquals(List.of(3L), ids);
    }

    @Test
    void returnsEmptyWhenNoDocumentMatches() {
        when(documentMapper.selectList(any()))
                .thenReturn(List.of(document(3)))
                .thenReturn(List.of());

        assertTrue(resolver.resolveDocumentIds(new RetrievalFilter(null, "研究生", null, null)).isEmpty());
    }

    @Test
    void unionsDocumentAndChunkLevelApplicableObjectMatches() {
        when(documentMapper.selectList(any()))
                .thenReturn(List.of(document(3), document(5)))
                .thenReturn(List.of(document(3)));
        when(chunkMapper.selectList(any())).thenReturn(List.of(chunk(5)));

        List<Long> ids = resolver.resolveDocumentIds(new RetrievalFilter(null, null, null, "本专科"));

        assertEquals(Set.of(3L, 5L), Set.copyOf(ids));
    }

    @Test
    void intersectsStructuralAndObjectConditions() {
        when(documentMapper.selectList(any()))
                .thenReturn(List.of(document(3), document(4)))
                .thenReturn(List.of(document(3), document(4)))
                .thenReturn(List.of(document(3)));
        when(chunkMapper.selectList(any())).thenReturn(List.of());

        List<Long> ids = resolver.resolveDocumentIds(
                new RetrievalFilter("2025-2026", null, null, "本科生"));

        assertEquals(Set.of(3L), Set.copyOf(ids));
    }
}
