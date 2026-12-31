package com.cqust.campus.ai.chat;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * P2-04 指代消解与查询改写：多轮对话时把“那助学金呢”补全为独立可检索问题。
 * 失败或无历史时回退原始问题，不影响主链路。
 */
@Component
public class QueryRewriter {

    private static final Logger log = LoggerFactory.getLogger(QueryRewriter.class);
    private static final int MAX_HISTORY_MESSAGES = 6;

    private final AiModelFactory aiModelFactory;
    private final PromptRegistry promptRegistry;

    public QueryRewriter(AiModelFactory aiModelFactory, PromptRegistry promptRegistry) {
        this.aiModelFactory = aiModelFactory;
        this.promptRegistry = promptRegistry;
    }

    public String rewrite(String question, List<ChatMessage> history) {
        if (question == null || question.isBlank() || history == null || history.isEmpty()) {
            return question;
        }
        String historyText = renderHistory(history);
        if (historyText.isBlank()) {
            return question;
        }
        try {
            ChatModel model = aiModelFactory.chatModel();
            String prompt = promptRegistry.render("query.rewriter",
                    Map.of("history", historyText, "question", question));
            String rewritten = model.chat(prompt);
            if (rewritten == null || rewritten.isBlank()) {
                return question;
            }
            String cleaned = rewritten.strip().lines().findFirst().orElse("").strip();
            cleaned = cleaned.replaceFirst("^(改写后|改写结果|独立问题|问题)[：:]\\s*", "");
            cleaned = cleaned.replaceAll("^[\\s\"'“”]+", "").replaceAll("[\\s\"'“”]+$", "");
            if (cleaned.isBlank() || cleaned.length() > 200) {
                return question;
            }
            return cleaned;
        } catch (Exception e) {
            log.warn("查询改写失败，回退原始问题: {}", e.getMessage());
            return question;
        }
    }

    private String renderHistory(List<ChatMessage> history) {
        List<ChatMessage> dialog = history.stream()
                .filter(message -> message instanceof UserMessage || message instanceof AiMessage)
                .toList();
        int from = Math.max(0, dialog.size() - MAX_HISTORY_MESSAGES);
        StringBuilder builder = new StringBuilder();
        for (ChatMessage message : dialog.subList(from, dialog.size())) {
            String text = message instanceof UserMessage user ? user.singleText() : ((AiMessage) message).text();
            if (text == null || text.isBlank()) {
                continue;
            }
            String trimmed = text.length() > 120 ? text.substring(0, 120) : text;
            builder.append(message instanceof UserMessage ? "学生：" : "助手：")
                    .append(trimmed).append('\n');
        }
        return builder.toString().strip();
    }
}
