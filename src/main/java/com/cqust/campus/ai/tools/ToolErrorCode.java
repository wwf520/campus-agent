package com.cqust.campus.ai.tools;

/** 工具失败码（P2-07 失败兜底）：code 用于前端/日志，message 为可读兜底话术。 */
public enum ToolErrorCode {

    OK(0, "成功"),
    INVALID_ARGS(41001, "参数缺失或格式不正确"),
    NOT_FOUND(41002, "未找到相关事项或办件"),
    NOT_APPLICABLE(41003, "当前条件不满足该事项要求"),
    DUPLICATE(41004, "存在进行中的重复办件"),
    SYSTEM(41005, "工具执行异常");

    private final int code;
    private final String message;

    ToolErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
