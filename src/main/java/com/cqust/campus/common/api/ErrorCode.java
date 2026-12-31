package com.cqust.campus.common.api;

/**
 * 业务错误码（与前端统一约定）。
 */
public enum ErrorCode {

    PARAM_ERROR(40000, "参数校验失败"),
    LOGIN_FAILED(40001, "用户名或密码错误"),
    ACCOUNT_DISABLED(40002, "账号已被禁用"),
    UNAUTHORIZED(40100, "未认证或登录已过期"),
    TOKEN_INVALID(40101, "令牌无效"),
    FORBIDDEN(40300, "无权访问该资源"),
    NOT_FOUND(40400, "资源不存在"),
    REPEAT_SUBMIT(42901, "请勿重复提交"),
    RATE_LIMITED(42902, "请求过于频繁，请稍后再试"),
    SYSTEM_ERROR(50000, "系统繁忙，请稍后再试");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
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
