package com.sleekydz86.finance.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "payment.clickhouse-statistics")
public class PaymentClickHouseStatisticsProperties {

    private int defaultRangeDays = 7;
    private int maxRangeDays = 366;
    private Duration requestLimit = Duration.ofSeconds(30);
}
