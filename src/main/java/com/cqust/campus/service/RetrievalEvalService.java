package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.ai.kb.VectorHit;
import com.cqust.campus.ai.retrieval.EvalCaseDetail;
import com.cqust.campus.ai.retrieval.EvalSchemeResult;
import com.cqust.campus.ai.retrieval.FusedCandidate;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RetrievalEvalReport;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.ai.retrieval.RrfFuser;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.EvalCase;
import com.cqust.campus.domain.entity.EvalResult;
import com.cqust.campus.mapper.EvalCaseMapper;
import com.cqust.campus.mapper.EvalResultMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * P1-11 检索基线评测：对启用用例依次跑 VECTOR_ONLY / BM25_ONLY / HYBRID_RRF / HYBRID_RERANK，
 * 计算 Recall@1/3/K 与 MRR，并把逐用例命中写入 eval_result（batch_no 可追溯复现）。
 */
@Service
public class RetrievalEvalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalEvalService.class);
    private static final List<String> SCHEMES = List.of(
            "VECTOR_ONLY", "BM25_ONLY", "HYBRID_RRF", "HYBRID_RERANK");
    private static final DateTimeFormatter BATCH_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final EvalCaseMapper evalCaseMapper;
    private final EvalResultMapper evalResultMapper;
    private final AiModelFactory aiModelFactory;
    private final PgVectorRepository pgVectorRepository;
    private final EsChunkRepository esChunkRepository;
    private final MetadataFilterResolver metadataFilterResolver;
    private final HybridRetrievalService hybridRetrievalService;
    private final RetrievalProperties properties;
    private final ObjectMapper objectMapper;

    public RetrievalEvalService(EvalCaseMapper evalCaseMapper,
                                EvalResultMapper evalResultMapper,
                                AiModelFactory aiModelFactory,
                                PgVectorRepository pgVectorRepository,
                                EsChunkRepository esChunkRepository,
                                MetadataFilterResolver metadataFilterResolver,
                                HybridRetrievalService hybridRetrievalService,
                                RetrievalProperties properties,
                                ObjectMapper objectMapper) {
        this.evalCaseMapper = evalCaseMapper;
        this.evalResultMapper = evalResultMapper;
        this.aiModelFactory = aiModelFactory;
        this.pgVectorRepository = pgVectorRepository;
        this.esChunkRepository = esChunkRepository;
        this.metadataFilterResolver = metadataFilterResolver;
        this.hybridRetrievalService = hybridRetrievalService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public RetrievalEvalReport run(Integer requestedK) {
        int k = requestedK == null
                ? Math.max(properties.getDefaultTopK(), 1)
                : Math.min(Math.max(requestedK, 1), 20);
        List<EvalCase> evalCases = evalCaseMapper.selectList(
                new QueryWrapper<EvalCase>().eq("status", 1).orderByAsc("id"));
        if (evalCases.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "评测用例为空，请先导入 eval_case 种子数据");
        }
        List<Long> allowedDocumentIds = metadataFilterResolver.resolveDocumentIds(RetrievalFilter.EMPTY);
        if (allowedDocumentIds != null && allowedDocumentIds.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "知识库没有已生效文档，无法评测");
        }
        String batchNo = "P1-11-" + LocalDateTime.now().format(BATCH_FORMAT);
        List<Accumulator> accumulators = new ArrayList<>();
        for (String scheme : SCHEMES) {
            accumulators.add(new Accumulator(scheme));
        }
        List<EvalCaseDetail> details = new ArrayList<>();
        int caseCount = 0;

        for (EvalCase evalCase : evalCases) {
            Set<Long> expected = parseExpectedChunkIds(evalCase.getExpectedChunks());
            if (expected.isEmpty()) {
                log.warn("评测用例缺少 expected_chunks，跳过 caseId={}", evalCase.getId());
                continue;
            }
            caseCount++;
            String question = evalCase.getQuestion();
            EmbeddingModel embeddingModel = aiModelFactory.embeddingModel();

            long start = System.nanoTime();
            float[] queryVector = embeddingModel.embed(question).content().vector();
            List<VectorHit> vectorHits = pgVectorRepository.search(
                    queryVector, properties.getRecallSize(), allowedDocumentIds);
            int vectorLatency = elapsedMs(start);
            List<Long> vectorIds = vectorHits.stream().map(VectorHit::chunkId).toList();

            start = System.nanoTime();
            List<Long> bm25Ids = toChunkIds(esChunkRepository.search(
                    question, properties.getRecallSize(), allowedDocumentIds));
            int bm25Latency = elapsedMs(start);

            start = System.nanoTime();
            List<Long> rrfIds = RrfFuser.fuse(vectorIds, bm25Ids, properties.getRrfK()).stream()
                    .limit(k)
                    .map(FusedCandidate::chunkId)
                    .toList();
            int rrfLatency = elapsedMs(start);

            start = System.nanoTime();
            HybridRetrievalResult hybridResult = hybridRetrievalService.search(question, k);
            int rerankLatency = elapsedMs(start);
            List<Long> rerankIds = hybridResult.hits().stream().map(hit -> hit.chunkId()).toList();

            Map<String, Integer> ranks = new LinkedHashMap<>();
            ranks.put(SCHEMES.get(0), firstRelevantRank(vectorIds, expected, k));
            ranks.put(SCHEMES.get(1), firstRelevantRank(bm25Ids, expected, k));
            ranks.put(SCHEMES.get(2), firstRelevantRank(rrfIds, expected, k));
            ranks.put(SCHEMES.get(3), firstRelevantRank(rerankIds, expected, k));
            int[] latencies = {vectorLatency, bm25Latency, rrfLatency, rerankLatency};

            for (int i = 0; i < SCHEMES.size(); i++) {
                String scheme = SCHEMES.get(i);
                Integer rank = ranks.get(scheme);
                accumulators.get(i).add(rank, latencies[i], k);
                EvalResult result = new EvalResult();
                result.setCaseId(evalCase.getId());
                result.setScheme(scheme);
                result.setBatchNo(batchNo);
                result.setRetrievalHit(rank != null && rank <= k ? 1 : 0);
                result.setLatencyMs(latencies[i]);
                evalResultMapper.insert(result);
            }
            details.add(new EvalCaseDetail(evalCase.getId(), question, expected, ranks));
        }
        if (caseCount == 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "评测用例均缺少 expected_chunks，无法评测");
        }
        List<EvalSchemeResult> strategies = accumulators.stream().map(Accumulator::toResult).toList();
        log.info("检索评测完成 batchNo={} cases={} k={} strategies={}", batchNo, caseCount, k, strategies);
        return new RetrievalEvalReport(batchNo, caseCount, k,
                LocalDateTime.now().withNano(0).toString(), strategies, details);
    }

    private Set<Long> parseExpectedChunkIds(String expectedChunks) {
        if (expectedChunks == null || expectedChunks.isBlank()) {
            return Set.of();
        }
        try {
            JsonNode node = objectMapper.readTree(expectedChunks);
            Set<Long> ids = new HashSet<>();
            for (JsonNode item : node) {
                JsonNode chunkId = item.get("chunkId");
                if (chunkId != null && chunkId.isNumber()) {
                    ids.add(chunkId.asLong());
                }
            }
            return ids;
        } catch (Exception e) {
            log.warn("expected_chunks 解析失败: {}", expectedChunks);
            return Set.of();
        }
    }

    private List<Long> toChunkIds(List<Map<String, Object>> rows) {
        List<Long> ids = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Object chunkId = row.get("chunk_id");
            if (chunkId != null) {
                ids.add(Long.parseLong(String.valueOf(chunkId)));
            }
        }
        return ids;
    }

    private Integer firstRelevantRank(List<Long> ids, Set<Long> expected, int limit) {
        int effective = Math.min(ids.size(), limit);
        for (int i = 0; i < effective; i++) {
            if (expected.contains(ids.get(i))) {
                return i + 1;
            }
        }
        return null;
    }

    private int elapsedMs(long startNanos) {
        return (int) Math.max((System.nanoTime() - startNanos) / 1_000_000L, 0);
    }

    private static final class Accumulator {
        private final String scheme;
        private int total;
        private int hitAt1;
        private int hitAt3;
        private int hitAtK;
        private double reciprocalRankSum;
        private long latencySum;

        private Accumulator(String scheme) {
            this.scheme = scheme;
        }

        private void add(Integer rank, int latencyMs, int k) {
            total++;
            latencySum += latencyMs;
            if (rank == null) {
                return;
            }
            reciprocalRankSum += 1.0 / rank;
            if (rank <= 1) {
                hitAt1++;
            }
            if (rank <= 3) {
                hitAt3++;
            }
            if (rank <= k) {
                hitAtK++;
            }
        }

        private EvalSchemeResult toResult() {
            int safeTotal = Math.max(total, 1);
            return new EvalSchemeResult(scheme,
                    hitAt1 / (double) safeTotal,
                    hitAt3 / (double) safeTotal,
                    hitAtK / (double) safeTotal,
                    reciprocalRankSum / safeTotal,
                    latencySum / (double) safeTotal);
        }
    }
}
