package com.cqust.campus.common.idempotent;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.common.util.WebUtils;
import com.cqust.campus.security.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;

/**
 * RepeatSubmit 切面：Redis SETNX 构建幂等键，命中则拒绝。
 */
@Aspect
@Component
public class RepeatSubmitAspect {

    private final StringRedisTemplate redisTemplate;

    public RepeatSubmitAspect(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Around("@annotation(repeatSubmit)")
    public Object around(ProceedingJoinPoint joinPoint, RepeatSubmit repeatSubmit) throws Throwable {
        LoginUser user = SecurityUtils.currentUserOrNull();
        String subject = user != null ? "u" + user.getId() : "ip" + WebUtils.clientIp();
        HttpServletRequest request = WebUtils.currentRequestOrNull();
        String uri = request == null ? joinPoint.getSignature().toShortString() : request.getRequestURI();
        String args = Arrays.stream(joinPoint.getArgs())
                .filter(Objects::nonNull)
                .filter(arg -> !(arg instanceof HttpServletRequest))
                .map(String::valueOf)
                .reduce("", (a, b) -> a + "|" + b);
        String digest = DigestUtils.md5DigestAsHex((uri + args).getBytes(StandardCharsets.UTF_8));
        String key = "idem:" + subject + ":" + digest;

        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(key, "1", Duration.ofSeconds(repeatSubmit.intervalSeconds()));
        if (Boolean.FALSE.equals(acquired)) {
            throw new BusinessException(ErrorCode.REPEAT_SUBMIT);
        }
        return joinPoint.proceed();
    }
}
