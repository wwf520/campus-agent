package com.cqust.campus.ai.tools;

/** 工具执行上下文：SSE 异步线程无法读取 SecurityContext，由调用方显式传入当前用户与会话。 */
public final class ToolContextHolder {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<Long> SESSION_ID = new ThreadLocal<>();

    private ToolContextHolder() {
    }

    public static void set(Long userId) {
        set(userId, null);
    }

    public static void set(Long userId, Long sessionId) {
        USER_ID.set(userId);
        SESSION_ID.set(sessionId);
    }

    public static Long get() {
        return USER_ID.get();
    }

    public static Long getSessionId() {
        return SESSION_ID.get();
    }

    public static void clear() {
        USER_ID.remove();
        SESSION_ID.remove();
    }
}
