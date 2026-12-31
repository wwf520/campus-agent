package com.cqust.campus.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 开启定时任务：办件临期扫描与提醒派发（P3-09）。
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
