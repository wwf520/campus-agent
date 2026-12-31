package com.cqust.campus.ai.guard;

import com.cqust.campus.ai.retrieval.HybridHit;
import com.cqust.campus.ai.retrieval.HybridRetrievalResult;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 三层幻觉抑制之第一层：检索相关性闸门（P2-08）。
 * 政策问答/闲聊且未触发工具时，top1 相关性低于阈值即拒答，让模型没有机会编造；
 * 工具办理类意图不适用（它们依赖业务数据而非条款召回），问候语不做拒答。
 */
@Component
public class RelevanceGuard {

    private static final Set<String> GUARDED_INTENTS = Set.of("POLICY_QA", "OTHER");
    private static final Pattern GREETING = Pattern.compile("^(你好|您好|谢谢|在吗|你是谁|再见)");

    private final GuardProperties properties;

    public RelevanceGuard(GuardProperties properties) {
        this.properties = properties;
    }

    public GuardDecision evaluate(String intent, boolean hasToolResults,
                                  HybridRetrievalResult retrieval, String question) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("intent", intent);
        if (!properties.isEnabled()) {
            return GuardDecision.allow("disabled", details);
        }
        if (!GUARDED_INTENTS.contains(intent)) {
            return GuardDecision.allow("intent_not_guarded", details);
        }
        if (question != null && GREETING.matcher(question.trim()).find()) {
            return GuardDecision.allow("greeting", details);
        }
        if (hasToolResults) {
            return GuardDecision.allow("tools_used", details);
        }
        if (retrieval == null || retrieval.hits().isEmpty()) {
            details.put("hitCount", 0);
            return GuardDecision.refuse("empty_retrieval", details);
        }
        HybridHit top = retrieval.hits().get(0);
        double rerank = top.rerankScore() == null ? -1 : top.rerankScore();
        details.put("hitCount", retrieval.hits().size());
        details.put("topRerankScore", rerank);
        details.put("topVectorScore", top.vectorScore());
        details.put("topBm25Score", top.bm25Score());
        boolean relevant = rerank >= 0
                ? rerank >= properties.getMinRerankScore()
                : top.vectorScore() >= properties.getMinVectorScore()
                || top.bm25Score() >= properties.getMinBm25Score();
        details.put("thresholds", Map.of(
                "minRerankScore", properties.getMinRerankScore(),
                "minVectorScore", properties.getMinVectorScore(),
                "minBm25Score", properties.getMinBm25Score()));
        return relevant
                ? GuardDecision.allow("relevant", details)
                : GuardDecision.refuse("low_relevance", details);
    }
}
