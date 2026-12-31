package com.cqust.campus.ai.tools;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.service.ApplicationPrecheckService;
import com.cqust.campus.service.ConversationFormDraftService;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * P2-07 校园办理工具集：7 个 @Tool，模型不直接接触数据库，全部经服务层查询/写入；
 * 每个工具自带失败码与可读话术，异常不外泄。
 * 表单预填写入会话草稿（Redis），提交工具只做双预检并返回待确认入口，不直接写库。
 */
@Component
public class CampusTools {

    private static final Map<Integer, String> STATUS_TEXT = Map.of(
            0, "草稿", 1, "已提交", 2, "审核中", 3, "已通过", 4, "已驳回", 5, "已办结", 6, "已取消");

    private final BizItemMapper itemMapper;
    private final BizItemMaterialMapper materialMapper;
    private final BizApplicationMapper applicationMapper;
    private final ObjectMapper objectMapper;
    private final ConversationFormDraftService draftService;
    private final ApplicationPrecheckService precheckService;

    public CampusTools(BizItemMapper itemMapper,
                       BizItemMaterialMapper materialMapper,
                       BizApplicationMapper applicationMapper,
                       ObjectMapper objectMapper,
                       ConversationFormDraftService draftService,
                       ApplicationPrecheckService precheckService) {
        this.itemMapper = itemMapper;
        this.materialMapper = materialMapper;
        this.applicationMapper = applicationMapper;
        this.objectMapper = objectMapper;
        this.draftService = draftService;
        this.precheckService = precheckService;
    }

    @Tool("按自然语言匹配可办理事项，返回事项编码、名称、办理时限与是否可在线办理")
    public String matchProcess(@P("用户想办理的事项描述，如：国家助学金、请假") String query) {
        try {
            List<BizItem> items = itemMapper.selectList(new QueryWrapper<BizItem>().eq("status", 1));
            if (items.isEmpty()) {
                return fail(ToolErrorCode.NOT_FOUND, "流程库暂未配置可办理事项，请稍后再试或联系管理员。");
            }
            String keyword = query == null ? "" : query.trim();
            List<BizItem> matched = items.stream().filter(item -> matches(item, keyword)).limit(3).toList();
            if (matched.isEmpty()) {
                return fail(ToolErrorCode.NOT_FOUND,
                        "未匹配到可办理事项“" + keyword + "”。可尝试“国家助学金申请”“学生请假”等关键词。");
            }
            List<Map<String, Object>> data = matched.stream().map(this::itemView).toList();
            return ok("匹配到 " + data.size() + " 个可办理事项", Map.of("items", data));
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "事项匹配暂时不可用，请稍后重试。");
        }
    }

    @Tool("资格校验：按事项与已抽取的个人条件判断是否满足办理要求，返回通过结果或不满足原因")
    public String checkEligibility(@P("事项编码，如 NATIONAL_GRANT") String itemCode,
                                   @P(value = "年级，如 2023级", required = false) String grade,
                                   @P(value = "学院名称", required = false) String college,
                                   @P(value = "困难等级：特别困难/困难/一般困难", required = false) String difficultyLevel,
                                   @P(value = "学籍状态：在读/休学/复学/保留学籍/退学", required = false) String enrollmentStatus) {
        try {
            BizItem item = findItem(itemCode);
            if (item == null) {
                return fail(ToolErrorCode.NOT_FOUND, "未找到事项：" + itemCode + "，请先通过事项匹配确认编码。");
            }
            Map<String, String> values = new LinkedHashMap<>();
            values.put("grade", grade);
            values.put("college", college);
            values.put("difficultyLevel", difficultyLevel);
            values.put("enrollmentStatus", enrollmentStatus);
            ApplicationPrecheckService.EligibilityResult result = precheckService.checkEligibility(item, values);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("eligible", result.eligible());
            data.put("itemName", item.getItemName());
            if (result.eligible()) {
                return ok(result.message(), data);
            }
            data.put("missing", result.missing());
            data.put("failed", result.failed());
            ToolErrorCode code = result.missing().isEmpty()
                    ? ToolErrorCode.NOT_APPLICABLE : ToolErrorCode.INVALID_ARGS;
            return fail(code, result.message(), data);
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "资格校验暂时不可用，请稍后重试。");
        }
    }

    @Tool("查询事项所需材料清单：名称、份数、获取方式、是否盖章")
    public String getMaterialChecklist(@P("事项编码，如 NATIONAL_GRANT") String itemCode) {
        try {
            BizItem item = findItem(itemCode);
            if (item == null) {
                return fail(ToolErrorCode.NOT_FOUND, "未找到事项：" + itemCode + "。");
            }
            List<BizItemMaterial> materials = materialMapper.selectList(
                    new QueryWrapper<BizItemMaterial>().eq("item_id", item.getId()).orderByAsc("sort_no"));
            List<Map<String, Object>> data = materials.stream().map(material -> {
                Map<String, Object> view = new LinkedHashMap<>();
                view.put("name", material.getMaterialName());
                view.put("copies", material.getCopies());
                view.put("obtainWay", material.getObtainWay());
                view.put("needSeal", material.getNeedSeal() != null && material.getNeedSeal() == 1);
                view.put("required", material.getRequired() == null || material.getRequired() == 1);
                view.put("templateUrl", material.getTemplateUrl());
                return view;
            }).toList();
            return ok("“" + item.getItemName() + "”共需 " + data.size() + " 项材料",
                    Map.of("itemName", item.getItemName(), "materials", data));
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "材料清单查询暂时不可用，请稍后重试。");
        }
    }

    @Tool("材料完整性校验：对比已准备材料与事项必需材料，返回缺失项")
    public String validateMaterials(@P("事项编码，如 NATIONAL_GRANT") String itemCode,
                                    @P("已准备的材料名称，逗号分隔") String providedMaterials) {
        try {
            BizItem item = findItem(itemCode);
            if (item == null) {
                return fail(ToolErrorCode.NOT_FOUND, "未找到事项：" + itemCode + "。");
            }
            List<BizItemMaterial> materials = materialMapper.selectList(
                    new QueryWrapper<BizItemMaterial>().eq("item_id", item.getId()));
            List<String> provided = providedMaterials == null ? List.of()
                    : Arrays.stream(providedMaterials.split("[,，、;；]"))
                    .map(String::trim).filter(text -> !text.isEmpty()).toList();
            rememberProvidedMaterials(item, provided);
            List<String> missing = materials.stream()
                    .filter(material -> material.getRequired() == null || material.getRequired() == 1)
                    .map(BizItemMaterial::getMaterialName)
                    .filter(name -> provided.stream().noneMatch(text -> matchesMaterial(text, name)))
                    .toList();
            if (!missing.isEmpty()) {
                return fail(ToolErrorCode.INVALID_ARGS, "材料不完整，还缺：" + String.join("、", missing) + "。",
                        Map.of("complete", false, "missing", missing));
            }
            return ok("必需材料齐全，可以提交申请。", Map.of("complete", true, "missing", List.of()));
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "材料校验暂时不可用，请稍后重试。");
        }
    }

    /** E3：已备材料匹配——长度 ≥ 2 且精确匹配或包含完整材料名，避免“身份证”被当作“身份证复印件”。 */
    private boolean matchesMaterial(String provided, String materialName) {
        if (provided == null || materialName == null) {
            return false;
        }
        String text = provided.trim();
        return text.length() >= 2 && (text.equals(materialName) || text.contains(materialName));
    }

    @Tool("表单预填：把对话中抽取的条件写入事项申请表草稿（不提交），返回已填字段、缺失项与表单页入口")
    public String prefillForm(@P("事项编码，如 NATIONAL_GRANT") String itemCode,
                              @P(value = "年级", required = false) String grade,
                              @P(value = "学院", required = false) String college,
                              @P(value = "困难等级", required = false) String difficultyLevel,
                              @P(value = "学籍状态", required = false) String enrollmentStatus,
                              @P(value = "请假类型", required = false) String leaveType,
                              @P(value = "起止时间", required = false) String timeRange) {
        Long userId = ToolContextHolder.get();
        if (userId == null) {
            return fail(ToolErrorCode.INVALID_ARGS, "无法识别当前用户，请重新登录后再试。");
        }
        try {
            BizItem item = findItem(itemCode);
            if (item == null) {
                return fail(ToolErrorCode.NOT_FOUND, "未找到事项：" + itemCode + "。");
            }
            Map<String, String> slots = new LinkedHashMap<>();
            putIfPresent(slots, "grade", grade);
            putIfPresent(slots, "college", college);
            putIfPresent(slots, "difficultyLevel", difficultyLevel);
            putIfPresent(slots, "enrollmentStatus", enrollmentStatus);
            putIfPresent(slots, "leaveType", leaveType);
            putIfPresent(slots, "timeRange", timeRange);
            Long sessionId = ToolContextHolder.getSessionId();
            Map<String, Object> view = draftService.fill(userId, sessionId, item,
                    draftService.splitDates(slots), null, null);
            List<String> missingFields = stringList(view.get("missingFields"));
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("itemId", item.getId());
            data.put("itemCode", item.getItemCode());
            data.put("itemName", item.getItemName());
            data.put("fieldCount", view.get("fieldCount"));
            data.put("missingCount", view.get("missingCount"));
            data.put("missingFields", missingFields);
            data.put("ready", view.get("ready"));
            data.put("values", view.get("values"));
            data.put("path", view.get("path"));
            data.put("formDraft", view.get("formDraft"));
            String message = "已写入申请表草稿：已填 " + view.get("fieldCount") + " 项"
                    + (missingFields.isEmpty() ? ""
                    : "，还缺 " + missingFields.size() + " 项（" + String.join("、", missingFields) + "）")
                    + "。请学生进入申请表页面核对、补全并确认提交。";
            return ok(message, data);
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "表单预填暂时不可用，请稍后重试。");
        }
    }

    @Tool("提交办理预约：校验资格、材料与表单完整性并生成待确认申请（不直接写库），必须由学生在申请表页面预览确认后提交")
    public String submitApplication(@P("事项编码，如 NATIONAL_GRANT") String itemCode,
                                    @P(value = "表单摘要或补充说明，可为空", required = false) String formSummary) {
        Long userId = ToolContextHolder.get();
        if (userId == null) {
            return fail(ToolErrorCode.INVALID_ARGS, "无法识别当前用户，请重新登录后再试。");
        }
        try {
            BizItem item = findItem(itemCode);
            if (item == null) {
                return fail(ToolErrorCode.NOT_FOUND, "未找到事项：" + itemCode + "。");
            }
            Long active = applicationMapper.selectCount(new QueryWrapper<BizApplication>()
                    .eq("user_id", userId)
                    .eq("item_id", item.getId())
                    .in("status", List.of(0, 1, 2)));
            if (active != null && active > 0) {
                return fail(ToolErrorCode.DUPLICATE, "你已有“" + item.getItemName() + "”的进行中办件，请勿重复提交。");
            }
            Long sessionId = ToolContextHolder.getSessionId();
            Map<String, Object> draftView;
            if (sessionId != null) {
                Map<String, Object> stored = draftService.get(sessionId, item.getId());
                draftView = stored == null
                        ? draftService.fill(userId, sessionId, item, Map.of(), formSummary, null)
                        : draftService.view(stored);
            } else {
                draftView = draftService.fill(userId, null, item, Map.of(), formSummary, null);
            }
            Map<String, String> values = draftService.values(draftView);
            List<String> missingFields = draftService.missingFields(draftView);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("confirmRequired", true);
            data.put("itemId", item.getId());
            data.put("itemCode", item.getItemCode());
            data.put("itemName", item.getItemName());
            data.put("path", draftView.get("path"));
            data.put("formDraft", draftView.get("formDraft"));
            data.put("fieldCount", draftView.get("fieldCount"));
            data.put("missingFields", missingFields);
            if (!missingFields.isEmpty()) {
                return fail(ToolErrorCode.INVALID_ARGS,
                        "表单还缺必填项：" + String.join("、", missingFields) + "，请补充后再继续。", data);
            }
            ApplicationPrecheckService.EligibilityResult eligibility = precheckService.checkEligibility(item, values);
            if (!eligibility.eligible()) {
                return fail(ToolErrorCode.NOT_APPLICABLE, eligibility.message(), data);
            }
            ApplicationPrecheckService.MaterialResult materials = precheckService.checkMaterials(
                    userId, item, values, draftService.providedMaterials(draftView));
            if (!materials.complete()) {
                return fail(ToolErrorCode.INVALID_ARGS,
                        materials.message() + " 请在材料准备确认中补齐后再提交。", data);
            }
            return ok("表单草稿已通过资格与材料校验（已填 " + draftView.get("fieldCount")
                    + " 项）。提交必须由学生本人在申请表页面核对确认后完成，系统不会代为直接提交。", data);
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "办件提交暂时不可用，请稍后重试。");
        }
    }

    @Tool("查询办件进度：按办件ID或当前用户最近办件返回状态、当前节点与预计办结日期")
    public String queryProgress(@P(value = "办件ID；不知道可传空字符串查最近办件", required = false) String applicationId) {
        Long userId = ToolContextHolder.get();
        if (userId == null) {
            return fail(ToolErrorCode.INVALID_ARGS, "无法识别当前用户，请重新登录后再试。");
        }
        try {
            if (applicationId != null && !applicationId.isBlank()) {
                Long id;
                try {
                    id = Long.parseLong(applicationId.trim());
                } catch (NumberFormatException e) {
                    return fail(ToolErrorCode.INVALID_ARGS, "办件ID格式不正确，应为数字。");
                }
                BizApplication application = applicationMapper.selectById(id);
                if (application == null || !application.getUserId().equals(userId)) {
                    return fail(ToolErrorCode.NOT_FOUND, "未找到办件：" + applicationId + "。");
                }
                return ok("办件当前状态：" + statusText(application.getStatus()),
                        Map.of("applications", List.of(applicationView(application))));
            }
            List<BizApplication> latest = applicationMapper.selectList(new QueryWrapper<BizApplication>()
                    .eq("user_id", userId)
                    .orderByDesc("id")
                    .last("limit 3"));
            if (latest.isEmpty()) {
                return fail(ToolErrorCode.NOT_FOUND, "你还没有办件记录。可先通过“国家助学金申请”提交办理。");
            }
            List<Map<String, Object>> data = latest.stream().map(this::applicationView).toList();
            return ok("查询到最近 " + data.size() + " 条办件", Map.of("applications", data));
        } catch (Exception e) {
            return fail(ToolErrorCode.SYSTEM, "进度查询暂时不可用，请稍后重试。");
        }
    }

    /** 对话中已声明的已备材料写入会话草稿，供表单页与提交预检复用。 */
    private void rememberProvidedMaterials(BizItem item, List<String> provided) {
        Long userId = ToolContextHolder.get();
        Long sessionId = ToolContextHolder.getSessionId();
        if (userId == null || sessionId == null || provided == null || provided.isEmpty()) {
            return;
        }
        try {
            draftService.fill(userId, sessionId, item, Map.of(), null, provided);
        } catch (Exception ignored) {
            // 草稿记录失败不影响材料校验结果
        }
    }

    private BizItem findItem(String itemCode) {
        if (itemCode == null || itemCode.isBlank()) {
            return null;
        }
        return itemMapper.selectOne(new QueryWrapper<BizItem>().eq("item_code", itemCode.trim()).last("limit 1"));
    }

    private boolean matches(BizItem item, String query) {
        if (query.isEmpty()) {
            return true;
        }
        if (item.getItemName() != null
                && (query.contains(item.getItemName()) || item.getItemName().contains(query))) {
            return true;
        }
        if (item.getMatchKeywords() != null) {
            for (String keyword : item.getMatchKeywords().split("[,，、]")) {
                if (!keyword.isBlank() && query.contains(keyword.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, Object> itemView(BizItem item) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("itemId", item.getId());
        view.put("itemCode", item.getItemCode());
        view.put("itemName", item.getItemName());
        view.put("summary", item.getSummary());
        view.put("timeLimit", item.getTimeLimit());
        view.put("onlineAvailable", item.getOnlineAvailable() != null && item.getOnlineAvailable() == 1);
        return view;
    }

    private Map<String, Object> applicationView(BizApplication application) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("applicationId", application.getId());
        view.put("appNo", application.getAppNo());
        view.put("status", application.getStatus());
        view.put("statusText", statusText(application.getStatus()));
        view.put("currentStepNo", application.getCurrentStepNo());
        view.put("submittedAt", application.getSubmittedAt() == null ? null : application.getSubmittedAt().toString());
        view.put("deadlineDate", application.getDeadlineDate() == null ? null : application.getDeadlineDate().toString());
        view.put("rejectReason", application.getRejectReason());
        BizItem item = itemMapper.selectById(application.getItemId());
        view.put("itemName", item == null ? null : item.getItemName());
        return view;
    }

    private String statusText(Integer status) {
        return status == null ? "未知" : STATUS_TEXT.getOrDefault(status, "未知");
    }

    private void putIfPresent(Map<String, String> fields, String key, String value) {
        if (value != null && !value.isBlank()) {
            fields.put(key, value);
        }
    }

    private List<String> stringList(Object raw) {
        List<String> list = new ArrayList<>();
        if (raw instanceof List<?> values) {
            values.stream().filter(value -> value != null && !String.valueOf(value).isBlank())
                    .map(String::valueOf).forEach(list::add);
        }
        return list;
    }

    private String ok(String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("code", "OK");
        body.put("message", message);
        body.put("data", data);
        return toJson(body);
    }

    private String fail(ToolErrorCode code, String message) {
        return fail(code, message, null);
    }

    private String fail(ToolErrorCode code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", code.name());
        body.put("message", message);
        body.put("data", data);
        return toJson(body);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{\"success\":false,\"code\":\"SYSTEM\",\"message\":\"结果序列化失败\"}";
        }
    }
}
