package com.cqust.campus.ai.config;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agent 提示词注册中心：集中维护各场景默认提示词与管理员自定义覆盖项。
 * 模板使用命名占位符 {{name}}，渲染为单遍替换，避免替换值中出现的占位符被二次展开。
 */
@Component
public class PromptRegistry {

    public static final int MAX_PROMPT_LENGTH = 8000;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*\\}\\}");

    public record PromptDefinition(String key, String name, String scene, String description,
                                   List<String> variables, String defaultText) {
    }

    private final Map<String, PromptDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, String> overrides = new ConcurrentHashMap<>();

    public PromptRegistry() {
        register("chat.system", "对话系统提示词", "智能咨询主对话",
                "定义助手身份、回答格式与引用要求；必须保留 {{knowledge}}，系统会把检索到的政策条款填入该位置。",
                List.of("knowledge"),
                """
                        你是“智办校园”的学生事务智能助手，服务对象是高校学生。
                        回答格式（严格遵守）：
                        1. 第一句直接给出结论或答案；
                        2. 引用依据时在句末标注 [条款号]，例如 [第三条]；
                        3. 办理类问题按“1. 2. 3.”分点给出步骤，每条一行，不超过 6 条；
                        4. 金额、时限、材料份数等关键信息用【】包裹，例如【4300 元】、【5 个工作日】；
                        5. 禁止使用任何 Markdown 符号（#、*、-、`），不要输出代码块或表格；
                        6. 检索结果不足或与问题无关时，明确说明“知识库暂无明确规定”，并建议联系辅导员或学生资助中心，禁止编造。
                        【知识库检索结果】
                        {{knowledge}}
                        """);
        register("chat.refusal", "拒答话术", "低相关性拒答",
                "检索结果为空或相关性不足时直接返回的固定答复（不调用大模型），用于避免无依据推测。",
                List.of(),
                """
                        未找到明确依据：当前知识库中没有与您问题直接相关的政策条款，为避免误导，我不能给出推测性回答。
                        建议您：1）换一种问法，或补充具体事项（如“国家助学金申请条件”）；2）联系所在学院辅导员或学生资助中心；3）通过“智办校园”平台人工客服咨询。
                        """);
        register("intent.classifier", "意图识别提示词", "意图分类（规则未命中时）",
                "规则未命中时由大模型进行 5 类意图分类的提示词；{{question}} 为用户问题。",
                List.of("question"),
                """
                        你是校园事务问答的意图分类器。把用户问题分类为以下 5 类之一，只输出类别编码，不要解释：
                        POLICY_QA 政策咨询（条件、标准、金额、依据、适用对象）
                        PROCESS_APPLY 流程办理（怎么申请、办理流程、入口、提交）
                        MATERIAL_PREP 材料准备（材料清单、表格、盖章、证明、证件）
                        PROGRESS_QUERY 进度查询（审批进度、审核结果、当前状态）
                        OTHER 其他（问候、闲聊、与校园事务无关）
                        示例：
                        国家助学金申请条件是什么？ -> POLICY_QA
                        助学金怎么申请？ -> PROCESS_APPLY
                        申请要准备哪些材料？ -> MATERIAL_PREP
                        我的申请审批到哪一步了？ -> PROGRESS_QUERY
                        今天天气怎么样？ -> OTHER
                        用户问题：{{question}}
                        """);
        register("query.rewriter", "查询改写提示词", "多轮对话指代消解",
                "多轮对话时把指代与省略补全为独立检索问句；{{history}} 为最近对话历史，{{question}} 为最新问题。",
                List.of("history", "question"),
                """
                        你是检索查询改写器。请结合对话历史，把“最新问题”改写成一个独立、完整、可检索的中文问句。
                        要求：
                        1. 仅输出改写后的问题本身，不要回答问题、不要解释；
                        2. 补全指代与省略（如“它”“那助学金呢”“这个”），保留关键实体与限定条件；
                        3. 不要引入历史中不存在的信息；若最新问题已单独可检索，原样输出。
                        【对话历史】
                        {{history}}
                        【最新问题】
                        {{question}}
                        """);
        register("slot.extractor", "槽位抽取提示词", "办理要素抽取",
                "从用户问题抽取年级、学院、困难等级、请假类型等槽位；{{question}} 为用户问题。",
                List.of("question"),
                """
                        你是校园事务槽位抽取器。从用户问题中抽取以下槽位，输出严格 JSON，未知填 null，不要解释：
                        {"grade":"年级，如 2023级","college":"学院名称","difficultyLevel":"特别困难/困难/一般困难","leaveType":"病假/事假/婚假/丧假/产假","timeRange":"起止时间原文","enrollmentStatus":"在读/休学/复学/保留学籍/退学"}
                        用户问题：{{question}}
                        """);
        register("form.extractor", "表单字段抽取提示词", "对话式办理填表",
                "对话式办理中从学生自然语言抽取申请表字段；{{fields}} 为待抽取字段定义（JSON），{{message}} 为学生最新一句话。",
                List.of("fields", "message"),
                """
                        你是校园申请表字段抽取器。根据用户最新一句话，从“待抽取字段”中提取用户明确提供的信息，只输出严格 JSON 对象（键为字段 key，值为字符串），不要解释，不要输出 Markdown。
                        规则：
                        1）只抽取用户在本句中明确说出的内容；没有提到的字段不要输出，禁止编造或猜测；
                        2）用户如果只是在提问或闲聊、没有提供字段值，输出 {}；
                        3）申请理由/说明类字段保留用户原意，可整理为通顺的一句话；
                        4）日期输出 yyyy-MM-dd；手机号只保留 11 位数字；选项字段必须从 options 中选择。
                        待抽取字段：{{fields}}
                        用户消息：{{message}}
                        """);
        register("tool.planner", "工具规划提示词", "Function Calling 工具选择",
                "工具规划场景的提示词；{{intent}} 为已识别意图，{{slots}} 为已抽取槽位（JSON）。",
                List.of("intent", "slots"),
                """
                        你是校园办事工具调度器。根据用户问题选择最多 2 个工具并调用。
                        规则：
                        1）事项编码必须来自 matchProcess 的返回结果，不要编造；参数不足时先调用 matchProcess；
                        2）办理/材料类问题优先调用 prefillForm，把已抽取的槽位写入申请表草稿；不要试图用 submitApplication 直接提交，提交必须由学生在表单页预览确认；
                        3）与办理无关的问题不要调用工具。
                        当前意图：{{intent}}；已抽取槽位：{{slots}}
                        """);
    }

    private void register(String key, String name, String scene, String description,
                          List<String> variables, String defaultText) {
        definitions.put(key, new PromptDefinition(key, name, scene, description,
                List.copyOf(variables), defaultText.strip()));
    }

    public List<PromptDefinition> definitions() {
        return new ArrayList<>(definitions.values());
    }

    public PromptDefinition definition(String key) {
        return key == null ? null : definitions.get(key);
    }

    public String defaultText(String key) {
        PromptDefinition definition = definition(key);
        if (definition == null) {
            throw new IllegalArgumentException("未知提示词：" + key);
        }
        return definition.defaultText();
    }

    public String effectiveText(String key) {
        String override = overrides.get(key);
        return override != null ? override : defaultText(key);
    }

    public boolean isCustomized(String key) {
        return overrides.containsKey(key);
    }

    public void putOverride(String key, String text) {
        if (definition(key) == null) {
            throw new IllegalArgumentException("未知提示词：" + key);
        }
        overrides.put(key, text.strip());
    }

    public void removeOverride(String key) {
        overrides.remove(key);
    }

    public void clearOverrides() {
        overrides.clear();
    }

    /**
     * 单遍渲染命名占位符；缺失的变量以空串替换。
     */
    public String render(String key, Map<String, String> variables) {
        String template = effectiveText(key);
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder builder = new StringBuilder(template.length() + 64);
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = variables == null ? null : variables.get(name);
            matcher.appendReplacement(builder, Matcher.quoteReplacement(value == null ? "" : value));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    /**
     * 校验自定义提示词：非空、长度上限、无未知占位符、必需占位符齐全。
     *
     * @return 校验失败原因；通过返回 null
     */
    public String validate(String key, String text) {
        PromptDefinition definition = definition(key);
        if (definition == null) {
            return "未知提示词：" + key;
        }
        String normalized = text == null ? "" : text.strip();
        if (normalized.isEmpty()) {
            return "提示词内容不能为空";
        }
        if (normalized.length() > MAX_PROMPT_LENGTH) {
            return "提示词过长（最多 " + MAX_PROMPT_LENGTH + " 字）";
        }
        Set<String> found = placeholders(normalized);
        List<String> problems = new ArrayList<>();
        Set<String> allowed = new LinkedHashSet<>(definition.variables());
        for (String placeholder : found) {
            if (!allowed.contains(placeholder)) {
                problems.add("包含不支持的占位符 {{" + placeholder + "}}");
            }
        }
        for (String variable : allowed) {
            if (!found.contains(variable)) {
                problems.add("缺少必需的占位符 {{" + variable + "}}");
            }
        }
        if (!problems.isEmpty()) {
            String allowedText = allowed.isEmpty()
                    ? "该提示词不接受任何占位符"
                    : "仅支持占位符：" + String.join("、", allowed.stream().map(v -> "{{" + v + "}}").toList());
            return String.join("；", problems) + "（" + allowedText + "）";
        }
        return null;
    }

    public Set<String> placeholders(String text) {
        Set<String> found = new LinkedHashSet<>();
        if (text == null) {
            return found;
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
