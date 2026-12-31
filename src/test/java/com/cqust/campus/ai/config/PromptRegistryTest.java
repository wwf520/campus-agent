package com.cqust.campus.ai.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 提示词注册中心：默认模板合法性、命名占位符单遍渲染与保存校验。
 */
class PromptRegistryTest {

    private final PromptRegistry registry = new PromptRegistry();

    @Test
    void allDefaultPromptsPassValidation() {
        assertEquals(7, registry.definitions().size());
        for (PromptRegistry.PromptDefinition definition : registry.definitions()) {
            assertNull(registry.validate(definition.key(), definition.defaultText()),
                    "默认提示词应通过校验: " + definition.key());
        }
    }

    @Test
    void renderReplacesNamedPlaceholdersInSinglePass() {
        registry.putOverride("chat.system", "前文 {{knowledge}} 后文 {{knowledge}}");
        String rendered = registry.render("chat.system", Map.of("knowledge", "{{knowledge}}与条款"));
        assertEquals("前文 {{knowledge}}与条款 后文 {{knowledge}}与条款", rendered);
    }

    @Test
    void renderLeavesMissingVariableEmpty() {
        String rendered = registry.render("intent.classifier", Map.of());
        assertTrue(rendered.endsWith("用户问题："));
        assertFalse(rendered.contains("{{question}}"));
    }

    @Test
    void rejectsPromptMissingRequiredPlaceholder() {
        String error = registry.validate("chat.system", "没有占位符的系统提示词");
        assertNotNull(error);
        assertTrue(error.contains("{{knowledge}}"));
    }

    @Test
    void rejectsUnknownPlaceholder() {
        String error = registry.validate("chat.refusal", "请联系 {{teacher}}");
        assertNotNull(error);
        assertTrue(error.contains("不支持的占位符"));
        assertTrue(error.contains("{{teacher}}"));
        assertTrue(error.contains("不接受任何占位符"));
    }

    @Test
    void rejectsBlankAndOversizedPrompt() {
        assertNotNull(registry.validate("chat.refusal", "   "));
        String tooLong = "a".repeat(PromptRegistry.MAX_PROMPT_LENGTH + 1) + "{{knowledge}}";
        assertNotNull(registry.validate("chat.system", tooLong));
        assertTrue(registry.validate("chat.system", tooLong).contains("最多"));
    }

    @Test
    void defaultTextMatchesOriginalChatPrompt() {
        String text = registry.effectiveText("chat.system");
        assertTrue(text.contains("你是“智办校园”的学生事务智能助手"));
        assertTrue(text.contains("{{knowledge}}"));
        assertFalse(text.contains("%s"));
        assertFalse(registry.isCustomized("chat.system"));
        registry.putOverride("chat.system", "自定义 {{knowledge}}");
        assertTrue(registry.isCustomized("chat.system"));
        registry.removeOverride("chat.system");
        assertFalse(registry.isCustomized("chat.system"));
    }
}
