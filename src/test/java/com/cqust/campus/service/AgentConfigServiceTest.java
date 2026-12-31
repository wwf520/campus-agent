package com.cqust.campus.service;

import com.cqust.campus.ai.AiProperties;
import com.cqust.campus.ai.config.AgentConfigCrypto;
import com.cqust.campus.ai.config.PromptRegistry;
import com.cqust.campus.ai.guard.GuardProperties;
import com.cqust.campus.ai.retrieval.RetrievalProperties;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.SysAgentConfig;
import com.cqust.campus.mapper.SysAgentConfigMapper;
import com.cqust.campus.security.JwtProperties;
import com.cqust.campus.security.LoginUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.OutputStream;
import java.io.Serializable;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理端 Agent 配置：运行时覆盖、API Key 加密与掩码、提示词校验、重置与连通性测试。
 */
@ExtendWith(MockitoExtension.class)
class AgentConfigServiceTest {

    private static final String SECRET = "unit-test-jwt-secret-0123456789abcdef";
    private static final String ENV_QWEN_KEY = "env-qwen-key-abcdefgh";
    private static final String ENV_DEEPSEEK_KEY = "env-deepseek-key-123456";
    private static final String ENV_EMBEDDING_KEY = "env-dashscope-key-9999";

    @Mock
    private SysAgentConfigMapper mapper;

    private final Map<Long, SysAgentConfig> table = new LinkedHashMap<>();
    private final AtomicLong idSeq = new AtomicLong(1);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private AiProperties ai;
    private RetrievalProperties retrieval;
    private GuardProperties guard;
    private PromptRegistry registry;
    private JwtProperties jwt;
    private AgentConfigService service;
    private LoginUser admin;

    @BeforeEach
    void setUp() {
        table.clear();
        ai = new AiProperties();
        ai.setProvider("deepseek");
        ai.getDeepseek().setBaseUrl("https://api.deepseek.com/v1");
        ai.getDeepseek().setApiKey(ENV_DEEPSEEK_KEY);
        ai.getDeepseek().setChatModel("deepseek-chat");
        ai.getDeepseek().setTemperature(0.2);
        ai.getQwen().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        ai.getQwen().setApiKey(ENV_QWEN_KEY);
        ai.getQwen().setChatModel("qwen-plus");
        ai.getQwen().setTemperature(0.2);
        ai.getOllama().setBaseUrl("http://localhost:11434/v1");
        ai.getOllama().setApiKey("ollama");
        ai.getOllama().setChatModel("qwen2.5:7b");
        ai.getOllama().setTemperature(0.2);
        ai.getEmbedding().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        ai.getEmbedding().setApiKey(ENV_EMBEDDING_KEY);
        ai.getEmbedding().setModel("text-embedding-v4");
        ai.getEmbedding().setDimension(1024);

        retrieval = new RetrievalProperties();
        guard = new GuardProperties();
        registry = new PromptRegistry();
        jwt = new JwtProperties();
        jwt.setSecret(SECRET);
        admin = LoginUser.builder().id(1L).username("ADMIN001").realName("系统管理员").build();

        lenient().when(mapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(table.values()));
        lenient().when(mapper.insert(any(SysAgentConfig.class))).thenAnswer(inv -> {
            SysAgentConfig row = inv.getArgument(0);
            if (row.getId() == null) {
                row.setId(idSeq.getAndIncrement());
            }
            table.put(row.getId(), row);
            return 1;
        });
        lenient().when(mapper.updateById(any(SysAgentConfig.class))).thenAnswer(inv -> {
            SysAgentConfig row = inv.getArgument(0);
            table.put(row.getId(), row);
            return 1;
        });
        lenient().when(mapper.deleteById(any(Serializable.class))).thenAnswer(inv -> {
            table.remove(inv.getArgument(0));
            return 1;
        });

        service = newService();
        service.init();
    }

    private AgentConfigService newService() {
        return new AgentConfigService(mapper, ai, retrieval, guard, registry, jwt, objectMapper);
    }

    // ------------------------------------------------------------------

    @Test
    void exposesDefaultsWithMaskedKeysAndAllPrompts() throws Exception {
        Map<String, Object> view = service.view();
        assertEquals("deepseek", view.get("provider"));
        assertEquals(3, list(view.get("providers")).size());

        Map<String, Object> deepseek = providerView(view, "deepseek");
        assertEquals("DeepSeek", deepseek.get("label"));
        assertEquals("deepseek-chat", deepseek.get("chatModel"));
        assertEquals(Boolean.FALSE, deepseek.get("overridden"));
        Map<String, Object> key = map(deepseek.get("apiKey"));
        assertEquals(Boolean.TRUE, key.get("hasKey"));
        assertEquals("env", key.get("source"));
        assertEquals("env****3456", key.get("masked"));

        List<Map<String, Object>> prompts = list(view.get("prompts"));
        assertEquals(7, prompts.size());
        Map<String, Object> chatPrompt = promptView(view, "chat.system");
        assertEquals(Boolean.FALSE, chatPrompt.get("customized"));
        assertTrue(String.valueOf(chatPrompt.get("text")).contains("{{knowledge}}"));
        assertEquals(List.of("{{knowledge}}"), chatPrompt.get("placeholders"));

        Map<String, Object> meta = map(view.get("meta"));
        assertEquals("deepseek", meta.get("activeProvider"));
        assertEquals("deepseek-chat", meta.get("activeModel"));
        assertEquals(0, meta.get("overriddenCount"));
        assertEquals(0, meta.get("promptCustomizedCount"));

        String json = objectMapper.writeValueAsString(view);
        assertFalse(json.contains(ENV_DEEPSEEK_KEY));
        assertFalse(json.contains(ENV_QWEN_KEY));
        assertFalse(json.contains(ENV_EMBEDDING_KEY));
    }

    @Test
    void updatesSettingsEncryptsKeyAndAppliesImmediately() throws Exception {
        Map<String, Object> qwen = new LinkedHashMap<>();
        qwen.put("baseUrl", "https://dashscope.aliyuncs.com/compatible-mode/v1/");
        qwen.put("chatModel", "qwen-max");
        qwen.put("temperature", 0.5);
        qwen.put("apiKey", "sk-new-qwen-secret-1234");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", "qwen");
        payload.put("providers", Map.of("qwen", qwen));

        Map<String, Object> view = service.updateSettings(payload, admin);

        assertEquals("qwen", ai.getProvider());
        assertEquals("qwen", ai.activeProviderName());
        assertEquals("qwen-max", ai.getQwen().getChatModel());
        assertEquals(0.5, ai.getQwen().getTemperature());
        assertEquals("sk-new-qwen-secret-1234", ai.getQwen().getApiKey());
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", ai.getQwen().getBaseUrl());

        SysAgentConfig keyRow = rowByKey("ai.qwen.api-key");
        assertNotNull(keyRow);
        assertTrue(keyRow.getConfigValue().startsWith(AgentConfigCrypto.PREFIX));
        assertFalse(keyRow.getConfigValue().contains("sk-new-qwen-secret-1234"));
        assertEquals("系统管理员", keyRow.getUpdatedByName());
        assertNull(rowByKey("ai.qwen.base-url"), "与默认一致的字段不应产生覆盖项");

        assertEquals("qwen", view.get("provider"));
        Map<String, Object> qwenView = providerView(view, "qwen");
        assertEquals("qwen-max", qwenView.get("chatModel"));
        assertEquals(Boolean.TRUE, qwenView.get("overridden"));
        Map<String, Object> keyView = map(qwenView.get("apiKey"));
        assertEquals("db", keyView.get("source"));
        assertEquals("sk-****1234", keyView.get("masked"));
        assertEquals(Boolean.TRUE, keyView.get("overridden"));
        Map<String, Object> meta = map(view.get("meta"));
        assertEquals("qwen-max", meta.get("activeModel"));
        assertEquals(4, meta.get("overriddenCount"));

        String json = objectMapper.writeValueAsString(view);
        assertFalse(json.contains("sk-new-qwen-secret-1234"));
    }

    @Test
    void clearingApiKeyRevertsToEnvironmentDefault() {
        Map<String, Object> set = new LinkedHashMap<>();
        set.put("apiKey", "sk-override-key-0001");
        set.put("chatModel", "qwen-max");
        service.updateSettings(Map.of("providers", Map.of("qwen", set)), admin);
        assertEquals("sk-override-key-0001", ai.getQwen().getApiKey());

        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("clearApiKey", true);
        Map<String, Object> view = service.updateSettings(
                Map.of("providers", Map.of("qwen", clear)), admin);

        assertEquals(ENV_QWEN_KEY, ai.getQwen().getApiKey());
        assertNull(rowByKey("ai.qwen.api-key"));
        assertNotNull(rowByKey("ai.qwen.chat-model"), "未提交的字段覆盖项应保持不变");
        Map<String, Object> keyView = map(providerView(view, "qwen").get("apiKey"));
        assertEquals("env", keyView.get("source"));
        assertEquals(Boolean.TRUE, keyView.get("hasKey"));
    }

    @Test
    void rejectsInvalidSettings() {
        assertMessage(() -> service.updateSettings(Map.of("provider", "openai"), admin), "deepseek");

        assertMessage(() -> service.updateSettings(
                Map.of("providers", Map.of("qwen", Map.of("temperature", 3))), admin), "温度");

        assertMessage(() -> service.updateSettings(
                Map.of("providers", Map.of("qwen", Map.of("baseUrl", "ftp://bad"))), admin), "http");

        assertMessage(() -> service.updateSettings(
                Map.of("providers", Map.of("qwen", Map.of("apiKey", "sk bad key"))), admin), "空格");

        assertMessage(() -> service.updateSettings(
                Map.of("providers", Map.of("qwen", Map.of("apiKey", "sk-ok-123", "clearApiKey", true))), admin), "不能同时");

        assertMessage(() -> service.updateSettings(
                Map.of("guard", Map.of("minVectorScore", 1.5)), admin), "阈值");

        assertMessage(() -> service.updateSettings(
                Map.of("retrieval", Map.of("defaultTopK", 0)), admin), "默认返回条数");

        assertMessage(() -> service.updateSettings(
                Map.of("retrieval", Map.of("recallSize", 2.5)), admin), "整数");
    }

    @Test
    void savesGuardAndRetrievalStrategy() {
        Map<String, Object> guardPayload = new LinkedHashMap<>();
        guardPayload.put("enabled", false);
        guardPayload.put("minRerankScore", 0.12);
        guardPayload.put("minVectorScore", 0.35);
        guardPayload.put("minBm25Score", 4.5);
        Map<String, Object> retrievalPayload = new LinkedHashMap<>();
        retrievalPayload.put("recallSize", 30);
        retrievalPayload.put("rrfK", 60);
        retrievalPayload.put("rerankCandidates", 15);
        retrievalPayload.put("defaultTopK", 6);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("guard", guardPayload);
        payload.put("retrieval", retrievalPayload);

        Map<String, Object> view = service.updateSettings(payload, admin);

        assertFalse(guard.isEnabled());
        assertEquals(0.12, guard.getMinRerankScore());
        assertEquals(4.5, guard.getMinBm25Score());
        assertEquals(30, retrieval.getRecallSize());
        assertEquals(15, retrieval.getRerankCandidates());
        assertEquals(6, retrieval.getDefaultTopK());
        // 与默认一致的项不落覆盖行
        assertNull(rowByKey("guard.min-vector-score"));
        assertNull(rowByKey("retrieval.rrf-k"));
        assertNotNull(rowByKey("guard.enabled"));
        assertNotNull(rowByKey("retrieval.recall-size"));
        Map<String, Object> guardView = map(view.get("guard"));
        assertEquals(Boolean.TRUE, guardView.get("overridden"));
        assertEquals(0.12, guardView.get("minRerankScore"));
        Map<String, Object> retrievalView = map(view.get("retrieval"));
        assertEquals(30, retrievalView.get("recallSize"));
    }

    @Test
    void validatesAndSavesPromptThenRendersOverride() {
        assertMessage(() -> service.updatePrompt("chat.system", "没有占位符", admin), "{{knowledge}}");
        assertMessage(() -> service.updatePrompt("chat.refusal", "请联系 {{teacher}}", admin), "不支持的占位符");
        assertMessage(() -> service.updatePrompt("chat.refusal", "  ", admin), "不能为空");
        assertMessage(() -> service.updatePrompt("unknown.prompt", "x", admin), "未知提示词");

        Map<String, Object> view = service.updatePrompt("chat.system", "自定义系统提示：《{{knowledge}}》\n", admin);

        assertEquals("自定义系统提示：《{{knowledge}}》", registry.effectiveText("chat.system"));
        assertEquals("自定义系统提示：《条款A》", registry.render("chat.system", Map.of("knowledge", "条款A")));
        SysAgentConfig row = rowByKey("prompt.chat.system");
        assertNotNull(row);
        assertEquals("自定义系统提示：《{{knowledge}}》", row.getConfigValue());
        assertFalse(row.getConfigValue().startsWith(AgentConfigCrypto.PREFIX), "提示词不应被加密");

        Map<String, Object> prompt = promptView(view, "chat.system");
        assertEquals(Boolean.TRUE, prompt.get("customized"));
        assertNotNull(prompt.get("updatedAt"));
        assertEquals("系统管理员", prompt.get("updatedByName"));
        Map<String, Object> meta = map(view.get("meta"));
        assertEquals(1, meta.get("promptCustomizedCount"));
        assertEquals(1, meta.get("overriddenCount"));

        // 保存与内置默认一致的内容时自动取消自定义
        Map<String, Object> resetView = service.updatePrompt("chat.system",
                registry.defaultText("chat.system") + "\n", admin);
        assertNull(rowByKey("prompt.chat.system"));
        assertFalse(registry.isCustomized("chat.system"));
        assertEquals(Boolean.FALSE, promptView(resetView, "chat.system").get("customized"));
    }

    @Test
    void resetsSinglePromptAndAllOverrides() {
        service.updatePrompt("chat.refusal", "请咨询辅导员或学生资助中心。", admin);
        Map<String, Object> qwen = new LinkedHashMap<>();
        qwen.put("chatModel", "qwen-max");
        qwen.put("apiKey", "sk-temp-key-4321");
        service.updateSettings(Map.of("providers", Map.of("qwen", qwen)), admin);
        assertEquals(3, table.size());

        Map<String, Object> afterPromptReset = service.resetPrompt("chat.refusal", admin);
        assertNull(rowByKey("prompt.chat.refusal"));
        assertTrue(registry.effectiveText("chat.refusal").startsWith("未找到明确依据"));
        assertEquals(2, map(afterPromptReset.get("meta")).get("overriddenCount"));

        Map<String, Object> afterAll = service.resetOverrides(admin);
        assertTrue(table.isEmpty());
        assertEquals("deepseek", ai.getProvider());
        assertEquals("qwen-plus", ai.getQwen().getChatModel());
        assertEquals(ENV_QWEN_KEY, ai.getQwen().getApiKey());
        assertFalse(registry.isCustomized("chat.refusal"));
        Map<String, Object> meta = map(afterAll.get("meta"));
        assertEquals(0, meta.get("overriddenCount"));
        assertEquals(0, meta.get("promptCustomizedCount"));
        assertEquals("deepseek-chat", meta.get("activeModel"));
    }

    @Test
    void loadsExistingOverridesOnInitAndSkipsCorruptedKey() throws Exception {
        table.clear();
        putRow("ai.provider", "qwen", "model", null);
        putRow("ai.qwen.chat-model", "qwen-turbo", "model", null);
        putRow("ai.qwen.api-key", AgentConfigCrypto.encrypt("sk-persisted-key-5678", SECRET), "model", null);
        putRow("embedding.api-key", "enc:v1:AAAA", "model", "损坏密文");
        putRow("retrieval.default-top-k", "8", "retrieval", null);
        putRow("guard.min-vector-score", "0.4", "guard", null);
        putRow("prompt.chat.refusal", "请咨询辅导员。", "prompt", null);

        AiProperties freshAi = new AiProperties();
        freshAi.setProvider("deepseek");
        freshAi.getDeepseek().setBaseUrl("https://api.deepseek.com/v1");
        freshAi.getDeepseek().setApiKey(ENV_DEEPSEEK_KEY);
        freshAi.getDeepseek().setChatModel("deepseek-chat");
        freshAi.getQwen().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        freshAi.getQwen().setApiKey(ENV_QWEN_KEY);
        freshAi.getQwen().setChatModel("qwen-plus");
        freshAi.getEmbedding().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        freshAi.getEmbedding().setApiKey(ENV_EMBEDDING_KEY);
        freshAi.getEmbedding().setModel("text-embedding-v4");
        RetrievalProperties freshRetrieval = new RetrievalProperties();
        GuardProperties freshGuard = new GuardProperties();
        PromptRegistry freshRegistry = new PromptRegistry();
        AgentConfigService fresh = new AgentConfigService(mapper, freshAi, freshRetrieval,
                freshGuard, freshRegistry, jwt, objectMapper);
        fresh.init();

        assertEquals("qwen", freshAi.getProvider());
        assertEquals("qwen-turbo", freshAi.getQwen().getChatModel());
        assertEquals("sk-persisted-key-5678", freshAi.getQwen().getApiKey());
        assertEquals(ENV_EMBEDDING_KEY, freshAi.getEmbedding().getApiKey());
        assertEquals(8, freshRetrieval.getDefaultTopK());
        assertEquals(0.4, freshGuard.getMinVectorScore());
        assertEquals("请咨询辅导员。", freshRegistry.effectiveText("chat.refusal"));

        Map<String, Object> view = fresh.view();
        Map<String, Object> qwenKey = map(providerView(view, "qwen").get("apiKey"));
        assertEquals("db", qwenKey.get("source"));
        assertEquals("sk-****5678", qwenKey.get("masked"));
        assertEquals(Boolean.TRUE, promptView(view, "chat.refusal").get("customized"));
        String json = objectMapper.writeValueAsString(view);
        assertFalse(json.contains("sk-persisted-key-5678"));
    }

    @Test
    void connectionTestReportsChatSuccessEmbeddingMismatchAndUnknownTarget() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"连接正常\"}}],\"usage\":{\"total_tokens\":7}}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.createContext("/embeddings", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{\"data\":[{\"embedding\":[0.1,0.2]}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            AiProperties localAi = new AiProperties();
            localAi.setProvider("deepseek");
            localAi.getDeepseek().setBaseUrl(base);
            localAi.getDeepseek().setApiKey("sk-local-test");
            localAi.getDeepseek().setChatModel("local-model");
            localAi.getEmbedding().setBaseUrl(base);
            localAi.getEmbedding().setApiKey("sk-local-test");
            localAi.getEmbedding().setModel("local-embedding");
            localAi.getEmbedding().setDimension(1024);
            AgentConfigService local = new AgentConfigService(mapper, localAi,
                    new RetrievalProperties(), new GuardProperties(), new PromptRegistry(), jwt, objectMapper);
            local.init();

            Map<String, Object> chat = local.testConnection("chat");
            assertEquals(Boolean.TRUE, chat.get("ok"));
            String chatMessage = String.valueOf(chat.get("message"));
            assertTrue(chatMessage.contains("DeepSeek 连接正常"));
            assertTrue(chatMessage.contains("连接正常"));
            assertTrue(chatMessage.contains("7 tokens"));

            Map<String, Object> embedding = local.testConnection("embedding");
            assertEquals(Boolean.FALSE, embedding.get("ok"));
            assertTrue(String.valueOf(embedding.get("message")).contains("2 维"));
            assertTrue(String.valueOf(embedding.get("message")).contains("1024 维"));

            Map<String, Object> rerank = local.testConnection("rerank");
            assertEquals(Boolean.FALSE, rerank.get("ok"));

            assertMessage(() -> local.testConnection("image"), "chat / embedding / rerank");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void failedInitFallsBackToEnvironmentDefaults() {
        when(mapper.selectList(any())).thenThrow(new RuntimeException("db down"));
        AgentConfigService broken = newService();
        broken.init();
        assertEquals("deepseek", ai.getProvider());
        assertEquals(0, map(broken.view().get("meta")).get("overriddenCount"));
        verify(mapper, never()).insert(any(SysAgentConfig.class));
    }

    // ------------------------------------------------------------------

    private void putRow(String key, String value, String group, String description) {
        SysAgentConfig row = new SysAgentConfig();
        row.setId(idSeq.getAndIncrement());
        row.setConfigKey(key);
        row.setConfigValue(value);
        row.setConfigGroup(group);
        row.setDescription(description);
        row.setUpdatedByName("系统管理员");
        table.put(row.getId(), row);
    }

    private SysAgentConfig rowByKey(String key) {
        return table.values().stream().filter(row -> key.equals(row.getConfigKey())).findFirst().orElse(null);
    }

    private static void assertMessage(org.junit.jupiter.api.function.Executable executable, String expected) {
        BusinessException exception = assertThrows(BusinessException.class, executable);
        assertTrue(exception.getMessage().contains(expected),
                "期望错误信息包含 [" + expected + "]，实际为 [" + exception.getMessage() + "]");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    private static Map<String, Object> providerView(Map<String, Object> view, String code) {
        return list(view.get("providers")).stream()
                .filter(item -> code.equals(item.get("code")))
                .findFirst().orElseThrow();
    }

    private static Map<String, Object> promptView(Map<String, Object> view, String key) {
        return list(view.get("prompts")).stream()
                .filter(item -> key.equals(item.get("key")))
                .findFirst().orElseThrow();
    }
}
