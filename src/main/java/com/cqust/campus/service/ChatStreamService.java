package com.cqust.campus.service;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.chat.QueryRewriter;
import com.cqust.campus.ai.config.PromptRegistry;
import com.cqust.campus.ai.guard.CitationCheck;
import com.cqust.campus.ai.guard.CitationValidator;
import com.cqust.campus.ai.guard.GuardDecision;
import com.cqust.campus.ai.guard.RelevanceGuard;
import com.cqust.campus.ai.intent.IntentClassifier;
import com.cqust.campus.ai.intent.IntentResult;
import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import com.cqust.campus.ai.slots.SlotExtractor;
import com.cqust.campus.ai.slots.SlotResult;
import com.cqust.campus.ai.tools.ToolExecutionResult;
import com.cqust.campus.ai.tools.ToolPlan;
import com.cqust.campus.ai.tools.ToolPlanner;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.ChatMessage;
import com.cqust.campus.domain.entity.ChatSession;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbDocumentMapper;
import com.cqust.campus.domain.entity.QaRetrievalLog;
import com.cqust.campus.mapper.QaRetrievalLogMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * SSE 流式对话（P2-02）：RAG 检索 → 组装上下文 → 流式生成 → 落库引用。
 * 事件：meta（检索统计）/ chunk（增量文本）/ done（消息ID与引用）/ error。
 */
@Service
public class ChatStreamService {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamService.class);
    private static final int HISTORY_LIMIT = 10;
    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final ChatSessionService sessionService;
    private final HybridRetrievalService hybridRetrievalService;
    private final QueryRewriter queryRewriter;
    private final IntentClassifier intentClassifier;
    private final SlotExtractor slotExtractor;
    private final ToolPlanner toolPlanner;
    private final RelevanceGuard relevanceGuard;
    private final CitationValidator citationValidator;
    private final ChatMemoryStore chatMemoryStore;
    private final AiModelFactory aiModelFactory;
    private final PromptRegistry promptRegistry;
    private final KbDocumentMapper documentMapper;
    private final QaRetrievalLogMapper qaRetrievalLogMapper;
    private final UnmatchedQuestionService unmatchedQuestionService;
    private final ApplyLinkService applyLinkService;
    private final ConversationFormFlowService formFlowService;
    private final ObjectMapper objectMapper;
    private final TaskExecutor taskExecutor;

    public ChatStreamService(ChatSessionService sessionService,
                             HybridRetrievalService hybridRetrievalService,
                             QueryRewriter queryRewriter,
                             IntentClassifier intentClassifier,
                             SlotExtractor slotExtractor,
                             ToolPlanner toolPlanner,
                             RelevanceGuard relevanceGuard,
                             CitationValidator citationValidator,
                             ChatMemoryStore chatMemoryStore,
                             AiModelFactory aiModelFactory,
                             PromptRegistry promptRegistry,
                             KbDocumentMapper documentMapper,
                             QaRetrievalLogMapper qaRetrievalLogMapper,
                             UnmatchedQuestionService unmatchedQuestionService,
                             ApplyLinkService applyLinkService,
                             ConversationFormFlowService formFlowService,
                             ObjectMapper objectMapper,
                             @Qualifier("applicationTaskExecutor") TaskExecutor taskExecutor) {
        this.sessionService = sessionService;
        this.hybridRetrievalService = hybridRetrievalService;
        this.queryRewriter = queryRewriter;
        this.intentClassifier = intentClassifier;
        this.slotExtractor = slotExtractor;
        this.toolPlanner = toolPlanner;
        this.relevanceGuard = relevanceGuard;
        this.citationValidator = citationValidator;
        this.chatMemoryStore = chatMemoryStore;
        this.aiModelFactory = aiModelFactory;
        this.promptRegistry = promptRegistry;
        this.documentMapper = documentMapper;
        this.qaRetrievalLogMapper = qaRetrievalLogMapper;
        this.unmatchedQuestionService = unmatchedQuestionService;
        this.applyLinkService = applyLinkService;
        this.formFlowService = formFlowService;
        this.objectMapper = objectMapper;
        this.taskExecutor = taskExecutor;
    }

    public SseEmitter stream(long userId, long sessionId, String question) {
        String trimmed = question == null ? "" : question.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "问题不能为空");
        }
        if (trimmed.length() > 500) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "问题过长（最多 500 字）");
        }
        ChatSession session = sessionService.requireOwned(userId, sessionId);
        ChatMessage userMessage = sessionService.appendUserMessage(session, trimmed);

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> closed.set(true));
        emitter.onError(error -> closed.set(true));

        taskExecutor.execute(() -> generate(emitter, closed, session, userMessage, trimmed));
        return emitter;
    }

    private void generate(SseEmitter emitter, AtomicBoolean closed, ChatSession session,
                          ChatMessage userMessage, String question) {
        long start = System.currentTimeMillis();
        MessageWindowChatMemory memory = MessageWindowChatMemory.builder()
                .id(session.getId())
                .chatMemoryStore(chatMemoryStore)
                .maxMessages(HISTORY_LIMIT * 2)
                .build();
        List<dev.langchain4j.data.message.ChatMessage> historyBefore = new ArrayList<>(memory.messages());
        String retrievalQuery = queryRewriter.rewrite(question, historyBefore);
        IntentResult intentResult = intentClassifier.classify(retrievalQuery);
        SlotResult slots = slotExtractor.extract(question, intentResult.intent());
        sessionService.attachAnalysis(userMessage.getId(), intentResult.intent(), toJson(slots));
        ToolPlan toolPlan = toolPlanner.plan(question, intentResult.intent(), toJson(slots),
                session.getUserId(), session.getId());
        memory.add(UserMessage.from(question));

        HybridRetrievalResult retrieval = null;
        try {
            retrieval = hybridRetrievalService.search(retrievalQuery, 5);
        } catch (Exception e) {
            log.warn("对话检索失败，降级为无引用回答: {}", e.getMessage());
        }
        List<HybridHit> hits = retrieval == null ? List.of() : retrieval.hits();
        String context = buildContext(hits);
        String referencesJson = buildReferences(hits);

        // 对话式办理：显式命中事项 → 槽位/表单字段抽取写入草稿；否则尝试把回答续填进最近的待补全草稿
        Map<String, Object> matchedLink = null;
        ConversationFormFlowService.FlowResult formFlow = null;
        try {
            matchedLink = resolveApplyLink(question, toolPlan);
            if (matchedLink != null) {
                formFlow = formFlowService.applyForItem(session.getUserId(), session.getId(),
                        matchedLink, slots, question);
                if (formFlow != null) {
                    matchedLink = formFlow.link();
                }
            } else {
                formFlow = formFlowService.continuePending(session.getUserId(), session.getId(), question);
                if (formFlow != null) {
                    matchedLink = formFlow.link();
                }
            }
        } catch (Exception e) {
            log.warn("申请跳转/表单草稿处理失败 sessionId={}: {}", session.getId(), e.getMessage());
        }
        GuardDecision guard = relevanceGuard.evaluate(
                intentResult.intent(), !toolPlan.isEmpty() || formFlow != null, retrieval, question);
        HybridRetrievalResult retrievalForInfo = retrieval;

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sessionId", session.getId());
        meta.put("userMessageId", userMessage.getId());
        meta.put("vectorHitCount", retrieval == null ? 0 : retrieval.vectorHitCount());
        meta.put("bm25HitCount", retrieval == null ? 0 : retrieval.bm25HitCount());
        meta.put("rerankApplied", retrieval != null && retrieval.rerankApplied());
        meta.put("rewrittenQuery", retrievalQuery);
        meta.put("intent", intentResult.intent());
        meta.put("intentConfidence", intentResult.confidence());
        meta.put("intentMethod", intentResult.method());
        meta.put("missingSlots", slots.missing());
        meta.put("tools", toolPlan.summaries());
        meta.put("refused", guard.refuse());
        meta.put("guard", guard.toDetails());
        send(emitter, closed, "meta", meta);

        if (matchedLink != null) {
            send(emitter, closed, "apply_link", matchedLink);
        }
        final Map<String, Object> applyLinkForInfo = matchedLink;
        final ConversationFormFlowService.FlowResult flowForInfo = formFlow;

        if (guard.refuse()) {
            saveRetrievalLog(session, question, retrievalQuery, intentResult.intent(),
                    retrieval, guard, null, (int) (System.currentTimeMillis() - start));
            refuseAndComplete(emitter, closed, session, memory, question,
                    buildRetrievalInfo(retrieval, question, retrievalQuery, toolPlan, guard, null, null), start);
            return;
        }
        if (matchProcessMissing(toolPlan)) {
            // 办理类问题没有匹配到任何在办事项：归入未命中分析（原因 3）
            unmatchedQuestionService.record(question, 3);
        }

        String systemContent = promptRegistry.render("chat.system", Map.of("knowledge", context));
        if (!toolPlan.isEmpty()) {
            systemContent += "\n【工具执行结果】\n" + toolPlan.contextText()
                    + "\n请结合工具结果给出可执行指引；若工具返回失败，用自然语言友好说明原因并给出替代方案（如联系辅导员）。"
                    + "\n若表单草稿已生成或产生待确认申请，请提示学生点击下方按钮进入申请表页面核对、补全并确认提交；不要声称已提交成功。";
        }
        if (flowForInfo != null) {
            systemContent += buildDraftPrompt(flowForInfo);
        }
        List<dev.langchain4j.data.message.ChatMessage> prompt = new ArrayList<>();
        prompt.add(SystemMessage.from(systemContent));
        prompt.addAll(memory.messages());

        StringBuilder answer = new StringBuilder();
        try {
            StreamingChatModel model = aiModelFactory.streamingChatModel();
            model.chat(prompt, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String partial) {
                    answer.append(partial);
                    send(emitter, closed, "chunk", Map.of("delta", partial));
                }

                @Override
                public void onCompleteResponse(ChatResponse response) {
                    int latency = (int) (System.currentTimeMillis() - start);
                    CitationCheck citationCheck = citationValidator.validate(answer.toString(), hits);
                    if (!citationCheck.invalid().isEmpty()) {
                        String correction = "\n\n（引用校验：文中 "
                                + citationCheck.invalid().stream()
                                .map(citation -> "[" + citation + "]")
                                .collect(Collectors.joining("、"))
                                + " 不在本次检索依据中，已作忽略处理。）";
                        answer.append(correction);
                        send(emitter, closed, "chunk", Map.of("delta", correction));
                    }
                    if (flowForInfo != null) {
                        String draftHint = buildDraftFallbackHint(flowForInfo, answer.toString());
                        if (draftHint != null) {
                            answer.append(draftHint);
                            send(emitter, closed, "chunk", Map.of("delta", draftHint));
                        }
                    } else if (!slots.missing().isEmpty()) {
                        String clarification = "\n\n为了给出更准确的办理指引，请补充："
                                + String.join("、", slots.missing()) + "。";
                        answer.append(clarification);
                        send(emitter, closed, "chunk", Map.of("delta", clarification));
                    }
                    String finalRetrievalInfo = buildRetrievalInfo(
                            retrievalForInfo, question, retrievalQuery, toolPlan, guard, citationCheck,
                            applyLinkForInfo);
                    memory.add(AiMessage.from(answer.toString()));
                    ChatMessage saved = sessionService.appendAssistantMessage(
                            session, answer.toString(), referencesJson, finalRetrievalInfo, latency);
                    saveRetrievalLog(session, question, retrievalQuery, intentResult.intent(),
                            retrievalForInfo, guard, saved.getId(), latency);
                    Map<String, Object> done = new LinkedHashMap<>();
                    done.put("sessionId", session.getId());
                    done.put("messageId", saved.getId());
                    done.put("latencyMs", latency);
                    done.put("references", referencesJson);
                    done.put("refused", false);
                    done.put("citationCheck", citationCheck);
                    send(emitter, closed, "done", done);
                    emitter.complete();
                    log.info("对话完成 sessionId={} latencyMs={} answerLen={} refs={} citationInvalid={}",
                            session.getId(), latency, answer.length(), hits.size(), citationCheck.invalid());
                }

                @Override
                public void onError(Throwable error) {
                    log.warn("流式生成失败 sessionId={}: {}", session.getId(), error.getMessage());
                    send(emitter, closed, "error", Map.of(
                            "message", "智能助手暂时不可用，请稍后重试或联系辅导员。"));
                    emitter.complete();
                }
            });
        } catch (Exception e) {
            log.warn("对话模型不可用 sessionId={}: {}", session.getId(), e.getMessage());
            send(emitter, closed, "error", Map.of(
                    "message", "对话模型未配置或不可用，请管理员在「Agent 配置」中检查模型服务与 API Key。"));
            emitter.complete();
        }
    }

    /**
     * 申请跳转匹配：优先按问题关键词直接命中事项；否则取工具 matchProcess 的首个匹配事项。
     */
    private Map<String, Object> resolveApplyLink(String question, ToolPlan toolPlan) {
        Map<String, Object> link = applyLinkService.match(question);
        if (link != null) {
            return link;
        }
        if (toolPlan == null || toolPlan.isEmpty()) {
            return null;
        }
        for (ToolExecutionResult result : toolPlan.results()) {
            if (!result.success() || !"matchProcess".equals(result.tool())) {
                continue;
            }
            try {
                JsonNode items = objectMapper.readTree(result.outputJson()).path("data").path("items");
                if (items.isArray() && !items.isEmpty()) {
                    JsonNode first = items.get(0);
                    Map<String, Object> derived = new LinkedHashMap<>();
                    derived.put("itemId", first.path("itemId").asLong());
                    derived.put("itemName", first.path("itemName").asText(""));
                    derived.put("itemCode", first.path("itemCode").asText(""));
                    derived.put("path", "/materials?itemId=" + first.path("itemId").asLong());
                    return derived;
                }
            } catch (Exception e) {
                log.warn("解析 matchProcess 结果失败: {}", e.getMessage());
            }
        }
        return null;
    }

    /**
     * 把申请表草稿状态注入提示词：缺项时按优先级最多追问 3 项；齐全时提示学生到表单页核对确认提交。
     */
    private String buildDraftPrompt(ConversationFormFlowService.FlowResult flow) {
        Map<String, Object> view = flow.draftView();
        String itemName = String.valueOf(view.get("itemName"));
        int fieldCount = toInt(view.get("fieldCount"));
        List<String> missing = stringList(view.get("missingFields"));
        StringBuilder builder = new StringBuilder("\n【申请表草稿状态（以此为准）】\n");
        builder.append("事项：").append(itemName).append("；已填 ").append(fieldCount).append(" 项。");
        if (!flow.newFields().isEmpty()) {
            builder.append("本轮已从学生回答中提取并写入草稿：")
                    .append(String.join("、", flow.newFields())).append("。");
        }
        if (!missing.isEmpty()) {
            List<String> ask = missing.stream().limit(3).toList();
            builder.append("仍缺必填项：").append(String.join("、", missing)).append("。");
            builder.append("\n请先用一句话说明已记录哪些信息，再用自然语言请学生补充：")
                    .append(String.join("、", ask))
                    .append("（按顺序逐项询问，一次最多 3 项，不要重复追问学生已经提供过的信息；")
                    .append("无需用编号罗列字段清单，系统会在消息底部高亮显示待补充项）。")
                    .append("不要编造学生未提供的内容，不要声称已经提交。");
        } else {
            builder.append("\n所有必填信息已齐全。请提示学生点击下方按钮进入申请表页面，核对信息与材料并确认提交；不要声称已经提交。");
        }
        return builder.toString();
    }

    /**
     * 确定性兜底：缺项时由 apply_link.formDraft.missingFields 在前端消息底部高亮展示待补充项，正文不再追加编号清单；
     * 齐全时若模型未提示确认提交，追加一段可读提示。
     */
    private String buildDraftFallbackHint(ConversationFormFlowService.FlowResult flow, String answer) {
        Map<String, Object> view = flow.draftView();
        List<String> missing = stringList(view.get("missingFields"));
        if (!missing.isEmpty()) {
            return null;
        }
        String text = answer == null ? "" : answer;
        boolean told = text.contains("提交") || text.contains("确认") || text.contains("核对") || text.contains("点击");
        if (told) {
            return null;
        }
        return "\n\n「" + view.get("itemName")
                + "」申请表草稿已填写齐全，请点击下方按钮进入申请表页面，核对信息与材料后确认提交。";
    }

    private int toInt(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> raw)) {
            return List.of();
        }
        return raw.stream().filter(item -> item != null && !String.valueOf(item).isBlank())
                .map(String::valueOf).toList();
    }

    private String buildContext(List<HybridHit> hits) {
        if (hits.isEmpty()) {
            return "（本次未检索到相关条款）";
        }
        StringBuilder builder = new StringBuilder();
        int index = 1;
        for (HybridHit hit : hits) {
            builder.append(index++).append(". ")
                    .append(hit.clauseNo() == null ? "前言" : hit.clauseNo());
            if (hit.title() != null && !hit.title().isBlank()) {
                builder.append(' ').append(hit.title());
            }
            builder.append("：").append(hit.content() == null ? "" : hit.content()).append('\n');
        }
        return builder.toString();
    }

    private String buildReferences(List<HybridHit> hits) {
        if (hits.isEmpty()) {
            return null;
        }
        Set<Long> documentIds = new LinkedHashSet<>();
        for (HybridHit hit : hits) {
            documentIds.add(hit.documentId());
        }
        Map<Long, String> titles = new HashMap<>();
        try {
            for (KbDocument document : documentMapper.selectBatchIds(documentIds)) {
                titles.put(document.getId(), document.getTitle());
            }
        } catch (Exception e) {
            log.warn("引用文档标题查询失败: {}", e.getMessage());
        }
        List<Map<String, Object>> references = new ArrayList<>(hits.size());
        for (HybridHit hit : hits) {
            Map<String, Object> reference = new LinkedHashMap<>();
            reference.put("chunkId", hit.chunkId());
            reference.put("documentId", hit.documentId());
            reference.put("docTitle", titles.get(hit.documentId()));
            reference.put("clauseNo", hit.clauseNo());
            reference.put("title", hit.title());
            references.add(reference);
        }
        try {
            return objectMapper.writeValueAsString(references);
        } catch (Exception e) {
            return null;
        }
    }

    private String buildRetrievalInfo(HybridRetrievalResult retrieval, String originalQuery,
                                      String rewrittenQuery, ToolPlan toolPlan,
                                      GuardDecision guard, CitationCheck citationCheck,
                                      Map<String, Object> applyLink) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("originalQuery", originalQuery);
        info.put("rewrittenQuery", rewrittenQuery);
        if (retrieval != null) {
            info.put("vectorHitCount", retrieval.vectorHitCount());
            info.put("bm25HitCount", retrieval.bm25HitCount());
            info.put("rerankApplied", retrieval.rerankApplied());
            info.put("recallSize", retrieval.recallSize());
        }
        if (toolPlan != null && !toolPlan.isEmpty()) {
            info.put("tools", toolPlan.summaries());
        }
        if (guard != null) {
            info.put("guard", guard.toDetails());
        }
        if (citationCheck != null) {
            info.put("citationCheck", Map.of(
                    "valid", citationCheck.valid(),
                    "invalid", citationCheck.invalid()));
        }
        if (applyLink != null) {
            info.put("applyLink", applyLink);
        }
        try {
            return objectMapper.writeValueAsString(info);
        } catch (Exception e) {
            return null;
        }
    }

    private void refuseAndComplete(SseEmitter emitter, AtomicBoolean closed, ChatSession session,
                                   MessageWindowChatMemory memory, String question,
                                   String retrievalInfo, long start) {
        int latency = (int) (System.currentTimeMillis() - start);
        String refusal = promptRegistry.effectiveText("chat.refusal").strip();
        memory.add(AiMessage.from(refusal));
        ChatMessage saved = sessionService.appendAssistantMessage(
                session, refusal, null, retrievalInfo, latency);
        send(emitter, closed, "chunk", Map.of("delta", refusal));
        Map<String, Object> done = new LinkedHashMap<>();
        done.put("sessionId", session.getId());
        done.put("messageId", saved.getId());
        done.put("latencyMs", latency);
        done.put("references", null);
        done.put("refused", true);
        send(emitter, closed, "done", done);
        emitter.complete();
        log.info("低相关拒答 sessionId={} question={}", session.getId(), question);
    }

    /**
     * 写问答检索日志（qa_retrieval_log）：正常=1、低置信=2（拒答但有召回）、未命中=3。
     * 失败不影响对话主流程。
     */
    private void saveRetrievalLog(ChatSession session, String question, String rewritten,
                                  String intent, HybridRetrievalResult retrieval,
                                  GuardDecision guard, Long messageId, int latencyMs) {
        try {
            List<HybridHit> hits = retrieval == null ? List.of() : retrieval.hits();
            QaRetrievalLog row = new QaRetrievalLog();
            row.setSessionId(session.getId());
            row.setMessageId(messageId);
            row.setUserId(session.getUserId());
            row.setQuestion(trimTo(question, 1000));
            row.setRewrittenQuestion(trimTo(rewritten, 1000));
            row.setIntent(intent);
            row.setTopChunks(topChunksJson(hits));
            row.setTopScore(topScore(hits));
            row.setAnswerStatus(guard.refuse() ? (hits.isEmpty() ? 3 : 2) : 1);
            row.setLatencyMs(latencyMs);
            qaRetrievalLogMapper.insert(row);
            if (guard.refuse()) {
                // 拒答即未命中：无召回记原因 1，低置信召回记原因 2
                unmatchedQuestionService.record(question, hits.isEmpty() ? 1 : 2);
            }
        } catch (Exception e) {
            log.warn("检索日志落库失败 sessionId={}: {}", session.getId(), e.getMessage());
        }
    }

    private boolean matchProcessMissing(ToolPlan toolPlan) {        return toolPlan.results().stream().anyMatch(result ->
                "matchProcess".equals(result.tool()) && !result.success()
                        && "NOT_FOUND".equals(result.code()));
    }

    private String topChunksJson(List<HybridHit> hits) {        List<Map<String, Object>> rows = new ArrayList<>();
        for (HybridHit hit : hits) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("chunkId", hit.chunkId());
            row.put("rank", hit.rank());
            row.put("vectorRank", hit.vectorRank());
            row.put("bm25Rank", hit.bm25Rank());
            row.put("rrfScore", hit.rrfScore());
            row.put("rerankScore", hit.rerankScore());
            rows.add(row);
        }
        return toJson(rows);
    }

    private BigDecimal topScore(List<HybridHit> hits) {
        if (hits.isEmpty()) {
            return null;
        }
        HybridHit first = hits.get(0);
        double score = first.rerankScore() != null ? first.rerankScore() : first.rrfScore();
        return BigDecimal.valueOf(score).setScale(4, RoundingMode.HALF_UP);
    }

    private String trimTo(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private void send(SseEmitter emitter, AtomicBoolean closed, String event, Object data) {
        if (closed.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name(event).data(objectMapper.writeValueAsString(data)));
        } catch (Exception e) {
            closed.set(true);
            log.debug("SSE 发送失败（客户端可能已断开）: {}", e.getMessage());
        }
    }
}
