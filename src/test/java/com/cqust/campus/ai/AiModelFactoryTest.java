package com.cqust.campus.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向量维度与模型选择测试（报告 §2.3.3：EmbeddingModel 接入中文向量模型，维度随模型锁定）。
 */
class AiModelFactoryTest {

    @Test
    void rejectsNonPositiveEmbeddingDimension() {
        AiProperties properties = new AiProperties();
        properties.getEmbedding().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        properties.getEmbedding().setApiKey("sk-test");
        properties.getEmbedding().setModel("text-embedding-v4");
        properties.getEmbedding().setDimension(0);

        AiModelFactory factory = new AiModelFactory(properties);
        IllegalStateException exception = assertThrows(IllegalStateException.class, factory::embeddingModel);
        assertTrue(exception.getMessage().contains("维度"));
    }

    @Test
    void exposesConfiguredDimension() {
        AiProperties properties = new AiProperties();
        properties.getEmbedding().setDimension(1024);
        assertEquals(1024, new AiModelFactory(properties).embeddingDimension());
    }

    @Test
    void providerFallsBackToDeepseekForUnknownValue() {
        AiProperties properties = new AiProperties();
        properties.setProvider("unknown-provider");
        assertTrue("deepseek".equals(properties.activeProviderName()));
    }
}
