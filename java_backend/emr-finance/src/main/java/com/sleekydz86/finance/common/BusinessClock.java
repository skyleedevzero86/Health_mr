package com.sleekydz86.finance.common;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Component
public class BusinessClock {

    private final Clock clock;
    private final ZoneId zone;

    @Autowired
    public BusinessClock(@Value("${emr.timezone:Asia/Seoul}") String zoneId) {
        this(Clock.system(ZoneId.of(zoneId)), ZoneId.of(zoneId));
    }

    public BusinessClock(Clock clock, ZoneId zone) {
        this.clock = clock;
        this.zone = zone;
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(zone));
    }

    public LocalDate today() {
        return now().toLocalDate();
    }

    public ZoneId zone() {
        return zone;
    }
}
