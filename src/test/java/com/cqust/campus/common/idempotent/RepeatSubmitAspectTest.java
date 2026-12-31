package com.cqust.campus.common.idempotent;

import com.cqust.campus.common.exception.BusinessException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 防重复提交切面单测：SETNX 成功放行、重复请求拦截。
 */
@ExtendWith(MockitoExtension.class)
class RepeatSubmitAspectTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private ProceedingJoinPoint joinPoint;
    @Mock
    private Signature signature;
    @Mock
    private RepeatSubmit repeatSubmit;

    private RepeatSubmitAspect aspect;

    @BeforeEach
    void setUp() {
        aspect = new RepeatSubmitAspect(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(repeatSubmit.intervalSeconds()).thenReturn(5);
        when(joinPoint.getArgs()).thenReturn(new Object[]{});
        when(joinPoint.getSignature()).thenReturn(signature);
        when(signature.toShortString()).thenReturn("DemoController#submit()");
    }

    @Test
    void proceedsWhenKeyAbsent() throws Throwable {
        when(valueOperations.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        when(joinPoint.proceed()).thenReturn("ok");

        assertEquals("ok", aspect.around(joinPoint, repeatSubmit));
    }

    @Test
    void blocksDuplicateSubmission() throws Throwable {
        when(valueOperations.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(false);

        assertThrows(BusinessException.class, () -> aspect.around(joinPoint, repeatSubmit));
        verify(joinPoint, never()).proceed();
    }
}
