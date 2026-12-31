package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.ai.AiProperties;
import com.cqust.campus.ai.config.AgentConfigCrypto;
import com.cqust.campus.ai.config.PromptRegistry;
import com.cqust.campus.ai.guard.GuardProperties;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.SysAgentConfig;
import com.cqust.campus.mapper.SysAgentConfigMapper;
import com.cqust.campus.security.JwtProperties;
import com.cqust.campus.security.LoginUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 管理端「Agent 配置」：API Key、模型参数、检索/拒答阈值与提示词的数据库覆盖配置。
 * <p>
 * 生效方式：启动时加载数据库覆盖项并应用到运行中的配置 Bean 与提示词注册中心；
 * 各调用方每次请求实时读取配置，因此保存后即时生效、无需重启。
 * API Key 使用 {@link AgentConfigCrypto} 加密落库，页面只返回掩码；清空覆盖项即回退环境变量默认值。
 */
@Service
public class AgentConfigService {

    private static final Logger log = LoggerFactory.getLogger(AgentConfigService.class);

    private static final List<String> PROVIDERS = List.of("deepseek", "qwen", "ollama");
    private static final Map<String, String> PROVIDER_LABELS = new LinkedHashMap<>();
    private static final Map<String, String> PROVIDER_DESCRIPTIONS = new LinkedHashMap<>();
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String GROUP_MODEL = "model";
    private static final String GROUP_GUARD = "guard";
    private static final String GROUP_RETRIEVAL = "retrieval";
    private static final String GROUP_PROMPT = "prompt";
    private static final String PROMPT_KEY_PREFIX = "prompt.";

    static {
        PROVIDER_LABELS.put("deepseek", "DeepSeek");
        PROVIDER_LABELS.put("qwen", "通义千问");
        PROVIDER_LABELS.put("ollama", "Ollama 本地");
        PROVIDER_DESCRIPTIONS.put("deepseek", "DeepSeek 开放平台，OpenAI 兼容接口（如 deepseek-chat）");
        PROVIDER_DESCRIPTIONS.put("qwen", "阿里云百炼 DashScope OpenAI 兼容模式（如 qwen-plus、qwen-max）");
        PROVIDER_DESCRIPTIONS.put("ollama", "本地部署模型，Ollama OpenAI 兼容接口（如 qwen2.5:7b）");
    }

    private final SysAgentConfigMapper configMapper;
    private final AiProperties aiProperties;
    private final RetrievalProperties retrievalProperties;
    private final GuardProperties guardProperties;
    private final PromptRegistry promptRegistry;
    private final JwtProperties jwtProperties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    private final Baseline baseline = new Baseline();
    private final Map<String, String> overrides = new LinkedHashMap<>();
    private final Map<String, SysAgentConfig> rowsByKey = new LinkedHashMap<>();
    private final Map<String, PromptMeta> promptMeta = new LinkedHashMap<>();
    private LocalDateTime lastUpdatedAt;
    private String lastUpdatedByName;

    public AgentConfigService(SysAgentConfigMapper configMapper,
                              AiProperties aiProperties,
                              RetrievalProperties retrievalProperties,
                              GuardProperties guardProperties,
                              PromptRegistry promptRegistry,
                              JwtProperties jwtProperties,
                              ObjectMapper objectMapper) {
        this.configMapper = configMapper;
        this.aiProperties = aiProperties;
        this.retrievalProperties = retrievalProperties;
        this.guardProperties = guardProperties;
        this.promptRegistry = promptRegistry;
        this.jwtProperties = jwtProperties;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(20));
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
        captureBaseline();
    }

    @PostConstruct
    public void init() {
        try {
            reload();
        } catch (Exception e) {
            log.warn("加载 Agent 配置覆盖项失败，暂用环境变量与内置默认值: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 运行时应用
    // ------------------------------------------------------------------

    private synchronized void reload() {
        List<SysAgentConfig> rows = configMapper.selectList(new QueryWrapper<>());
        Map<String, String> loaded = new LinkedHashMap<>();
        Map<String, SysAgentConfig> loadedRows = new LinkedHashMap<>();
        Map<String, PromptMeta> loadedPromptMeta = new LinkedHashMap<>();
        LocalDateTime latest = null;
        String latestBy = null;
        if (rows != null) {
            for (SysAgentConfig row : rows) {
                String key = row.getConfigKey();
                if (key == null || key.isBlank() || row.getConfigValue() == null) {
                    continue;
                }
                String value;
                if (key.endsWith(".api-key")) {
                    value = AgentConfigCrypto.decrypt(row.getConfigValue(), secret());
                    if (value == null) {
                        log.warn("Agent 配置 {} 解密失败（JWT 密钥可能已变更），忽略该覆盖项并回退默认值", key);
                        continue;
                    }
                } else {
                    value = row.getConfigValue();
                }
                loaded.put(key, value);
                loadedRows.put(key, row);
                if (row.getUpdatedAt() != null && (latest == null || row.getUpdatedAt().isAfter(latest))) {
                    latest = row.getUpdatedAt();
                    latestBy = row.getUpdatedByName();
                }
                if (key.startsWith(PROMPT_KEY_PREFIX)) {
                    loadedPromptMeta.put(key.substring(PROMPT_KEY_PREFIX.length()),
                            new PromptMeta(formatTime(row.getUpdatedAt()), row.getUpdatedByName()));
                }
            }
        }
        overrides.clear();
        overrides.putAll(loaded);
        rowsByKey.clear();
        rowsByKey.putAll(loadedRows);
        promptMeta.clear();
        promptMeta.putAll(loadedPromptMeta);
        lastUpdatedAt = latest;
        lastUpdatedByName = latestBy;
        applyRuntime();
        log.info("Agent 配置已加载：覆盖项 {} 个（模型/策略/Prompt）", overrides.size());
    }

    private void applyRuntime() {
        String provider = effectiveText("ai.provider", baseline.provider);
        aiProperties.setProvider(PROVIDERS.contains(provider) ? provider : baseline.provider);
        for (String p : PROVIDERS) {
            ProviderBaseline b = baseline.providers.get(p);
            AiProperties.Provider target = providerOf(p);
            target.setBaseUrl(effectiveText(key(p, "base-url"), b.baseUrl));
            target.setApiKey(effectiveText(key(p, "api-key"), b.apiKey));
            target.setChatModel(effectiveText(key(p, "chat-model"), b.chatModel));
            target.setTemperature(effectiveDouble(key(p, "temperature"), b.temperature, 0, 2));
        }

        AiProperties.Embedding embedding = aiProperties.getEmbedding();
        embedding.setBaseUrl(effectiveText("embedding.base-url", baseline.embedding.baseUrl));
        embedding.setApiKey(effectiveText("embedding.api-key", baseline.embedding.apiKey));
        embedding.setModel(effectiveText("embedding.model", baseline.embedding.model));
        embedding.setDimension(baseline.embedding.dimension);

        RetrievalProperties.Rerank rerank = retrievalProperties.getRerank();
        rerank.setEnabled(effectiveBool("rerank.enabled", baseline.rerank.enabled));
        rerank.setBaseUrl(effectiveText("rerank.base-url", baseline.rerank.baseUrl));
        rerank.setApiKey(effectiveText("rerank.api-key", baseline.rerank.apiKey));
        rerank.setModel(effectiveText("rerank.model", baseline.rerank.model));
        rerank.setMaxDocChars(baseline.rerank.maxDocChars);

        guardProperties.setEnabled(effectiveBool("guard.enabled", baseline.guard.enabled));
        guardProperties.setMinRerankScore(effectiveDouble("guard.min-rerank-score", baseline.guard.minRerankScore, 0, 1));
        guardProperties.setMinVectorScore(effectiveDouble("guard.min-vector-score", baseline.guard.minVectorScore, 0, 1));
        guardProperties.setMinBm25Score(effectiveDouble("guard.min-bm25-score", baseline.guard.minBm25Score, 0, 1000));

        retrievalProperties.setRecallSize(effectiveInt("retrieval.recall-size", baseline.retrieval.recallSize, 1, 100));
        retrievalProperties.setRrfK(effectiveInt("retrieval.rrf-k", baseline.retrieval.rrfK, 1, 1000));
        retrievalProperties.setRerankCandidates(effectiveInt("retrieval.rerank-candidates", baseline.retrieval.rerankCandidates, 1, 200));
        retrievalProperties.setDefaultTopK(effectiveInt("retrieval.default-top-k", baseline.retrieval.defaultTopK, 1, 50));

        promptRegistry.clearOverrides();
        for (PromptRegistry.PromptDefinition definition : promptRegistry.definitions()) {
            String text = overrides.get(PROMPT_KEY_PREFIX + definition.key());
            if (text == null) {
                continue;
            }
            String error = promptRegistry.validate(definition.key(), text);
            if (error == null) {
                promptRegistry.putOverride(definition.key(), text);
            } else {
                log.warn("数据库中的提示词 {} 校验失败，已回退默认值: {}", definition.key(), error);
            }
        }
    }

    // ------------------------------------------------------------------
    // 查询视图
    // ------------------------------------------------------------------

    public synchronized Map<String, Object> view() {
        Map<String, Object> root = new LinkedHashMap<>();
        String activeProvider = aiProperties.activeProviderName();
        root.put("provider", activeProvider);

        List<Map<String, Object>> providers = new ArrayList<>();
        for (String p : PROVIDERS) {
            AiProperties.Provider live = providerOf(p);
            ProviderBaseline b = baseline.providers.get(p);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", p);
            item.put("label", PROVIDER_LABELS.get(p));
            item.put("description", PROVIDER_DESCRIPTIONS.get(p));
            item.put("baseUrl", live.getBaseUrl());
            item.put("chatModel", live.getChatModel());
            item.put("temperature", live.getTemperature());
            item.put("apiKey", apiKeyState(key(p, "api-key"), b.apiKey));
            item.put("overridden", anyOverride(key(p, "base-url"), key(p, "api-key"),
                    key(p, "chat-model"), key(p, "temperature")));
            providers.add(item);
        }
        root.put("providers", providers);

        AiProperties.Embedding embedding = aiProperties.getEmbedding();
        Map<String, Object> embeddingView = new LinkedHashMap<>();
        embeddingView.put("baseUrl", embedding.getBaseUrl());
        embeddingView.put("model", embedding.getModel());
        embeddingView.put("dimension", embedding.getDimension());
        embeddingView.put("apiKey", apiKeyState("embedding.api-key", baseline.embedding.apiKey));
        embeddingView.put("overridden", anyOverride("embedding.base-url", "embedding.api-key", "embedding.model"));
        root.put("embedding", embeddingView);

        RetrievalProperties.Rerank rerank = retrievalProperties.getRerank();
        Map<String, Object> rerankView = new LinkedHashMap<>();
        rerankView.put("enabled", rerank.isEnabled());
        rerankView.put("baseUrl", rerank.getBaseUrl());
        rerankView.put("model", rerank.getModel());
        rerankView.put("maxDocChars", rerank.getMaxDocChars());
        rerankView.put("apiKey", apiKeyState("rerank.api-key", baseline.rerank.apiKey));
        rerankView.put("overridden", anyOverride("rerank.enabled", "rerank.base-url", "rerank.api-key", "rerank.model"));
        root.put("rerank", rerankView);

        Map<String, Object> guard = new LinkedHashMap<>();
        guard.put("enabled", guardProperties.isEnabled());
        guard.put("minRerankScore", guardProperties.getMinRerankScore());
        guard.put("minVectorScore", guardProperties.getMinVectorScore());
        guard.put("minBm25Score", guardProperties.getMinBm25Score());
        guard.put("overridden", anyOverride("guard.enabled", "guard.min-rerank-score",
                "guard.min-vector-score", "guard.min-bm25-score"));
        root.put("guard", guard);

        Map<String, Object> retrieval = new LinkedHashMap<>();
        retrieval.put("recallSize", retrievalProperties.getRecallSize());
        retrieval.put("rrfK", retrievalProperties.getRrfK());
        retrieval.put("rerankCandidates", retrievalProperties.getRerankCandidates());
        retrieval.put("defaultTopK", retrievalProperties.getDefaultTopK());
        retrieval.put("overridden", anyOverride("retrieval.recall-size", "retrieval.rrf-k",
                "retrieval.rerank-candidates", "retrieval.default-top-k"));
        root.put("retrieval", retrieval);

        List<Map<String, Object>> prompts = new ArrayList<>();
        int customizedCount = 0;
        for (PromptRegistry.PromptDefinition definition : promptRegistry.definitions()) {
            boolean customized = promptRegistry.isCustomized(definition.key());
            if (customized) {
                customizedCount++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", definition.key());
            item.put("name", definition.name());
            item.put("scene", definition.scene());
            item.put("description", definition.description());
            item.put("placeholders", definition.variables().stream().map(v -> "{{" + v + "}}").toList());
            item.put("text", promptRegistry.effectiveText(definition.key()));
            item.put("defaultText", definition.defaultText());
            item.put("customized", customized);
            PromptMeta meta = customized ? promptMeta.get(definition.key()) : null;
            item.put("updatedAt", meta == null ? null : meta.updatedAt);
            item.put("updatedByName", meta == null ? null : meta.updatedByName);
            prompts.add(item);
        }
        root.put("prompts", prompts);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("activeProvider", activeProvider);
        meta.put("activeModel", aiProperties.activeProvider().getChatModel());
        meta.put("overriddenCount", overrides.size());
        meta.put("promptCustomizedCount", customizedCount);
        meta.put("lastUpdatedAt", formatTime(lastUpdatedAt));
        meta.put("lastUpdatedByName", lastUpdatedByName);
        root.put("meta", meta);
        return root;
    }

    // ------------------------------------------------------------------
    // 模型 / 策略配置保存
    // ------------------------------------------------------------------

    @Transactional
    public synchronized Map<String, Object> updateSettings(Map<String, Object> payload, LoginUser operator) {
        Map<String, Object> body = payload == null ? Map.of() : payload;
        if (body.containsKey("provider")) {
            String provider = lowerText(body.get("provider"));
            if (provider == null || !PROVIDERS.contains(provider)) {
                throw param("模型服务仅支持 deepseek / qwen / ollama");
            }
            syncText("ai.provider", GROUP_MODEL, provider, baseline.provider, operator);
        }

        Map<String, Object> providersMap = asMap(body.get("providers"));
        if (providersMap != null) {
            for (String p : PROVIDERS) {
                if (!providersMap.containsKey(p)) {
                    continue;
                }
                Map<String, Object> pm = asMap(providersMap.get(p));
                if (pm == null) {
                    continue;
                }
                String label = PROVIDER_LABELS.get(p);
                ProviderBaseline b = baseline.providers.get(p);
                if (pm.containsKey("baseUrl")) {
                    String url = validateUrl(requiredText(pm.get("baseUrl"), label + "接口地址"), label + "接口地址");
                    syncText(key(p, "base-url"), GROUP_MODEL, url, stripTrailingSlash(b.baseUrl), operator);
                }
                if (pm.containsKey("chatModel")) {
                    String model = requiredText(pm.get("chatModel"), label + "模型名称");
                    if (model.length() > 100) {
                        throw param(label + "模型名称过长（最多 100 字符）");
                    }
                    syncText(key(p, "chat-model"), GROUP_MODEL, model, b.chatModel, operator);
                }
                if (pm.containsKey("temperature")) {
                    double temperature = readDouble(pm, "temperature", 0, 2, label + "温度");
                    syncNumber(key(p, "temperature"), GROUP_MODEL, temperature, b.temperature, operator);
                }
                applyApiKey(key(p, "api-key"), GROUP_MODEL, readApiKey(pm, label + " API Key"), b.apiKey, operator);
            }
        }

        Map<String, Object> embeddingMap = asMap(body.get("embedding"));
        if (embeddingMap != null) {
            EmbeddingBaseline b = baseline.embedding;
            if (embeddingMap.containsKey("baseUrl")) {
                String url = validateUrl(requiredText(embeddingMap.get("baseUrl"), "向量模型接口地址"), "向量模型接口地址");
                syncText("embedding.base-url", GROUP_MODEL, url, stripTrailingSlash(b.baseUrl), operator);
            }
            if (embeddingMap.containsKey("model")) {
                String model = requiredText(embeddingMap.get("model"), "向量模型名称");
                if (model.length() > 100) {
                    throw param("向量模型名称过长（最多 100 字符）");
                }
                syncText("embedding.model", GROUP_MODEL, model, b.model, operator);
            }
            applyApiKey("embedding.api-key", GROUP_MODEL, readApiKey(embeddingMap, "向量模型 API Key"), b.apiKey, operator);
        }

        Map<String, Object> rerankMap = asMap(body.get("rerank"));
        if (rerankMap != null) {
            RerankBaseline b = baseline.rerank;
            if (rerankMap.containsKey("enabled")) {
                boolean enabled = readBool(rerankMap, "enabled", b.enabled, "重排开关");
                syncBool("rerank.enabled", GROUP_MODEL, enabled, b.enabled, operator);
            }
            if (rerankMap.containsKey("baseUrl")) {
                String url = validateUrl(requiredText(rerankMap.get("baseUrl"), "重排接口地址"), "重排接口地址");
                syncText("rerank.base-url", GROUP_MODEL, url, stripTrailingSlash(b.baseUrl), operator);
            }
            if (rerankMap.containsKey("model")) {
                String model = requiredText(rerankMap.get("model"), "重排模型名称");
                if (model.length() > 100) {
                    throw param("重排模型名称过长（最多 100 字符）");
                }
                syncText("rerank.model", GROUP_MODEL, model, b.model, operator);
            }
            applyApiKey("rerank.api-key", GROUP_MODEL, readApiKey(rerankMap, "重排 API Key"), b.apiKey, operator);
        }

        Map<String, Object> guardMap = asMap(body.get("guard"));
        if (guardMap != null) {
            GuardBaseline b = baseline.guard;
            if (guardMap.containsKey("enabled")) {
                boolean enabled = readBool(guardMap, "enabled", b.enabled, "拒答闸门开关");
                syncBool("guard.enabled", GROUP_GUARD, enabled, b.enabled, operator);
            }
            if (guardMap.containsKey("minRerankScore")) {
                double value = readDouble(guardMap, "minRerankScore", 0, 1, "重排分数阈值");
                syncNumber("guard.min-rerank-score", GROUP_GUARD, value, b.minRerankScore, operator);
            }
            if (guardMap.containsKey("minVectorScore")) {
                double value = readDouble(guardMap, "minVectorScore", 0, 1, "向量相似度阈值");
                syncNumber("guard.min-vector-score", GROUP_GUARD, value, b.minVectorScore, operator);
            }
            if (guardMap.containsKey("minBm25Score")) {
                double value = readDouble(guardMap, "minBm25Score", 0, 1000, "BM25 分数阈值");
                syncNumber("guard.min-bm25-score", GROUP_GUARD, value, b.minBm25Score, operator);
            }
        }

        Map<String, Object> retrievalMap = asMap(body.get("retrieval"));
        if (retrievalMap != null) {
            RetrievalBaseline b = baseline.retrieval;
            if (retrievalMap.containsKey("recallSize")) {
                int value = readInt(retrievalMap, "recallSize", 1, 100, "单路召回条数");
                syncInt("retrieval.recall-size", value, b.recallSize, operator);
            }
            if (retrievalMap.containsKey("rrfK")) {
                int value = readInt(retrievalMap, "rrfK", 1, 1000, "RRF 平滑常数");
                syncInt("retrieval.rrf-k", value, b.rrfK, operator);
            }
            if (retrievalMap.containsKey("rerankCandidates")) {
                int value = readInt(retrievalMap, "rerankCandidates", 1, 200, "重排候选数");
                syncInt("retrieval.rerank-candidates", value, b.rerankCandidates, operator);
            }
            if (retrievalMap.containsKey("defaultTopK")) {
                int value = readInt(retrievalMap, "defaultTopK", 1, 50, "默认返回条数");
                syncInt("retrieval.default-top-k", value, b.defaultTopK, operator);
            }
        }

        reload();
        return view();
    }

    // ------------------------------------------------------------------
    // 提示词保存 / 恢复
    // ------------------------------------------------------------------

    @Transactional
    public synchronized Map<String, Object> updatePrompt(String key, String text, LoginUser operator) {
        if (promptRegistry.definition(key) == null) {
            throw param("未知提示词：" + key);
        }
        String error = promptRegistry.validate(key, text);
        if (error != null) {
            throw param(error);
        }
        String normalized = text.strip();
        String dbKey = PROMPT_KEY_PREFIX + key;
        if (normalized.equals(promptRegistry.defaultText(key))) {
            removeRow(dbKey);
        } else {
            upsert(dbKey, GROUP_PROMPT, normalized, operator);
        }
        reload();
        return view();
    }

    @Transactional
    public synchronized Map<String, Object> resetPrompt(String key, LoginUser operator) {
        PromptRegistry.PromptDefinition definition = promptRegistry.definition(key);
        if (definition == null) {
            throw param("未知提示词：" + key);
        }
        removeRow(PROMPT_KEY_PREFIX + key);
        reload();
        return view();
    }

    @Transactional
    public synchronized Map<String, Object> resetOverrides(LoginUser operator) {
        for (SysAgentConfig row : new ArrayList<>(rowsByKey.values())) {
            if (row.getId() != null) {
                configMapper.deleteById(row.getId());
            }
        }
        reload();
        return view();
    }

    // ------------------------------------------------------------------
    // 连通性测试
    // ------------------------------------------------------------------

    public Map<String, Object> testConnection(String target) {
        String normalized = target == null ? "" : target.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "chat" -> testChat();
            case "embedding" -> testEmbedding();
            case "rerank" -> testRerank();
            default -> throw param("测试目标仅支持 chat / embedding / rerank");
        };
    }

    private Map<String, Object> testChat() {
        long start = System.currentTimeMillis();
        try {
            AiProperties.Provider provider = aiProperties.activeProvider();
            String label = PROVIDER_LABELS.getOrDefault(aiProperties.activeProviderName(), "对话模型");
            if (isBlank(provider.getBaseUrl()) || isBlank(provider.getChatModel())) {
                return testResult("chat", false, elapsed(start), label + "配置不完整，请先填写接口地址与模型名称");
            }
            if (isBlank(provider.getApiKey())) {
                return testResult("chat", false, elapsed(start), label + "未配置 API Key");
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", provider.getChatModel());
            body.put("messages", List.of(Map.of("role", "user", "content", "请只回复：连接正常")));
            body.put("max_tokens", 16);
            body.put("temperature", 0);
            JsonNode root = postJson(joinUrl(provider.getBaseUrl(), "/chat/completions"), provider.getApiKey(), body);
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            int tokens = root.path("usage").path("total_tokens").asInt(0);
            String message = label + " 连接正常" + (content.isBlank() ? "" : "，响应：" + truncate(content.replaceAll("\\s+", " ").trim(), 30))
                    + (tokens > 0 ? "（消耗 " + tokens + " tokens）" : "");
            return testResult("chat", true, elapsed(start), message);
        } catch (Exception e) {
            return failure("chat", start, e);
        }
    }

    private Map<String, Object> testEmbedding() {
        long start = System.currentTimeMillis();
        try {
            AiProperties.Embedding embedding = aiProperties.getEmbedding();
            if (isBlank(embedding.getBaseUrl()) || isBlank(embedding.getModel())) {
                return testResult("embedding", false, elapsed(start), "向量模型配置不完整，请先填写接口地址与模型名称");
            }
            if (isBlank(embedding.getApiKey())) {
                return testResult("embedding", false, elapsed(start), "向量模型未配置 API Key");
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", embedding.getModel());
            body.put("input", "连接测试");
            body.put("dimensions", embedding.getDimension());
            JsonNode root = postJson(joinUrl(embedding.getBaseUrl(), "/embeddings"), embedding.getApiKey(), body);
            JsonNode vector = root.path("data").path(0).path("embedding");
            if (!vector.isArray() || vector.isEmpty()) {
                return testResult("embedding", false, elapsed(start), "向量模型响应缺少 embedding 数据");
            }
            int actual = vector.size();
            if (actual != embedding.getDimension()) {
                return testResult("embedding", false, elapsed(start),
                        "服务可用，但返回 " + actual + " 维向量，与系统配置的 " + embedding.getDimension()
                                + " 维不一致；请更换支持该维度的模型，或同步重建向量表后再切换");
            }
            return testResult("embedding", true, elapsed(start),
                    "向量模型连接正常，返回 " + actual + " 维向量，与向量表一致");
        } catch (Exception e) {
            return failure("embedding", start, e);
        }
    }

    private Map<String, Object> testRerank() {
        long start = System.currentTimeMillis();
        try {
            RetrievalProperties.Rerank rerank = retrievalProperties.getRerank();
            if (isBlank(rerank.getBaseUrl()) || isBlank(rerank.getModel())) {
                return testResult("rerank", false, elapsed(start), "重排配置不完整，请先填写接口地址与模型名称");
            }
            if (isBlank(rerank.getApiKey())) {
                return testResult("rerank", false, elapsed(start), "重排未配置 API Key");
            }
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("return_documents", false);
            parameters.put("top_n", 2);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", rerank.getModel());
            body.put("input", Map.of(
                    "query", "国家助学金申请条件",
                    "documents", List.of(
                            "国家助学金用于资助家庭经济困难的全日制本科在校生，按困难等级分档发放。",
                            "图书馆开放时间为每日八点至二十二点。")));
            body.put("parameters", parameters);
            JsonNode root = postJson(rerank.getBaseUrl(), rerank.getApiKey(), body);
            JsonNode results = root.path("output").path("results");
            if (!results.isArray() || results.isEmpty()) {
                return testResult("rerank", false, elapsed(start), "重排服务响应缺少 results 数据");
            }
            double topScore = results.path(0).path("relevance_score").asDouble(-1);
            String suffix = topScore >= 0 ? String.format("，top1 相关性 %.4f", topScore) : "";
            return testResult("rerank", true, elapsed(start), "重排服务连接正常，返回 " + results.size() + " 条结果" + suffix);
        } catch (Exception e) {
            return failure("rerank", start, e);
        }
    }

    private JsonNode postJson(String url, String apiKey, Object body) throws Exception {
        String raw = restClient.post()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("服务返回空响应");
        }
        return objectMapper.readTree(raw);
    }

    private Map<String, Object> failure(String target, long start, Exception e) {
        String message;
        if (e instanceof RestClientResponseException response) {
            String body = truncate(response.getResponseBodyAsString().replaceAll("\\s+", " ").trim(), 200);
            message = "服务返回 HTTP " + response.getStatusCode().value() + (body.isBlank() ? "" : "：" + body);
        } else if (e instanceof ResourceAccessException) {
            message = "连接超时或网络不可达，请检查接口地址与服务器网络";
        } else {
            message = truncate(String.valueOf(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), 200);
        }
        return testResult(target, false, elapsed(start), message);
    }

    private Map<String, Object> testResult(String target, boolean ok, long latencyMs, String message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("target", target);
        result.put("ok", ok);
        result.put("latencyMs", latencyMs);
        result.put("message", message);
        return result;
    }

    // ------------------------------------------------------------------
    // 数据库写入辅助
    // ------------------------------------------------------------------

    private void applyApiKey(String key, String group, ApiKeyInput input, String baselineValue, LoginUser operator) {
        if (input == null) {
            return;
        }
        if (input.clear) {
            removeRow(key);
            return;
        }
        if (input.value == null) {
            return;
        }
        String base = baselineValue == null ? "" : baselineValue.trim();
        if (input.value.equals(base)) {
            removeRow(key);
        } else {
            upsert(key, group, input.value, operator);
        }
    }

    private void syncText(String key, String group, String value, String baselineValue, LoginUser operator) {
        String normalized = value == null ? "" : value.trim();
        String base = baselineValue == null ? "" : baselineValue.trim();
        if (normalized.equals(base)) {
            removeRow(key);
        } else {
            upsert(key, group, normalized, operator);
        }
    }

    private void syncNumber(String key, String group, double value, double baselineValue, LoginUser operator) {
        if (Double.compare(value, baselineValue) == 0) {
            removeRow(key);
        } else {
            upsert(key, group, BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(), operator);
        }
    }

    private void syncBool(String key, String group, boolean value, boolean baselineValue, LoginUser operator) {
        syncText(key, group, String.valueOf(value), String.valueOf(baselineValue), operator);
    }

    private void syncInt(String key, int value, int baselineValue, LoginUser operator) {
        syncText(key, GROUP_RETRIEVAL, String.valueOf(value), String.valueOf(baselineValue), operator);
    }

    private void upsert(String key, String group, String value, LoginUser operator) {
        String stored = key.endsWith(".api-key") ? AgentConfigCrypto.encrypt(value, secret()) : value;
        LocalDateTime now = LocalDateTime.now();
        SysAgentConfig existing = rowsByKey.get(key);
        if (existing == null) {
            SysAgentConfig row = new SysAgentConfig();
            row.setConfigKey(key);
            row.setConfigValue(stored);
            row.setConfigGroup(group);
            row.setDescription(describe(key));
            row.setUpdatedBy(operator == null ? null : operator.getId());
            row.setUpdatedByName(operator == null ? null : operator.getRealName());
            row.setUpdatedAt(now);
            configMapper.insert(row);
            rowsByKey.put(key, row);
        } else {
            existing.setConfigValue(stored);
            existing.setConfigGroup(group);
            existing.setDescription(describe(key));
            existing.setUpdatedBy(operator == null ? null : operator.getId());
            existing.setUpdatedByName(operator == null ? null : operator.getRealName());
            existing.setUpdatedAt(now);
            configMapper.updateById(existing);
        }
    }

    private void removeRow(String key) {
        SysAgentConfig existing = rowsByKey.remove(key);
        if (existing != null && existing.getId() != null) {
            configMapper.deleteById(existing.getId());
        }
    }

    // ------------------------------------------------------------------
    // 读取辅助
    // ------------------------------------------------------------------

    private Map<String, Object> apiKeyState(String key, String baselineKey) {
        String override = overrides.get(key);
        boolean overridden = override != null && !override.isBlank();
        String env = baselineKey == null ? "" : baselineKey.trim();
        String effective = overridden ? override : env;
        boolean hasKey = !effective.isBlank();
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("hasKey", hasKey);
        state.put("masked", hasKey ? maskKey(effective) : "");
        state.put("source", overridden ? "db" : (hasKey ? "env" : "none"));
        state.put("overridden", overridden);
        return state;
    }

    static String maskKey(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        if (key.length() <= 8) {
            return "****";
        }
        return key.substring(0, 3) + "****" + key.substring(key.length() - 4);
    }

    private boolean anyOverride(String... keys) {
        for (String key : keys) {
            if (overrides.containsKey(key)) {
                return true;
            }
        }
        return false;
    }

    private String effectiveText(String key, String fallback) {
        String value = overrides.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private int effectiveInt(String key, int fallback, int min, int max) {
        String value = overrides.get(key);
        if (value == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed >= min && parsed <= max ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private double effectiveDouble(String key, double fallback, double min, double max) {
        String value = overrides.get(key);
        if (value == null) {
            return fallback;
        }
        try {
            double parsed = Double.parseDouble(value.trim());
            return !Double.isNaN(parsed) && !Double.isInfinite(parsed) && parsed >= min && parsed <= max ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private boolean effectiveBool(String key, boolean fallback) {
        String value = overrides.get(key);
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        return fallback;
    }

    private String secret() {
        return jwtProperties == null ? "" : jwtProperties.getSecret();
    }

    private AiProperties.Provider providerOf(String code) {
        return switch (code) {
            case "qwen" -> aiProperties.getQwen();
            case "ollama" -> aiProperties.getOllama();
            default -> aiProperties.getDeepseek();
        };
    }

    private static String key(String provider, String field) {
        return "ai." + provider + "." + field;
    }

    private static String describe(String key) {
        if (key.startsWith("prompt.")) {
            return "自定义提示词";
        }
        if (key.endsWith(".api-key")) {
            return "API Key（加密存储）";
        }
        if (key.startsWith("ai.") || key.startsWith("embedding.") || key.startsWith("rerank.")) {
            return "模型接入配置";
        }
        if (key.startsWith("guard.")) {
            return "拒答闸门阈值";
        }
        if (key.startsWith("retrieval.")) {
            return "混合检索参数";
        }
        return "Agent 运行配置";
    }

    // ------------------------------------------------------------------
    // 入参解析与校验
    // ------------------------------------------------------------------

    private ApiKeyInput readApiKey(Map<String, Object> map, String label) {
        if (map == null || (!map.containsKey("apiKey") && !map.containsKey("clearApiKey"))) {
            return null;
        }
        ApiKeyInput input = new ApiKeyInput();
        String value = str(map.get("apiKey"));
        if (value != null && !value.isEmpty()) {
            if (value.length() > 512) {
                throw param(label + "过长（最多 512 字符）");
            }
            if (value.matches("(?s).*\\s.*")) {
                throw param(label + "不能包含空格或换行");
            }
            input.value = value;
        }
        input.clear = readBool(map, "clearApiKey", false, label + "清除标记");
        if (input.value != null && input.clear) {
            throw param("不能同时填写并清除" + label);
        }
        return input;
    }

    private String requiredText(Object raw, String label) {
        String text = str(raw);
        if (text == null || text.isEmpty()) {
            throw param(label + "不能为空");
        }
        if (text.length() > 300) {
            throw param(label + "过长（最多 300 字）");
        }
        return text;
    }

    private String validateUrl(String url, String label) {
        String normalized = stripTrailingSlash(url);
        if (!normalized.matches("(?i)^https?://[^\\s]+$")) {
            throw param(label + "需以 http:// 或 https:// 开头，且不能包含空格");
        }
        return normalized;
    }

    private double readDouble(Map<String, Object> map, String field, double min, double max, String label) {
        Object raw = map.get(field);
        if (raw == null) {
            throw param(label + "不能为空");
        }
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else {
            try {
                value = Double.parseDouble(String.valueOf(raw).trim());
            } catch (NumberFormatException e) {
                throw param(label + "必须为数字");
            }
        }
        if (Double.isNaN(value) || Double.isInfinite(value) || value < min || value > max) {
            throw param(label + "需在 " + min + " ~ " + max + " 之间");
        }
        return value;
    }

    private int readInt(Map<String, Object> map, String field, int min, int max, String label) {
        Object raw = map.get(field);
        if (raw == null) {
            throw param(label + "不能为空");
        }
        int value;
        if (raw instanceof Number number) {
            double d = number.doubleValue();
            if (d != Math.rint(d)) {
                throw param(label + "必须为整数");
            }
            value = (int) d;
        } else {
            try {
                value = Integer.parseInt(String.valueOf(raw).trim());
            } catch (NumberFormatException e) {
                throw param(label + "必须为整数");
            }
        }
        if (value < min || value > max) {
            throw param(label + "需在 " + min + " ~ " + max + " 之间");
        }
        return value;
    }

    private boolean readBool(Map<String, Object> map, String field, boolean current, String label) {
        if (!map.containsKey(field)) {
            return current;
        }
        Object raw = map.get(field);
        if (raw == null) {
            return current;
        }
        if (raw instanceof Boolean bool) {
            return bool;
        }
        String text = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(text) || "1".equals(text)) {
            return true;
        }
        if ("false".equals(text) || "0".equals(text)) {
            return false;
        }
        throw param(label + "必须为布尔值");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }

    private static String lowerText(Object value) {
        String text = str(value);
        return text == null || text.isEmpty() ? null : text.toLowerCase(Locale.ROOT);
    }

    private static String stripTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        String result = url.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String joinUrl(String baseUrl, String path) {
        return stripTrailingSlash(baseUrl) + path;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static long elapsed(long start) {
        return Math.max(System.currentTimeMillis() - start, 1);
    }

    private static String formatTime(LocalDateTime time) {
        return time == null ? null : TIME_FORMAT.format(time);
    }

    private static BusinessException param(String message) {
        return new BusinessException(ErrorCode.PARAM_ERROR, message);
    }

    private record ProviderBaseline(String baseUrl, String apiKey, String chatModel, double temperature) {
    }

    private record EmbeddingBaseline(String baseUrl, String apiKey, String model, int dimension) {
    }

    private record RerankBaseline(boolean enabled, String baseUrl, String apiKey, String model, int maxDocChars) {
    }

    private record GuardBaseline(boolean enabled, double minRerankScore, double minVectorScore, double minBm25Score) {
    }

    private record RetrievalBaseline(int recallSize, int rrfK, int rerankCandidates, int defaultTopK) {
    }

    private record PromptMeta(String updatedAt, String updatedByName) {
    }

    private static final class ApiKeyInput {
        private String value;
        private boolean clear;
    }

    private static final class Baseline {
        private String provider;
        private final Map<String, ProviderBaseline> providers = new LinkedHashMap<>();
        private EmbeddingBaseline embedding;
        private RerankBaseline rerank;
        private GuardBaseline guard;
        private RetrievalBaseline retrieval;
    }

    private void captureBaseline() {
        baseline.provider = aiProperties.activeProviderName();
        for (String p : PROVIDERS) {
            AiProperties.Provider live = providerOf(p);
            double temperature = live.getTemperature() == null ? 0.2 : live.getTemperature();
            baseline.providers.put(p, new ProviderBaseline(
                    nullToEmpty(live.getBaseUrl()), nullToEmpty(live.getApiKey()),
                    nullToEmpty(live.getChatModel()), temperature));
        }
        AiProperties.Embedding embedding = aiProperties.getEmbedding();
        baseline.embedding = new EmbeddingBaseline(
                nullToEmpty(embedding.getBaseUrl()), nullToEmpty(embedding.getApiKey()),
                nullToEmpty(embedding.getModel()), embedding.getDimension());
        RetrievalProperties.Rerank rerank = retrievalProperties.getRerank();
        baseline.rerank = new RerankBaseline(rerank.isEnabled(),
                nullToEmpty(rerank.getBaseUrl()), nullToEmpty(rerank.getApiKey()),
                nullToEmpty(rerank.getModel()), rerank.getMaxDocChars());
        baseline.guard = new GuardBaseline(guardProperties.isEnabled(),
                guardProperties.getMinRerankScore(), guardProperties.getMinVectorScore(),
                guardProperties.getMinBm25Score());
        baseline.retrieval = new RetrievalBaseline(retrievalProperties.getRecallSize(),
                retrievalProperties.getRrfK(), retrievalProperties.getRerankCandidates(),
                retrievalProperties.getDefaultTopK());
    }

    private static String nullToEmpty(String value) {
        return Objects.requireNonNullElse(value, "");
    }
}
