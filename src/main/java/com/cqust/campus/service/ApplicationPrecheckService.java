package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.domain.entity.BizCondition;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizConditionMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 提交前双预检（FR-1405）：资格条件校验 + 必需材料完整性校验。
 * 表单页提交与对话工具共用同一套判定，校验不通过不得产生办件记录。
 */
@Service
public class ApplicationPrecheckService {

    private static final Map<String, String> SLOT_LABELS = Map.of(
            "grade", "年级",
            "college", "学院",
            "difficultyLevel", "困难等级",
            "studentStatus", "学籍状态",
            "enrollmentStatus", "学籍状态",
            "leaveType", "请假类型",
            "timeRange", "起止时间");
    private static final Set<String> UNRECOGNIZED = Set.of("未认定", "无", "暂无");

    private final BizConditionMapper conditionMapper;
    private final MaterialChecklistService materialChecklistService;
    private final ObjectMapper objectMapper;

    public ApplicationPrecheckService(BizConditionMapper conditionMapper,
                                      MaterialChecklistService materialChecklistService,
                                      ObjectMapper objectMapper) {
        this.conditionMapper = conditionMapper;
        this.materialChecklistService = materialChecklistService;
        this.objectMapper = objectMapper;
    }

    public record EligibilityResult(boolean eligible, List<String> missing, List<String> failed, String message) {

        public static EligibilityResult pass(String message) {
            return new EligibilityResult(true, List.of(), List.of(), message);
        }

        public static EligibilityResult reject(List<String> missing, List<String> failed, String message) {
            return new EligibilityResult(false, List.copyOf(missing), List.copyOf(failed), message);
        }
    }

    public record MaterialResult(boolean complete, List<String> missing, List<String> required, String message) {

        public static MaterialResult pass(List<String> required) {
            return new MaterialResult(true, List.of(), List.copyOf(required), "必需材料齐全，可以提交申请。");
        }

        public static MaterialResult reject(List<String> missing, List<String> required) {
            return new MaterialResult(false, List.copyOf(missing), List.copyOf(required),
                    "材料不完整，还缺：" + String.join("、", missing) + "。");
        }
    }

    /**
     * 资格校验：按事项配置的 biz_condition 判定；values 为表单字段键值（含档案预填与对话槽位）。
     */
    public EligibilityResult checkEligibility(BizItem item, Map<String, String> values) {
        List<BizCondition> conditions = conditionMapper.selectList(
                new QueryWrapper<BizCondition>().eq("item_id", item.getId()));
        if (conditions.isEmpty()) {
            return EligibilityResult.pass("该事项未配置资格条件，可直接进入材料准备。");
        }
        Map<String, String> source = values == null ? Map.of() : values;
        String timeRange = trimToNull(source.get("timeRange"));
        if (timeRange == null) {
            String startDate = trimToNull(source.get("startDate"));
            String endDate = trimToNull(source.get("endDate"));
            if (startDate != null && endDate != null) {
                timeRange = startDate + " 至 " + endDate;
            }
        }
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("grade", trimToNull(source.get("grade")));
        slots.put("college", trimToNull(source.get("college")));
        slots.put("difficultyLevel", trimToNull(source.get("difficultyLevel")));
        slots.put("enrollmentStatus", trimToNull(source.get("enrollmentStatus")));
        slots.put("studentStatus", trimToNull(source.get("enrollmentStatus")));
        slots.put("leaveType", trimToNull(source.get("leaveType")));
        slots.put("timeRange", timeRange);

        List<String> missing = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (BizCondition condition : conditions) {
            String type = condition.getConditionType();
            String label = SLOT_LABELS.getOrDefault(type, type);
            String provided = slots.get(type);
            if (provided == null || UNRECOGNIZED.contains(provided)) {
                missing.add(label);
                continue;
            }
            if (!matchesCondition(condition, provided)) {
                failed.add(condition.getDescription() == null ? label + "不符合要求" : condition.getDescription());
            }
        }
        if (!missing.isEmpty()) {
            return EligibilityResult.reject(missing, failed,
                    "资格校验缺少必要信息：" + String.join("、", missing) + "，请补充后再试。");
        }
        if (!failed.isEmpty()) {
            return EligibilityResult.reject(missing, failed,
                    "暂不满足办理条件：" + String.join("；", failed) + "。");
        }
        return EligibilityResult.pass("资格校验通过，可进入材料准备与提交。");
    }

    /**
     * 材料完整性校验：必需材料须为系统自动归集，或在已备材料（providedMaterials）中明确声明；
     * 标记 needUpload 的必需材料必须携带已上传的电子佐证附件（uploadedMaterialIds 为已校验的材料ID）。
     */
    public MaterialResult checkMaterials(long userId, BizItem item, Map<String, String> values,
                                         List<String> providedMaterials) {
        return checkMaterials(userId, item, values, providedMaterials, null);
    }

    public MaterialResult checkMaterials(long userId, BizItem item, Map<String, String> values,
                                         List<String> providedMaterials, Set<Long> uploadedMaterialIds) {
        MaterialChecklistResult checklist = materialChecklistService.generate(userId, item.getId(),
                values == null ? null : trimToNull(values.get("difficultyLevel")),
                values == null ? null : trimToNull(values.get("enrollmentStatus")));
        List<String> required = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> missingUploads = new ArrayList<>();
        for (MaterialChecklistItem material : checklist.items()) {
            if (!material.required()) {
                continue;
            }
            required.add(material.name());
            if (material.autoCollected()) {
                continue;
            }
            if (material.needUpload()) {
                if (uploadedMaterialIds == null || !uploadedMaterialIds.contains(material.materialId())) {
                    missingUploads.add(material.name());
                }
                continue;
            }
            if (!declared(material.name(), providedMaterials)) {
                missing.add(material.name());
            }
        }
        if (!missingUploads.isEmpty()) {
            List<String> merged = new ArrayList<>(missing);
            merged.addAll(missingUploads);
            String message = "材料不完整，还缺：" + String.join("、", merged) + "。"
                    + "其中需上传附件：" + String.join("、", missingUploads) + "，请上传后再提交。";
            return new MaterialResult(false, List.copyOf(merged), List.copyOf(required), message);
        }
        if (!missing.isEmpty()) {
            return MaterialResult.reject(missing, required);
        }
        return MaterialResult.pass(required);
    }

    /**
     * E3：已备材料匹配——要求提供文本长度 ≥ 2 且精确匹配或包含完整材料名，
     * 不再把“身份证”这类材料名片段当作“身份证复印件”已备。
     */
    private boolean declared(String materialName, List<String> providedMaterials) {
        if (providedMaterials == null || providedMaterials.isEmpty()) {
            return false;
        }
        String target = trimToNull(materialName);
        if (target == null) {
            return false;
        }
        for (String raw : providedMaterials) {
            String text = trimToNull(raw);
            if (text == null || text.length() < 2) {
                continue;
            }
            if (text.equals(target) || text.contains(target)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesCondition(BizCondition condition, String provided) {
        String operator = condition.getOperator() == null ? "eq" : condition.getOperator();
        if ("exists".equals(operator)) {
            return true;
        }
        try {
            JsonNode value = objectMapper.readTree(condition.getValueJson());
            if ("in".equals(operator)) {
                JsonNode values = value.get("values");
                if (values == null) {
                    return true;
                }
                for (JsonNode node : values) {
                    if (equalsValue(provided, node.asText())) {
                        return true;
                    }
                }
                return false;
            }
            JsonNode single = value.get("value");
            String expected = single == null ? null : single.asText();
            if (expected == null) {
                return true;
            }
            return switch (operator) {
                case "neq" -> !equalsValue(provided, expected);
                case "gte" -> compareValues(provided, expected) >= 0;
                case "lte" -> compareValues(provided, expected) <= 0;
                default -> equalsValue(provided, expected);
            };
        } catch (Exception e) {
            return true;
        }
    }

    /** E2：数值优先比较（年级 2023级→2023、困难等级 特别困难→3 等），非数值回退字符串比较。 */
    private int compareValues(String provided, String expected) {
        Integer left = numericValue(provided);
        Integer right = numericValue(expected);
        if (left != null && right != null) {
            return Integer.compare(left, right);
        }
        return provided.compareTo(expected);
    }

    private boolean equalsValue(String provided, String expected) {
        if (provided.equals(expected)) {
            return true;
        }
        String left = provided.replace("级", "");
        String right = expected.replace("级", "");
        if (left.equals(right)) {
            return true;
        }
        Integer leftNum = numericValue(provided);
        Integer rightNum = numericValue(expected);
        return leftNum != null && rightNum != null && leftNum.equals(rightNum);
    }

    private Integer numericValue(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(text.replace("级", "").trim());
        } catch (NumberFormatException ignored) {
            // 继续尝试从文本中提取数字或映射中文标签
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+)").matcher(text);
        if (matcher.find()) {
            try {
                return Integer.valueOf(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // 回退中文标签映射
            }
        }
        if (text.contains("特别困难")) {
            return 3;
        }
        if (text.contains("一般困难")) {
            return 1;
        }
        if (text.contains("困难")) {
            return 2;
        }
        if (text.contains("未认定")) {
            return 0;
        }
        return null;
    }

    private String trimToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
