package com.cqust.campus.common.exception;

import com.cqust.campus.common.api.ErrorCode;

/**
 * 业务异常：携带统一错误码，由全局异常处理器转为 Result。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode.getCode();
    }

    public int getCode() {
        return code;
    }
}
