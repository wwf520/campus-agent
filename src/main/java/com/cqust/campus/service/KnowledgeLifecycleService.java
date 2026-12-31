package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.KnowledgeLifecycleResult;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 文档生命周期（P1-09）：审核生效、同文号旧版本自动失效、增量版本替换与检索库隔离。
 * MySQL 状态是第一道闸（检索只认 status=1），PG/ES 物理删除是第二道闸。
 */
@Service
public class KnowledgeLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeLifecycleService.class);

    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;
    private final PgVectorRepository pgVectorRepository;
    private final EsChunkRepository esChunkRepository;
    private final AiModelFactory aiModelFactory;

    public KnowledgeLifecycleService(KbDocumentMapper documentMapper,
                                     KbChunkMapper chunkMapper,
                                     PgVectorRepository pgVectorRepository,
                                     EsChunkRepository esChunkRepository,
                                     AiModelFactory aiModelFactory) {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.pgVectorRepository = pgVectorRepository;
        this.esChunkRepository = esChunkRepository;
        this.aiModelFactory = aiModelFactory;
    }

    public Page<KbDocument> page(long current, long size, String keyword, Integer status) {
        Page<KbDocument> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        QueryWrapper<KbDocument> query = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            query.and(wrapper -> wrapper.like("title", trimmed).or().like("doc_no", trimmed));
        }
        if (status != null) {
            query.eq("status", status);
        }
        query.orderByDesc("id");
        return documentMapper.selectPage(page, query);
    }

    public KnowledgeLifecycleResult approve(long documentId) {
        KbDocument document = requireDocument(documentId);
        List<Long> offlined = new ArrayList<>();
        for (KbDocument oldVersion : findOtherActiveVersions(document)) {
            offlineInternal(oldVersion);
            offlined.add(oldVersion.getId());
            log.info("版本替换：旧文档自动失效 documentId={} replacedBy={}", oldVersion.getId(), documentId);
        }

        document.setStatus(1);
        document.setPublishedAt(LocalDateTime.now());
        documentMapper.updateById(document);
        chunkMapper.update(null, new UpdateWrapper<KbChunk>()
                .eq("document_id", documentId)
                .set("status", 1));

        List<KbChunk> chunks = chunkMapper.selectList(
                new QueryWrapper<KbChunk>().eq("document_id", documentId).orderByAsc("id"));
        EmbeddingStats embedding = ensureVectors(documentId, chunks);
        int esIndexed = esChunkRepository.indexChunks(document, chunks);
        log.info("文档审核生效 documentId={} chunks={} embeddingWritten={} embeddingFailed={} esIndexed={} offlined={}",
                documentId, chunks.size(), embedding.written(), embedding.failed(), esIndexed, offlined);
        return new KnowledgeLifecycleResult(documentId, "ACTIVE", offlined, chunks.size(),
                embedding.written(), embedding.failed(), esIndexed);
    }

    public KnowledgeLifecycleResult offline(long documentId) {
        KbDocument document = requireDocument(documentId);
        offlineInternal(document);
        int chunkCount = Math.toIntExact(chunkMapper.selectCount(
                new QueryWrapper<KbChunk>().eq("document_id", documentId)));
        log.info("文档已失效并从检索库隔离 documentId={} chunks={}", documentId, chunkCount);
        return new KnowledgeLifecycleResult(documentId, "OFFLINE", List.of(), chunkCount, 0, 0, 0);
    }

    private void offlineInternal(KbDocument document) {
        document.setStatus(0);
        documentMapper.updateById(document);
        chunkMapper.update(null, new UpdateWrapper<KbChunk>()
                .eq("document_id", document.getId())
                .set("status", 0));
        try {
            pgVectorRepository.deleteByDocumentId(document.getId());
        } catch (Exception e) {
            log.warn("PG 向量删除失败 documentId={}: {}", document.getId(), e.getMessage());
        }
        esChunkRepository.deleteByDocumentId(document.getId());
    }

    /** 重新生效时若向量已被清理则重建；已有完整向量则跳过（入库时通常已生成）。 */
    private EmbeddingStats ensureVectors(long documentId, List<KbChunk> chunks) {
        int existing = pgVectorRepository.countByDocumentId(documentId);
        if (chunks.isEmpty() || existing >= chunks.size()) {
            return new EmbeddingStats(0, 0);
        }
        int written = 0;
        int failed = 0;
        try {
            EmbeddingModel model = aiModelFactory.embeddingModel();
            String modelName = aiModelFactory.embeddingModelName();
            int dimension = aiModelFactory.embeddingDimension();
            for (KbChunk chunk : chunks) {
                try {
                    float[] vector = model.embed(chunk.getContent()).content().vector();
                    if (vector.length != dimension) {
                        failed++;
                        log.warn("重新生效向量维度不匹配 chunkId={} expected={} actual={}",
                                chunk.getId(), dimension, vector.length);
                        continue;
                    }
                    pgVectorRepository.upsert(chunk.getId(), documentId, chunk.getContent(), vector, modelName);
                    written++;
                } catch (Exception e) {
                    failed++;
                    log.warn("重新生效向量化失败 chunkId={}: {}", chunk.getId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            failed += chunks.size();
            log.warn("重新生效时 Embedding 模型不可用: {}", e.getMessage());
        }
        return new EmbeddingStats(written, failed);
    }

    private List<KbDocument> findOtherActiveVersions(KbDocument document) {
        QueryWrapper<KbDocument> query = new QueryWrapper<KbDocument>()
                .eq("status", 1)
                .ne("id", document.getId());
        if (hasText(document.getDocNo())) {
            query.eq("doc_no", document.getDocNo());
        } else {
            query.eq("title", document.getTitle());
        }
        return documentMapper.selectList(query);
    }

    private KbDocument requireDocument(long documentId) {
        KbDocument document = documentMapper.selectById(documentId);
        if (document == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文档不存在：" + documentId);
        }
        return document;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record EmbeddingStats(int written, int failed) {
    }
}
