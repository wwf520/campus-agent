package com.cqust.campus.ai.intent;

/** 意图识别结果：编码、置信度与识别方式（RULE/LLM/FALLBACK/EMPTY）。 */
public record IntentResult(String intent, double confidence, String method) {
}
