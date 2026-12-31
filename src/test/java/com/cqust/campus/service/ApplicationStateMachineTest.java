package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态机全覆盖单测：7 状态 × 4 动作共 28 组合法性裁决 + 状态文案。
 */
class ApplicationStateMachineTest {

    @Test
    void transitionMatrixIsFullyCovered() {
        Map<ApplicationStateMachine.Action, Set<Integer>> allowed = Map.of(
                ApplicationStateMachine.Action.APPROVE, Set.of(1, 2),
                ApplicationStateMachine.Action.REJECT, Set.of(1, 2),
                ApplicationStateMachine.Action.WITHDRAW, Set.of(1, 2),
                ApplicationStateMachine.Action.RESUBMIT, Set.of(4));
        int checked = 0;
        for (int status = 0; status <= 6; status++) {
            for (ApplicationStateMachine.Action action : ApplicationStateMachine.Action.values()) {
                boolean expected = allowed.get(action).contains(status);
                assertEquals(expected, ApplicationStateMachine.canTransit(status, action),
                        "status=" + status + " action=" + action);
                checked++;
            }
        }
        assertEquals(28, checked);
    }

    @Test
    void assertTransitThrowsReadableMessage() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> ApplicationStateMachine.assertTransit(4,
                        ApplicationStateMachine.Action.APPROVE));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("已驳回"));
        assertTrue(error.getMessage().contains("同意"));
    }

    @Test
    void statusTextCoversAllStates() {
        assertEquals("草稿", ApplicationStateMachine.statusText(0));
        assertEquals("已提交", ApplicationStateMachine.statusText(1));
        assertEquals("审核中", ApplicationStateMachine.statusText(2));
        assertEquals("已通过", ApplicationStateMachine.statusText(3));
        assertEquals("已驳回", ApplicationStateMachine.statusText(4));
        assertEquals("已办结", ApplicationStateMachine.statusText(5));
        assertEquals("已取消", ApplicationStateMachine.statusText(6));
        assertEquals("未知", ApplicationStateMachine.statusText(null));
    }
}
