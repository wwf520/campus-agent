package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.KbChunkDraft;
import com.cqust.campus.ai.kb.KbIngestCommand;
import com.cqust.campus.ai.kb.KbIngestResult;
import com.cqust.campus.ai.kb.KbPreviewResult;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 知识库入库：解析 → 条款切分 → MySQL 落库 → bge-m3 向量化 → pgvector 写入（带重试）。
 * 文档默认 status=0（未生效），管理端审核后置为生效（P1-09）。
 */
@Service
public class KnowledgeIngestService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeIngestService.class);
    private static final int EMBED_ATTEMPTS = 3;

    private final KbPreviewService previewService;
    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;
    private final PgVectorRepository pgVectorRepository;
    private final EsChunkRepository esChunkRepository;
    private final AiModelFactory aiModelFactory;
    private final ObjectStorageService objectStorageService;
    private final TransactionTemplate transactionTemplate;

    public KnowledgeIngestService(KbPreviewService previewService,
                                  KbDocumentMapper documentMapper,
                                  KbChunkMapper chunkMapper,
                                  PgVectorRepository pgVectorRepository,
                                  EsChunkRepository esChunkRepository,
                                  AiModelFactory aiModelFactory,
                                  ObjectStorageService objectStorageService,
                                  TransactionTemplate transactionTemplate) {
        this.previewService = previewService;
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.pgVectorRepository = pgVectorRepository;
        this.esChunkRepository = esChunkRepository;
        this.aiModelFactory = aiModelFactory;
        this.objectStorageService = objectStorageService;
        this.transactionTemplate = transactionTemplate;
    }

    public KbIngestResult ingest(MultipartFile file, KbIngestCommand command) {
        if (command.title() == null || command.title().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文件标题不能为空");
        }
        KbPreviewResult preview = previewService.preview(file);
        if (preview.chunks().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "未解析出条款，请检查文件内容");
        }

        KbDocument document = new KbDocument();
        document.setTitle(command.title().trim());
        document.setDocNo(command.docNo());
        document.setCategory(command.category());
        document.setAcademicYear(command.academicYear());
        document.setEducationLevel(command.educationLevel());
        document.setCollege(command.college());
        document.setApplicableObject(command.applicableObject());
        document.setSourceOrgId(command.sourceOrgId());
        document.setEffectiveDate(command.effectiveDate());
        document.setExpireDate(command.expireDate());
        document.setVersion(command.version() == null || command.version().isBlank() ? "V1.0" : command.version());
        document.setFileType(fileType(preview.fileName()));
        document.setFileUrl(objectStorageService.store(file, "kb"));
        document.setStatus(0);
        document.setChunkCount(preview.chunkCount());
        document.setCreatedBy(SecurityUtils.userIdOrNull());

        List<KbChunk> chunks = transactionTemplate.execute(status -> {
            documentMapper.insert(document);
            List<KbChunk> saved = new ArrayList<>(preview.chunkCount());
            for (KbChunkDraft draft : preview.chunks()) {
                KbChunk chunk = new KbChunk();
                chunk.setDocumentId(document.getId());
                chunk.setChapter(draft.chapter());
                chunk.setClauseNo(draft.clauseNo());
                chunk.setTitle(draft.title());
                chunk.setContent(draft.content());
                chunk.setApplicableObject(draft.applicableObject());
                chunk.setEffectiveDate(draft.effectiveDate() != null ? draft.effectiveDate() : command.effectiveDate());
                chunk.setStatus(1);
                chunk.setTokenCount(draft.content() == null ? 0 : draft.content().length());
                chunkMapper.insert(chunk);
                saved.add(chunk);
            }
            return saved;
        });
        if (chunks == null || chunks.isEmpty()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "条款入库失败");
        }

        EmbeddingModel embeddingModel = aiModelFactory.embeddingModel();
        String modelName = aiModelFactory.embeddingModelName();
        int expectedDimension = aiModelFactory.embeddingDimension();
        int success = 0;
        int failed = 0;
        for (KbChunk chunk : chunks) {
            float[] vector = embedWithRetry(embeddingModel, chunk);
            if (vector == null) {
                failed++;
                continue;
            }
            if (vector.length != expectedDimension) {
                failed++;
                log.warn("向量维度不匹配 chunkId={} expected={} actual={}",
                        chunk.getId(), expectedDimension, vector.length);
                continue;
            }
            try {
                pgVectorRepository.upsert(chunk.getId(), document.getId(), chunk.getContent(), vector, modelName);
                success++;
            } catch (Exception e) {
                failed++;
                log.warn("向量写入失败 chunkId={}: {}", chunk.getId(), e.getMessage());
            }
        }
        int esSuccess = esChunkRepository.indexChunks(document, chunks);
        int esFailed = chunks.size() - esSuccess;
        log.info("知识库入库完成 documentId={} chunks={} vectorSuccess={} vectorFailed={} esSuccess={} esFailed={}",
                document.getId(), chunks.size(), success, failed, esSuccess, esFailed);
        return new KbIngestResult(document.getId(), chunks.size(), success, failed, esSuccess, esFailed);
    }

    private float[] embedWithRetry(EmbeddingModel embeddingModel, KbChunk chunk) {
        for (int attempt = 1; attempt <= EMBED_ATTEMPTS; attempt++) {
            try {
                return embeddingModel.embed(chunk.getContent()).content().vector();
            } catch (Exception e) {
                if (attempt == EMBED_ATTEMPTS) {
                    log.warn("向量化失败（已重试 {} 次）chunkId={}: {}", EMBED_ATTEMPTS, chunk.getId(), e.getMessage());
                } else {
                    log.warn("向量化第 {} 次失败，{}ms 后重试 chunkId={}: {}",
                            attempt, 300L * attempt, chunk.getId(), e.getMessage());
                    sleep(300L * attempt);
                }
            }
        }
        return null;
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String fileType(String fileName) {
        if (fileName == null) {
            return "UNKNOWN";
        }
        int index = fileName.lastIndexOf('.');
        return index < 0 ? "UNKNOWN" : fileName.substring(index + 1).toLowerCase(Locale.ROOT);
    }
}
