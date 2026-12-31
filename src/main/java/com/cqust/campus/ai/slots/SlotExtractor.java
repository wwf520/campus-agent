package com.cqust.campus.ai.slots;

import com.cqust.campus.ai.AiModelFactory;
import com.cqust.campus.ai.config.PromptRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P2-06 槽位抽取：正则预填 + LLM JSON 补齐 + 取值校验，并按意图计算待追问槽位。
 */
@Component
public class SlotExtractor {

    private static final Logger log = LoggerFactory.getLogger(SlotExtractor.class);

    private static final Pattern GRADE = Pattern.compile("(20\\d{2})\\s*级");
    private static final Pattern COLLEGE = Pattern.compile("([\\u4e00-\\u9fa5]{2,15}学院)");
    private static final Pattern DIFFICULTY = Pattern.compile("特别困难|一般困难|(?<!经济)困难");
    private static final Pattern LEAVE_TYPE = Pattern.compile("病假|事假|婚假|丧假|产假|护理假");
    private static final Pattern TIME_RANGE = Pattern.compile(
            "(?:\\d{4}年)?\\d{1,2}月\\d{1,2}日?\\s*(?:至|到|—|－|-|~)\\s*(?:\\d{4}年)?\\d{1,2}月\\d{1,2}日?");
    private static final Pattern ENROLLMENT_STATUS = Pattern.compile("在读|休学|复学|保留学籍|退学");

    private static final Set<String> DIFFICULTY_VALUES = Set.of("特别困难", "困难", "一般困难");
    private static final Set<String> STATUS_VALUES = Set.of("在读", "休学", "复学", "保留学籍", "退学");

    private final AiModelFactory aiModelFactory;
    private final PromptRegistry promptRegistry;
    private final ObjectMapper objectMapper;

    public SlotExtractor(AiModelFactory aiModelFactory, PromptRegistry promptRegistry, ObjectMapper objectMapper) {
        this.aiModelFactory = aiModelFactory;
        this.promptRegistry = promptRegistry;
        this.objectMapper = objectMapper;
    }

    public SlotResult extract(String question, String intent) {
        Mutable slots = new Mutable();
        extractByRegex(question, slots);
        fillByLlm(question, slots);
        validate(slots);
        List<String> missing = missingFor(intent, question, slots);
        return new SlotResult(slots.grade, slots.college, slots.difficultyLevel,
                slots.leaveType, slots.timeRange, slots.enrollmentStatus, missing);
    }

    private void extractByRegex(String question, Mutable slots) {
        if (question == null || question.isBlank()) {
            return;
        }
        Matcher grade = GRADE.matcher(question);
        if (grade.find()) {
            slots.grade = grade.group(1) + "级";
        }
        Matcher college = COLLEGE.matcher(question);
        if (college.find()) {
            slots.college = college.group(1).replaceFirst("^(我是|我在|来自|本人是|本人)", "");
        }
        Matcher difficulty = DIFFICULTY.matcher(question);
        if (difficulty.find()) {
            slots.difficultyLevel = difficulty.group();
        }
        Matcher leave = LEAVE_TYPE.matcher(question);
        if (leave.find()) {
            slots.leaveType = leave.group();
        }
        Matcher timeRange = TIME_RANGE.matcher(question);
        if (timeRange.find()) {
            slots.timeRange = timeRange.group();
        }
        Matcher status = ENROLLMENT_STATUS.matcher(question);
        if (status.find()) {
            slots.enrollmentStatus = status.group();
        }
    }

    private void fillByLlm(String question, Mutable slots) {
        if (question == null || question.isBlank()) {
            return;
        }
        try {
            String raw = aiModelFactory.chatModel().chat(
                    promptRegistry.render("slot.extractor", Map.of("question", question)));
            JsonNode node = parseJsonObject(raw);
            if (node == null) {
                return;
            }
            if (slots.grade == null) {
                slots.grade = text(node, "grade");
            }
            if (slots.college == null) {
                slots.college = text(node, "college");
            }
            if (slots.difficultyLevel == null) {
                slots.difficultyLevel = text(node, "difficultyLevel");
            }
            if (slots.leaveType == null) {
                slots.leaveType = text(node, "leaveType");
            }
            if (slots.timeRange == null) {
                slots.timeRange = text(node, "timeRange");
            }
            if (slots.enrollmentStatus == null) {
                slots.enrollmentStatus = text(node, "enrollmentStatus");
            }
        } catch (Exception e) {
            log.warn("槽位 LLM 抽取失败，使用规则结果: {}", e.getMessage());
        }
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

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText().trim();
        return text.isEmpty() || "null".equalsIgnoreCase(text) ? null : text;
    }

    private void validate(Mutable slots) {
        if (slots.grade != null) {
            if (slots.grade.matches("20\\d{2}")) {
                slots.grade = slots.grade + "级";
            } else if (!slots.grade.matches("20\\d{2}级")) {
                slots.grade = null;
            }
        }
        if (slots.difficultyLevel != null && !DIFFICULTY_VALUES.contains(slots.difficultyLevel)) {
            slots.difficultyLevel = null;
        }
        if (slots.enrollmentStatus != null && !STATUS_VALUES.contains(slots.enrollmentStatus)) {
            slots.enrollmentStatus = null;
        }
        if (slots.leaveType != null) {
            Matcher matcher = LEAVE_TYPE.matcher(slots.leaveType);
            slots.leaveType = matcher.find() ? matcher.group() : null;
        }
    }

    private List<String> missingFor(String intent, String question, Mutable slots) {
        List<String> missing = new ArrayList<>();
        if ("PROCESS_APPLY".equals(intent) || "MATERIAL_PREP".equals(intent)) {
            if (slots.grade == null) {
                missing.add("年级");
            }
            if (slots.college == null) {
                missing.add("学院");
            }
        }
        if (question != null && question.contains("请假")) {
            if (slots.leaveType == null) {
                missing.add("请假类型");
            }
            if (slots.timeRange == null) {
                missing.add("起止时间");
            }
        }
        return missing;
    }

    private static final class Mutable {
        private String grade;
        private String college;
        private String difficultyLevel;
        private String leaveType;
        private String timeRange;
        private String enrollmentStatus;
    }
}
