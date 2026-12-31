package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;

import java.util.Map;

/**
 * P3-08 自研审批状态机：只负责"状态 × 动作"的合法性裁决与目标状态计算，
 * 业务副作用（节点推进、权限、记录）由 ApplicationWorkflowService 承担。
 *
 * 状态：0草稿 1已提交 2审核中 3已通过 4已驳回 5已办结 6已取消。
 */
public final class ApplicationStateMachine {

    public enum Action {
        APPROVE(1, "同意"),
        REJECT(2, "驳回"),
        WITHDRAW(4, "撤回"),
        RESUBMIT(5, "重提");

        private final int code;
        private final String label;

        Action(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public int code() {
            return code;
        }

        public String label() {
            return label;
        }
    }

    private static final Map<Integer, String> STATUS_TEXT = Map.of(
            0, "草稿", 1, "已提交", 2, "审核中", 3, "已通过", 4, "已驳回", 5, "已办结", 6, "已取消");

    private ApplicationStateMachine() {
    }

    public static boolean canTransit(int status, Action action) {
        return switch (action) {
            case APPROVE, REJECT, WITHDRAW -> status == 1 || status == 2;
            case RESUBMIT -> status == 4;
        };
    }

    public static void assertTransit(int status, Action action) {
        if (!canTransit(status, action)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "当前状态（" + statusText(status) + "）不允许执行“" + action.label() + "”操作");
        }
    }

    public static String statusText(Integer status) {
        return status == null ? "未知" : STATUS_TEXT.getOrDefault(status, "未知");
    }
}
