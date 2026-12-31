package com.cqust.campus.ai.intent;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import dev.langchain4j.model.chat.ChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * P2-05 意图识别：规则优先 + 小样本 LLM 分类兜底（5 类）。
 * 规则覆盖高频句式，未命中时用 5 例 few-shot 让模型分类，失败降级 OTHER。
 */
@Component
public class IntentClassifier {

    private static final Logger log = LoggerFactory.getLogger(IntentClassifier.class);

    private static final List<String> CODES = List.of(
            "PROGRESS_QUERY", "MATERIAL_PREP", "PROCESS_APPLY", "POLICY_QA", "OTHER");

    private record Rule(String intent, Pattern pattern) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("PROGRESS_QUERY", Pattern.compile(
                    "进度|到哪(一)?步|审批到|审核到|通过了|出结果|结果出来|状态(查询|怎么样)")),
            new Rule("MATERIAL_PREP", Pattern.compile(
                    "材料|清单|表格|盖章|证明|证件|带什么|准备什么")),
            new Rule("PROCESS_APPLY", Pattern.compile(
                    "怎么申请|如何申请|怎么办理|如何办理|办理流程|申请流程|提交申请|在哪(里)?办|办理入口|想办")),
            new Rule("POLICY_QA", Pattern.compile(
                    "条件|标准|金额|多少钱|政策|规定|资助|档次?|对象|资格|期限|是什么|能不能|可以吗|依据")),
            new Rule("OTHER", Pattern.compile("^(你好|您好|谢谢|在吗|你是谁|再见)"))
    );

    private final AiModelFactory aiModelFactory;
    private final PromptRegistry promptRegistry;

    public IntentClassifier(AiModelFactory aiModelFactory, PromptRegistry promptRegistry) {
        this.aiModelFactory = aiModelFactory;
        this.promptRegistry = promptRegistry;
    }

    public IntentResult classify(String question) {
        if (question == null || question.isBlank()) {
            return new IntentResult("OTHER", 0.2, "EMPTY");
        }
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(question).find()) {
                return new IntentResult(rule.intent(), 0.95, "RULE");
            }
        }
        try {
            ChatModel model = aiModelFactory.chatModel();
            String raw = model.chat(promptRegistry.render("intent.classifier", Map.of("question", question)));
            String intent = parse(raw);
            if (intent != null) {
                return new IntentResult(intent, 0.8, "LLM");
            }
        } catch (Exception e) {
            log.warn("意图分类 LLM 调用失败，降级 OTHER: {}", e.getMessage());
        }
        return new IntentResult("OTHER", 0.3, "FALLBACK");
    }

    private String parse(String raw) {
        if (raw == null) {
            return null;
        }
        for (String code : CODES) {
            if (raw.contains(code)) {
                return code;
            }
        }
        return null;
    }
}
