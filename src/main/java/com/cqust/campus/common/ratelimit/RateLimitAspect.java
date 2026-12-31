package com.cqust.campus.common.ratelimit;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.common.util.WebUtils;
import com.cqust.campus.security.LoginUser;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * RateLimit 切面：按用户（未登录按 IP）计数，超过阈值抛出 RATE_LIMITED。
 */
@Aspect
@Component
public class RateLimitAspect {

    private final StringRedisTemplate redisTemplate;

    public RateLimitAspect(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        LoginUser user = SecurityUtils.currentUserOrNull();
        String subject = user != null ? "u" + user.getId() : "ip" + WebUtils.clientIp();
        String key = "rate:" + rateLimit.key() + ":" + subject;

        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, Duration.ofSeconds(rateLimit.windowSeconds()));
        }
        if (count != null && count > rateLimit.limit()) {
            throw new BusinessException(ErrorCode.RATE_LIMITED);
        }
        return joinPoint.proceed();
    }
}
