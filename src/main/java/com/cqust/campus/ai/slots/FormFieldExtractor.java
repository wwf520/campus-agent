package com.cqust.campus.ai.slots;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 申请表字段抽取（多轮对话办理）：按事项表单尚未填写的必填字段（key/label/type/options），
 * 从用户最新一句话中抽取用户明确提供的值；规则（手机号/卡号/选项/日期）优先，LLM 抽取兜底，
 * 最后按字段类型校验，非法值直接丢弃。
 */
@Component
public class FormFieldExtractor {

    private static final Logger log = LoggerFactory.getLogger(FormFieldExtractor.class);
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern BANK_CARD = Pattern.compile("(?<!\\d)\\d{16,19}(?!\\d)");
    private static final Pattern DATE_YMD = Pattern.compile("(20\\d{2})[年./-](\\d{1,2})[月./-](\\d{1,2})日?");
    private static final Pattern DATE_MD = Pattern.compile("(?<!\\d)(\\d{1,2})月(\\d{1,2})日");
    private static final int MAX_TEXT_LENGTH = 500;

    private final AiModelFactory aiModelFactory;
    private final PromptRegistry promptRegistry;
    private final ObjectMapper objectMapper;

    public FormFieldExtractor(AiModelFactory aiModelFactory, PromptRegistry promptRegistry, ObjectMapper objectMapper) {
        this.aiModelFactory = aiModelFactory;
        this.promptRegistry = promptRegistry;
        this.objectMapper = objectMapper;
    }

    /**
     * @param message 用户最新一句话
     * @param fields  尚未填写的必填字段定义（key/label/type/options）
     * @return 通过类型校验的字段键值（未抽到的字段不出现）
     */
    public Map<String, String> extract(String message, List<Map<String, Object>> fields) {
        Map<String, String> result = new LinkedHashMap<>();
        if (message == null || message.isBlank() || fields == null || fields.isEmpty()) {
            return result;
        }
        extractByRules(message, fields, result);
        extractByLlm(message, fields, result);
        validate(fields, result);
        return result;
    }

    private void extractByRules(String message, List<Map<String, Object>> fields, Map<String, String> result) {
        List<String> phones = findAll(PHONE, message);
        int phoneIndex = 0;
        for (Map<String, Object> field : fields) {
            String key = str(field, "key");
            if (isPhoneField(key, str(field, "type")) && phoneIndex < phones.size()) {
                result.putIfAbsent(key, phones.get(phoneIndex++));
            }
        }
        List<String> cards = findAll(BANK_CARD, message);
        int cardIndex = 0;
        for (Map<String, Object> field : fields) {
            String key = str(field, "key");
            if (isBankCardField(key, str(field, "label")) && cardIndex < cards.size()) {
                result.putIfAbsent(key, cards.get(cardIndex++));
            }
        }
        List<String> dates = extractDates(message);
        for (Map<String, Object> field : fields) {
            String key = str(field, "key");
            if (!"select".equals(str(field, "type")) || result.containsKey(key)) {
                continue;
            }
            for (String option : optionsOf(field)) {
                if (option != null && !option.isBlank() && message.contains(option)) {
                    result.put(key, option);
                    break;
                }
            }
        }
        for (Map<String, Object> field : fields) {
            String key = str(field, "key");
            if (!"date".equals(str(field, "type")) || result.containsKey(key) || dates.isEmpty()) {
                continue;
            }
            String hint = (key + " " + str(field, "label")).toLowerCase();
            if (hint.contains("start") || hint.contains("开始") || hint.contains("起")) {
                result.put(key, dates.get(0));
            } else if (dates.size() > 1) {
                result.put(key, dates.get(dates.size() - 1));
            } else if (hint.contains("end") || hint.contains("结束") || hint.contains("止")) {
                result.put(key, dates.get(0));
            }
        }
    }

    private void extractByLlm(String message, List<Map<String, Object>> fields, Map<String, String> result) {
        List<Map<String, Object>> remaining = fields.stream()
                .filter(field -> !result.containsKey(str(field, "key")))
                .toList();
        if (remaining.isEmpty()) {
            return;
        }
        try {
            ChatModel model = aiModelFactory.chatModel();
            String prompt = promptRegistry.render("form.extractor",
                    Map.of("fields", toJson(remaining), "message", message));
            String raw = model.chat(prompt);
            JsonNode node = parseJsonObject(raw);
            if (node == null) {
                return;
            }
            for (Map<String, Object> field : remaining) {
                String key = str(field, "key");
                JsonNode value = node.get(key);
                if (value == null || value.isNull()) {
                    continue;
                }
                String text = value.asText("").trim();
                if (!text.isEmpty() && !"null".equalsIgnoreCase(text)) {
                    result.put(key, text);
                }
            }
        } catch (Exception e) {
            log.warn("表单字段 LLM 抽取失败，仅使用规则结果: {}", e.getMessage());
        }
    }

    private void validate(List<Map<String, Object>> fields, Map<String, String> result) {
        Map<String, Map<String, Object>> specs = new LinkedHashMap<>();
        for (Map<String, Object> field : fields) {
            specs.put(str(field, "key"), field);
        }
        Iterator<Map.Entry<String, String>> iterator = result.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, String> entry = iterator.next();
            Map<String, Object> field = specs.get(entry.getKey());
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (field == null || value.isEmpty()) {
                iterator.remove();
                continue;
            }
            String key = str(field, "key");
            String type = str(field, "type") == null ? "text" : str(field, "type");
            if (isBankCardField(key, str(field, "label"))) {
                String digits = value.replaceAll("\\D", "");
                if (digits.length() < 16 || digits.length() > 19) {
                    iterator.remove();
                } else {
                    entry.setValue(digits);
                }
                continue;
            }
            switch (type) {
                case "phonenum" -> {
                    String digits = value.replaceAll("\\D", "");
                    if (!digits.matches("^1[3-9]\\d{9}$")) {
                        iterator.remove();
                    } else {
                        entry.setValue(digits);
                    }
                }
                case "select" -> {
                    String matched = null;
                    for (String option : optionsOf(field)) {
                        if (option != null && value.contains(option)) {
                            matched = option;
                            break;
                        }
                    }
                    if (matched == null) {
                        iterator.remove();
                    } else {
                        entry.setValue(matched);
                    }
                }
                case "date" -> {
                    String normalized = normalizeDate(value);
                    if (normalized == null) {
                        iterator.remove();
                    } else {
                        entry.setValue(normalized);
                    }
                }
                default -> {
                    if (value.length() > MAX_TEXT_LENGTH) {
                        entry.setValue(value.substring(0, MAX_TEXT_LENGTH));
                    }
                }
            }
        }
    }

    private boolean isPhoneField(String key, String type) {
        return "phonenum".equals(type) || (key != null && key.toLowerCase().contains("phone"));
    }

    private boolean isBankCardField(String key, String label) {
        if (key != null && key.toLowerCase().contains("bankcard")) {
            return true;
        }
        return label != null && (label.contains("银行卡") || label.contains("卡号"));
    }

    private List<String> extractDates(String message) {
        List<String> dates = new ArrayList<>();
        Matcher ymd = DATE_YMD.matcher(message);
        while (ymd.find()) {
            try {
                dates.add(LocalDate.of(Integer.parseInt(ymd.group(1)), Integer.parseInt(ymd.group(2)),
                        Integer.parseInt(ymd.group(3))).toString());
            } catch (Exception ignored) {
                // 非法日期跳过
            }
        }
        if (dates.isEmpty()) {
            Matcher md = DATE_MD.matcher(message);
            int year = LocalDate.now().getYear();
            while (md.find()) {
                try {
                    dates.add(LocalDate.of(year, Integer.parseInt(md.group(1)),
                            Integer.parseInt(md.group(2))).toString());
                } catch (Exception ignored) {
                    // 非法日期跳过
                }
            }
        }
        return dates;
    }

    private String normalizeDate(String value) {
        String text = value.trim();
        Matcher ymd = DATE_YMD.matcher(text);
        if (ymd.find()) {
            try {
                return LocalDate.of(Integer.parseInt(ymd.group(1)), Integer.parseInt(ymd.group(2)),
                        Integer.parseInt(ymd.group(3))).toString();
            } catch (Exception ignored) {
                return null;
            }
        }
        Matcher md = DATE_MD.matcher(text);
        if (md.find()) {
            try {
                return LocalDate.of(LocalDate.now().getYear(), Integer.parseInt(md.group(1)),
                        Integer.parseInt(md.group(2))).toString();
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private List<String> findAll(Pattern pattern, String text) {
        List<String> values = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            values.add(matcher.group());
        }
        return values;
    }

    private List<String> optionsOf(Map<String, Object> field) {
        List<String> options = new ArrayList<>();
        if (field.get("options") instanceof List<?> raw) {
            raw.forEach(option -> {
                if (option != null) {
                    options.add(String.valueOf(option));
                }
            });
        }
        return options;
    }

    private JsonNode parseJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return objectMapper.readTree(raw.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private String str(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }
}
