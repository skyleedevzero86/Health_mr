package com.sleekydz86.core.security.jwt.valueobject;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

public record LoginSession(String id, Instant startedAt) {

    public static LoginSession start() {
        return new LoginSession(UUID.randomUUID().toString(), Instant.now().truncatedTo(ChronoUnit.MILLIS));
    }

    public LoginSession withNewId() {
        return new LoginSession(UUID.randomUUID().toString(), startedAt);
    }
}
