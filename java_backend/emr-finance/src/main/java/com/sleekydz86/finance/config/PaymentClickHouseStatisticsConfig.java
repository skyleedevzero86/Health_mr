package com.sleekydz86.finance.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentClickHouseStatisticsProperties.class)
public class PaymentClickHouseStatisticsConfig {
}
