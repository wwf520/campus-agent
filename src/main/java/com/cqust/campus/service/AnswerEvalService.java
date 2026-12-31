package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.kb.EsChunkRepository;
import com.cqust.campus.ai.kb.PgVectorRepository;
import com.cqust.campus.ai.kb.VectorHit;
import com.cqust.campus.ai.retrieval.FusedCandidate;
import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.ai.retrieval.RrfFuser;
import com.cqust.campus.ai.tools.ToolContextHolder;
import com.cqust.campus.ai.tools.ToolExecutionResult;
import com.cqust.campus.ai.tools.ToolGateway;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.EvalCase;
import com.cqust.campus.domain.entity.EvalResult;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.mapper.EvalCaseMapper;
import com.cqust.campus.mapper.EvalResultMapper;
import com.cqust.campus.mapper.KbChunkMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P5-02/P5-03 四组对照生成评测（异步任务）：
 * LLM_ONLY（纯大模型）/ RAG_VECTOR（仅向量检索）/ RAG_HYBRID（混合 RRF）/ RAG_HYBRID_TOOLS（混合+重排+工具）。
 * 指标：检索命中、引用正确（[第X条] 落在期望条款）、非拒答、平均耗时，逐用例写 eval_result。
 */
@Service
public class AnswerEvalService {

    private static final Logger log = LoggerFactory.getLogger(AnswerEvalService.class);
    private static final DateTimeFormatter BATCH_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Pattern CITATION = Pattern.compile("\\[(第[一二三四五六七八九十百]+条)\\]");
    private static final List<String> SCHEMES = List.of(
            "LLM_ONLY", "RAG_VECTOR", "RAG_HYBRID", "RAG_HYBRID_TOOLS");
    private static final String SYSTEM_PROMPT = """
            你是“智办校园”的学生事务智能助手。
            回答规则：
            1. 优先依据下方【知识库检索结果】作答，并在相关句末用 [条款号] 标注引用，例如 [第三条]；
            2. 检索结果不足或与问题无关时，明确说明“知识库暂无明确规定”，并建议联系辅导员或学生资助中心，禁止编造；
            3. 使用简洁、分点、可执行的中文回答。
            【知识库检索结果】
            %s
            """;

    private final EvalCaseMapper evalCaseMapper;
    private final EvalResultMapper evalResultMapper;
    private final KbChunkMapper chunkMapper;
    private final AiModelFactory aiModelFactory;
    private final PgVectorRepository pgVectorRepository;
    private final EsChunkRepository esChunkRepository;
    private final HybridRetrievalService hybridRetrievalService;
    private final ToolGateway toolGateway;
    private final RetrievalProperties retrievalProperties;
    private final ObjectMapper objectMapper;
    private final TaskExecutor taskExecutor;

    public AnswerEvalService(EvalCaseMapper evalCaseMapper,
                             EvalResultMapper evalResultMapper,
                             KbChunkMapper chunkMapper,
                             AiModelFactory aiModelFactory,
                             PgVectorRepository pgVectorRepository,
                             EsChunkRepository esChunkRepository,
                             HybridRetrievalService hybridRetrievalService,
                             ToolGateway toolGateway,
                             RetrievalProperties retrievalProperties,
                             ObjectMapper objectMapper,
                             @Qualifier("applicationTaskExecutor") TaskExecutor taskExecutor) {
        this.evalCaseMapper = evalCaseMapper;
        this.evalResultMapper = evalResultMapper;
        this.chunkMapper = chunkMapper;
        this.aiModelFactory = aiModelFactory;
        this.pgVectorRepository = pgVectorRepository;
        this.esChunkRepository = esChunkRepository;
        this.hybridRetrievalService = hybridRetrievalService;
        this.toolGateway = toolGateway;
        this.retrievalProperties = retrievalProperties;
        this.objectMapper = objectMapper;
        this.taskExecutor = taskExecutor;
    }

    /**
     * 启动异步评测任务，立即返回批次号；结果写入 eval_result 并生成 JSON 报告。
     */
    public Map<String, Object> start(int requestedCases) {
        int cases = Math.min(Math.max(requestedCases, 1), 30);
        List<EvalCase> candidates = evalCaseMapper.selectList(new QueryWrapper<EvalCase>()
                .eq("status", 1)
                .isNotNull("expected_chunks")
                .ne("expected_chunks", "")
                .orderByAsc("id")
                .last("limit " + cases));
        if (candidates.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "没有带依据条款的评测用例，请先导入用例集");
        }
        String batchNo = "P5-02-" + LocalDateTime.now().format(BATCH_FORMAT);
        taskExecutor.execute(() -> run(batchNo, candidates));
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("batchNo", batchNo);
        view.put("caseCount", candidates.size());
        view.put("schemes", SCHEMES);
        view.put("status", "RUNNING");
        view.put("message", "评测已在后台启动，预计 3~8 分钟；完成后刷新批次列表查看");
        return view;
    }

    void run(String batchNo, List<EvalCase> cases) {
        long started = System.currentTimeMillis();
        log.info("生成对照评测开始 batchNo={} cases={}", batchNo, cases.size());
        try {
            ChatModel model = aiModelFactory.chatModel();
            List<Map<String, Object>> reportRows = new ArrayList<>();
            for (EvalCase evalCase : cases) {
                Map<String, Object> row = evaluateCase(batchNo, model, evalCase);
                reportRows.add(row);
            }
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("batchNo", batchNo);
            report.put("caseCount", cases.size());
            report.put("generatedAt", LocalDateTime.now().withNano(0).toString());
            report.put("elapsedMs", System.currentTimeMillis() - started);
            report.put("cases", reportRows);
            Path target = Path.of("docs", "eval", "P5-02_answer_comparison_" + batchNo + ".json");
            Files.createDirectories(target.getParent());
            Files.writeString(target, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
            log.info("生成对照评测完成 batchNo={} elapsed={}ms report={}",
                    batchNo, System.currentTimeMillis() - started, target);
        } catch (Exception e) {
            log.error("生成对照评测失败 batchNo={}", batchNo, e);
        }
    }

    private Map<String, Object> evaluateCase(String batchNo, ChatModel model, EvalCase evalCase) {
        String question = evalCase.getQuestion();
        Set<Long> expectedChunks = parseExpectedChunkIds(evalCase.getExpectedChunks());
        Set<String> expectedClauses = parseExpectedClauses(evalCase.getExpectedChunks());

        Map<Long, KbChunk> chunkCache = new LinkedHashMap<>();
        Map<String, List<Long>> schemeChunks = new LinkedHashMap<>();
        Map<String, String> schemeErrors = new LinkedHashMap<>();

        List<Long> vectorIds = retrieveVector(question, schemeErrors);
        schemeChunks.put("RAG_VECTOR", vectorIds);
        List<Long> hybridIds = retrieveHybrid(question, schemeErrors);
        schemeChunks.put("RAG_HYBRID", hybridIds);
        List<Long> toolsIds = retrieveHybridRerank(question, schemeErrors);
        schemeChunks.put("RAG_HYBRID_TOOLS", toolsIds);
        String toolContext = runMatchTool(question);
        collectChunks(chunkCache, vectorIds, hybridIds, toolsIds);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("caseId", evalCase.getId());
        row.put("question", question);
        Map<String, Object> schemes = new LinkedHashMap<>();
        for (String scheme : SCHEMES) {
            List<Long> hits = schemeChunks.getOrDefault(scheme, List.of());
            String context = switch (scheme) {
                case "LLM_ONLY" -> "（无检索结果，请仅凭通用知识谨慎回答并说明依据可能不完整）";
                case "RAG_HYBRID_TOOLS" -> buildContext(hits, chunkCache) + "\n【工具结果】\n" + toolContext;
                default -> buildContext(hits, chunkCache);
            };
            long start = System.currentTimeMillis();
            String answer;
            try {
                answer = model.chat(SYSTEM_PROMPT.formatted(context) + "\n【问题】" + question);
            } catch (Exception e) {
                schemeErrors.put(scheme, e.getMessage());
                answer = null;
            }
            int latency = (int) (System.currentTimeMillis() - start);

            boolean retrievalHit = !scheme.equals("LLM_ONLY") && containsAny(hits, expectedChunks);
            boolean citationCorrect = answer != null && citationMatched(answer, expectedClauses);
            boolean nonRefusal = answer != null && !answer.isBlank() && !answer.contains("暂无明确规定");

            EvalResult result = new EvalResult();
            result.setCaseId(evalCase.getId());
            result.setScheme(scheme);
            result.setBatchNo(batchNo);
            result.setRetrievalHit(scheme.equals("LLM_ONLY") ? null : (retrievalHit ? 1 : 0));
            result.setCitationCorrect(citationCorrect ? 1 : 0);
            result.setAnswerCorrect(nonRefusal ? 1 : 0);
            result.setLatencyMs(latency);
            evalResultMapper.insert(result);

            Map<String, Object> schemeView = new LinkedHashMap<>();
            schemeView.put("retrievalHit", scheme.equals("LLM_ONLY") ? null : retrievalHit);
            schemeView.put("citationCorrect", citationCorrect);
            schemeView.put("nonRefusal", nonRefusal);
            schemeView.put("latencyMs", latency);
            schemeView.put("answerSnippet", answer == null ? null
                    : answer.length() > 300 ? answer.substring(0, 300) : answer);
            if (schemeErrors.containsKey(scheme)) {
                schemeView.put("error", schemeErrors.get(scheme));
            }
            schemes.put(scheme, schemeView);
        }
        row.put("schemes", schemes);
        return row;
    }

    private List<Long> retrieveVector(String question, Map<String, String> errors) {
        try {
            EmbeddingModel embeddingModel = aiModelFactory.embeddingModel();
            float[] vector = embeddingModel.embed(question).content().vector();
            return pgVectorRepository.search(vector, 5, null).stream().map(VectorHit::chunkId).toList();
        } catch (Exception e) {
            errors.put("RAG_VECTOR", e.getMessage());
            return List.of();
        }
    }

    private List<Long> retrieveHybrid(String question, Map<String, String> errors) {
        try {
            List<Long> vectorIds = retrieveVector(question, errors);
            List<Long> bm25Ids = toChunkIds(esChunkRepository.search(question, 5, null));
            return RrfFuser.fuse(vectorIds, bm25Ids, retrievalProperties.getRrfK()).stream()
                    .limit(5)
                    .map(FusedCandidate::chunkId)
                    .toList();
        } catch (Exception e) {
            errors.put("RAG_HYBRID", e.getMessage());
            return List.of();
        }
    }

    private List<Long> toChunkIds(List<Map<String, Object>> rows) {
        List<Long> ids = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Object chunkId = row.get("chunkId");
            if (chunkId == null) {
                chunkId = row.get("chunk_id");
            }
            if (chunkId instanceof Number number) {
                ids.add(number.longValue());
            }
        }
        return ids;
    }

    private List<Long> retrieveHybridRerank(String question, Map<String, String> errors) {
        try {
            HybridRetrievalResult result = hybridRetrievalService.search(question, 5);
            return result.hits().stream().map(HybridHit::chunkId).toList();
        } catch (Exception e) {
            errors.put("RAG_HYBRID_TOOLS", e.getMessage());
            return List.of();
        }
    }

    private String runMatchTool(String question) {
        try {
            ToolContextHolder.set(1L);
            ToolExecutionResult result = toolGateway.execute("matchProcess",
                    objectMapper.writeValueAsString(Map.of("query", question)));
            return result.message() + "；" + result.outputJson();
        } catch (Exception e) {
            return "工具调用失败：" + e.getMessage();
        } finally {
            ToolContextHolder.clear();
        }
    }

    private void collectChunks(Map<Long, KbChunk> cache, List<Long>... idLists) {
        for (List<Long> ids : idLists) {
            for (Long id : ids) {
                if (!cache.containsKey(id)) {
                    KbChunk chunk = chunkMapper.selectById(id);
                    if (chunk != null) {
                        cache.put(id, chunk);
                    }
                }
            }
        }
    }

    private String buildContext(List<Long> ids, Map<Long, KbChunk> cache) {
        if (ids.isEmpty()) {
            return "（本轮未检索到相关条款）";
        }
        StringBuilder builder = new StringBuilder();
        for (Long id : ids) {
            KbChunk chunk = cache.get(id);
            if (chunk == null) {
                continue;
            }
            builder.append('[').append(chunk.getClauseNo() == null ? "条款" : chunk.getClauseNo()).append("] ")
                    .append(chunk.getContent()).append('\n');
        }
        return builder.toString();
    }

    private boolean containsAny(List<Long> hits, Set<Long> expected) {
        for (Long hit : hits) {
            if (expected.contains(hit)) {
                return true;
            }
        }
        return false;
    }

    private boolean citationMatched(String answer, Set<String> expectedClauses) {
        if (expectedClauses.isEmpty()) {
            return false;
        }
        Matcher matcher = CITATION.matcher(answer);
        while (matcher.find()) {
            if (expectedClauses.contains(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    private Set<Long> parseExpectedChunkIds(String expectedChunks) {
        Set<Long> ids = new HashSet<>();
        try {
            JsonNode node = objectMapper.readTree(expectedChunks);
            for (JsonNode item : node) {
                JsonNode chunkId = item.get("chunkId");
                if (chunkId != null && chunkId.isNumber()) {
                    ids.add(chunkId.asLong());
                }
            }
        } catch (Exception e) {
            log.debug("expected_chunks 解析失败: {}", e.getMessage());
        }
        return ids;
    }

    private Set<String> parseExpectedClauses(String expectedChunks) {
        Set<String> clauses = new HashSet<>();
        try {
            JsonNode node = objectMapper.readTree(expectedChunks);
            for (JsonNode item : node) {
                JsonNode clauseNo = item.get("clauseNo");
                if (clauseNo != null && !clauseNo.isNull()) {
                    clauses.add(clauseNo.asText());
                }
            }
        } catch (Exception e) {
            log.debug("expected_chunks 解析失败: {}", e.getMessage());
        }
        return clauses;
    }
}
