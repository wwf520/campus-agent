package com.cqust.campus.common.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.common.util.WebUtils;
import com.cqust.campus.domain.entity.SysAuditLog;
import com.cqust.campus.mapper.SysAuditLogMapper;
import com.cqust.campus.security.LoginUser;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * AuditLog 切面：记录调用人、接口、参数摘要、耗时与异常，落 sys_audit_log。
 * 审计失败不影响主流程。
 */
@Aspect
@Component
public class AuditLogAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditLogAspect.class);
    private static final int PARAMS_MAX = 2000;

    private final SysAuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;

    /** 参数名含以下片段即视为敏感值，摘要中以 *** 代替。 */
    private static final List<String> SENSITIVE_KEY_PARTS = List.of(
            "password", "passwd", "pwd", "secret", "token", "authorization", "credential",
            "apikey", "api_key");

    public AuditLogAspect(SysAuditLogMapper auditLogMapper, ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
    }

    @Around("@annotation(auditLog)")
    public Object around(ProceedingJoinPoint joinPoint, AuditLog auditLog) throws Throwable {
        long start = System.currentTimeMillis();
        Throwable error = null;
        try {
            return joinPoint.proceed();
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            try {
                SysAuditLog record = new SysAuditLog();
                LoginUser user = SecurityUtils.currentUserOrNull();
                if (user != null) {
                    record.setUserId(user.getId());
                    record.setUsername(user.getUsername());
                }
                HttpServletRequest request = WebUtils.currentRequestOrNull();
                if (request != null) {
                    record.setMethod(request.getMethod());
                    record.setUri(request.getRequestURI());
                }
                record.setModule(auditLog.module());
                record.setAction(auditLog.action());
                record.setParams(summarizeArgs(joinPoint.getArgs()));
                record.setIp(WebUtils.clientIp());
                record.setStatus(error == null ? 1 : 0);
                record.setErrorMsg(error == null ? null : truncate(error.getClass().getSimpleName()
                        + ": " + error.getMessage(), 500));
                record.setCostMs((int) (System.currentTimeMillis() - start));
                auditLogMapper.insert(record);
            } catch (Exception e) {
                log.warn("审计日志写入失败: {}", e.getMessage());
            }
        }
    }

    /**
     * 参数摘要：Map / POJO 统一转为 Map 后按字段名脱敏（password/token 等），避免明文密码落库。
     */
    private String summarizeArgs(Object[] args) {
        String text = Arrays.stream(args)
                .filter(Objects::nonNull)
                .filter(arg -> !(arg instanceof ServletRequest) && !(arg instanceof ServletResponse))
                .map(this::describe)
                .collect(Collectors.joining(", "));
        return truncate(text, PARAMS_MAX);
    }

    private String describe(Object arg) {
        if (arg instanceof char[] || arg instanceof byte[] || arg instanceof InputStream) {
            return "<binary>";
        }
        if (arg instanceof MultipartFile file) {
            return "file:" + file.getOriginalFilename();
        }
        if (isSimple(arg)) {
            return maskText(String.valueOf(arg));
        }
        try {
            Object tree = arg instanceof Map<?, ?> ? arg : objectMapper.convertValue(arg, Object.class);
            return String.valueOf(mask(tree));
        } catch (Exception e) {
            return arg.getClass().getSimpleName();
        }
    }

    @SuppressWarnings("unchecked")
    private Object mask(Object node) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> masked = new LinkedHashMap<>();
            map.forEach((key, value) -> {
                String name = String.valueOf(key);
                masked.put(name, isSensitive(name) ? "***" : mask(value));
            });
            return masked;
        }
        if (node instanceof List<?> list) {
            return list.stream().map(this::mask).toList();
        }
        if (node instanceof String text) {
            return maskText(text);
        }
        return node;
    }

    private boolean isSensitive(String key) {
        String lower = key.toLowerCase();
        return SENSITIVE_KEY_PARTS.stream().anyMatch(lower::contains);
    }

    /** 字符串值层面的兜底：Bearer 令牌、JWT 形态的字符串一律脱敏。 */
    private String maskText(String text) {
        if (text.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return "Bearer ***";
        }
        if (text.length() > 40 && text.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
            return "***";
        }
        return text;
    }

    private boolean isSimple(Object arg) {
        return arg instanceof String || arg instanceof Number || arg instanceof Boolean
                || arg instanceof Character || arg instanceof Enum<?>;
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
