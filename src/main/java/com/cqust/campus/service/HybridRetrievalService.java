package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.ai.kb.VectorHit;
import com.cqust.campus.ai.retrieval.FusedCandidate;
import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RerankClient;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.ai.retrieval.RrfFuser;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.mapper.KbChunkMapper;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 混合召回（P1-07）：向量 TopN + BM25 TopN → RRF 融合 → 重排精排。
 * 单路失败自动降级为另一路；重排不可用时保留 RRF 顺序（报告 §2.3.4 / §2.3.5）。
 */
@Service
public class HybridRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(HybridRetrievalService.class);

    private final AiModelFactory aiModelFactory;
    private final PgVectorRepository pgVectorRepository;
    private final EsChunkRepository esChunkRepository;
    private final KbChunkMapper chunkMapper;
    private final MetadataFilterResolver metadataFilterResolver;
    private final RerankClient rerankClient;
    private final RetrievalProperties properties;

    public HybridRetrievalService(AiModelFactory aiModelFactory,
                                  PgVectorRepository pgVectorRepository,
                                  EsChunkRepository esChunkRepository,
                                  KbChunkMapper chunkMapper,
                                  MetadataFilterResolver metadataFilterResolver,
                                  RerankClient rerankClient,
                                  RetrievalProperties properties) {
        this.aiModelFactory = aiModelFactory;
        this.pgVectorRepository = pgVectorRepository;
        this.esChunkRepository = esChunkRepository;
        this.chunkMapper = chunkMapper;
        this.metadataFilterResolver = metadataFilterResolver;
        this.rerankClient = rerankClient;
        this.properties = properties;
    }

    public HybridRetrievalResult search(String query, Integer topK) {
        return search(query, topK, RetrievalFilter.EMPTY);
    }

    public HybridRetrievalResult search(String query, Integer topK, RetrievalFilter filter) {
        if (query == null || query.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "检索内容不能为空");
        }
        String trimmed = query.trim();
        int recall = Math.max(properties.getRecallSize(), 1);
        int limit = topK == null
                ? Math.max(properties.getDefaultTopK(), 1)
                : Math.min(Math.max(topK, 1), 50);
        RetrievalFilter effectiveFilter = filter == null ? RetrievalFilter.EMPTY : filter;

        List<Long> allowedDocumentIds = metadataFilterResolver.resolveDocumentIds(effectiveFilter);
        if (allowedDocumentIds != null && allowedDocumentIds.isEmpty()) {
            log.info("混合检索 query={} 元数据过滤无命中，返回空", trimmed);
            return new HybridRetrievalResult(trimmed, recall, 0, 0, effectiveFilter, false, List.of());
        }

        List<VectorHit> vectorHits = vectorSearch(trimmed, recall, allowedDocumentIds);
        List<Bm25Hit> bm25Hits = bm25Search(trimmed, recall, allowedDocumentIds);

        List<FusedCandidate> fused = RrfFuser.fuse(
                vectorHits.stream().map(VectorHit::chunkId).toList(),
                bm25Hits.stream().map(Bm25Hit::chunkId).toList(),
                properties.getRrfK());
        List<FusedCandidate> candidates = fused.stream()
                .limit(Math.max(properties.getRerankCandidates(), limit))
                .toList();
        List<HybridHit> hits = toHits(candidates, vectorHits, bm25Hits);

        boolean rerankApplied = false;
        if (!hits.isEmpty()) {
            List<RerankClient.RerankResult> reranked = rerankClient.rerank(
                    trimmed,
                    hits.stream().map(this::rerankText).toList(),
                    Math.min(limit, hits.size()));
            if (!reranked.isEmpty()) {
                rerankApplied = true;
                hits = reorderByRerank(hits, reranked);
            }
        }
        List<HybridHit> top = hits.stream().limit(limit).toList();
        log.info("混合检索 query={} recall={} filter={} vectorHits={} bm25Hits={} rerank={} returned={}",
                trimmed, recall, effectiveFilter, vectorHits.size(), bm25Hits.size(), rerankApplied, top.size());
        return new HybridRetrievalResult(trimmed, recall, vectorHits.size(), bm25Hits.size(),
                effectiveFilter, rerankApplied, top);
    }

    private List<VectorHit> vectorSearch(String query, int topK, List<Long> documentIds) {
        try {
            EmbeddingModel embeddingModel = aiModelFactory.embeddingModel();
            float[] vector = embeddingModel.embed(query).content().vector();
            return pgVectorRepository.search(vector, topK, documentIds);
        } catch (Exception e) {
            log.warn("向量召回失败，降级为仅 BM25 召回: {}", e.getMessage());
            return List.of();
        }
    }

    private List<Bm25Hit> bm25Search(String query, int topK, List<Long> documentIds) {
        try {
            List<Map<String, Object>> rows = esChunkRepository.search(query, topK, documentIds);
            List<Bm25Hit> hits = new ArrayList<>(rows.size());
            for (Map<String, Object> row : rows) {
                Object chunkId = row.get("chunk_id");
                if (chunkId == null) {
                    continue;
                }
                double score = row.get("_score") instanceof Number number ? number.doubleValue() : 0.0;
                hits.add(new Bm25Hit(Long.parseLong(String.valueOf(chunkId)), score));
            }
            return hits;
        } catch (Exception e) {
            log.warn("BM25 召回失败，降级为仅向量召回: {}", e.getMessage());
            return List.of();
        }
    }

    private List<HybridHit> toHits(List<FusedCandidate> candidates,
                                   List<VectorHit> vectorHits,
                                   List<Bm25Hit> bm25Hits) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<Long> ids = candidates.stream().map(FusedCandidate::chunkId).toList();
        Map<Long, KbChunk> chunkMap = chunkMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(KbChunk::getId, Function.identity(), (a, b) -> a));
        Map<Long, VectorHit> vectorMap = vectorHits.stream()
                .collect(Collectors.toMap(VectorHit::chunkId, Function.identity(), (a, b) -> a));
        Map<Long, Double> bm25Map = bm25Hits.stream()
                .collect(Collectors.toMap(Bm25Hit::chunkId, Bm25Hit::score, (a, b) -> a));
        List<HybridHit> hits = new ArrayList<>(candidates.size());
        for (FusedCandidate candidate : candidates) {
            KbChunk chunk = chunkMap.get(candidate.chunkId());
            if (chunk == null) {
                continue;
            }
            VectorHit vectorHit = vectorMap.get(candidate.chunkId());
            hits.add(new HybridHit(
                    chunk.getId(), chunk.getDocumentId(), chunk.getChapter(), chunk.getClauseNo(),
                    chunk.getTitle(), chunk.getApplicableObject(), chunk.getContent(),
                    candidate.vectorRank(), candidate.bm25Rank(),
                    vectorHit == null ? 0.0 : vectorHit.score(),
                    bm25Map.getOrDefault(candidate.chunkId(), 0.0),
                    candidate.rrfScore(), null, hits.size() + 1));
        }
        return hits;
    }

    private List<HybridHit> reorderByRerank(List<HybridHit> hits, List<RerankClient.RerankResult> reranked) {
        List<HybridHit> ordered = new ArrayList<>(reranked.size());
        for (RerankClient.RerankResult result : reranked) {
            if (result.index() < 0 || result.index() >= hits.size()) {
                continue;
            }
            HybridHit hit = hits.get(result.index());
            ordered.add(new HybridHit(hit.chunkId(), hit.documentId(), hit.chapter(), hit.clauseNo(),
                    hit.title(), hit.applicableObject(), hit.content(), hit.vectorRank(), hit.bm25Rank(),
                    hit.vectorScore(), hit.bm25Score(), hit.rrfScore(), result.score(), ordered.size() + 1));
        }
        return ordered;
    }

    private String rerankText(HybridHit hit) {
        String text = ((hit.clauseNo() == null ? "" : hit.clauseNo()) + " "
                + (hit.title() == null ? "" : hit.title()) + "\n"
                + (hit.content() == null ? "" : hit.content())).trim();
        int max = Math.max(properties.getRerank().getMaxDocChars(), 100);
        return text.length() <= max ? text : text.substring(0, max);
    }

    private record Bm25Hit(long chunkId, double score) {
    }
}
