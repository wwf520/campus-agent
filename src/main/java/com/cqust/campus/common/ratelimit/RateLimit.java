package com.cqust.campus.common.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口限流：基于 Redis 滑动计数（报告 §2.3.2：限流计数放 Redis）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    String key() default "default";

    int limit() default 20;

    int windowSeconds() default 60;
}
