package com.cqust.campus.ai.guard;

import java.util.LinkedHashMap;
import java.util.Map;

/** 拒答判定：是否拒答、原因与打分明细（写入 SSE meta 与 retrieval_info）。 */
public record GuardDecision(boolean refuse, String reason, Map<String, Object> details) {

    public static GuardDecision allow(String reason, Map<String, Object> details) {
        return new GuardDecision(false, reason, details);
    }

    public static GuardDecision refuse(String reason, Map<String, Object> details) {
        return new GuardDecision(true, reason, details);
    }

    public Map<String, Object> toDetails() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("refuse", refuse);
        view.put("reason", reason);
        view.putAll(details);
        return view;
    }
}
