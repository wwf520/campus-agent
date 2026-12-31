package com.cqust.campus.common.audit;

import com.cqust.campus.domain.entity.SysAuditLog;
import com.cqust.campus.mapper.SysAuditLogMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A4：审计参数摘要中 password/token 等字段与 Bearer/JWT 值必须脱敏。
 */
@ExtendWith(MockitoExtension.class)
class AuditLogAspectTest {

    @Mock
    private SysAuditLogMapper auditLogMapper;
    @Mock
    private ProceedingJoinPoint joinPoint;

    @AuditLog(module = "测试", action = "脱敏")
    public void annotatedMethod() {
    }

    @Test
    void masksPasswordFieldsAndBearerJwtValues() throws Throwable {
        AuditLogAspect aspect = new AuditLogAspect(auditLogMapper, new ObjectMapper());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", "ADMIN001");
        body.put("password", "PlainSecret123");
        body.put("oldPassword", "OldSecret123");
        body.put("newPassword", "NewSecret123");
        body.put("accessToken", "tok-abc");
        body.put("apiKey", "sk-audit-secret-9999");
        body.put("providers", Map.of("qwen", Map.of("apiKey", "sk-nested-secret-8888", "chatModel", "qwen-plus")));
        String jwt = "eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiIxIiwidXNlcm5hbWUiOiJBRE1JTjAwMSJ9.c2lnbmF0dXJlLXNpZ25hdHVyZQ";
        when(joinPoint.proceed()).thenReturn("ok");
        when(joinPoint.getArgs()).thenReturn(new Object[]{body, "Bearer " + jwt});

        aspect.around(joinPoint, AuditLogAspectTest.class
                .getMethod("annotatedMethod").getAnnotation(AuditLog.class));

        ArgumentCaptor<SysAuditLog> captor = ArgumentCaptor.forClass(SysAuditLog.class);
        verify(auditLogMapper).insert(captor.capture());
        String params = captor.getValue().getParams();
        assertTrue(params.contains("ADMIN001"));
        assertFalse(params.contains("PlainSecret123"));
        assertFalse(params.contains("OldSecret123"));
        assertFalse(params.contains("NewSecret123"));
        assertFalse(params.contains("tok-abc"));
        assertFalse(params.contains("sk-audit-secret-9999"));
        assertFalse(params.contains("sk-nested-secret-8888"));
        assertTrue(params.contains("qwen-plus"));
        assertFalse(params.contains(jwt));
        assertTrue(params.contains("***"));
        assertTrue(params.contains("Bearer ***"));
    }
}
