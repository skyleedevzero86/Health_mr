package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class StatisticsUse {

    private final String id = UUID.randomUUID().toString();
    private final long startedAt = Instant.now().getEpochSecond();
    private final Set<String> open = new LinkedHashSet<>();
    private int sent;
    private boolean registerTried;
    private boolean marked;

    String id() {
        return id;
    }

    long startedAt() {
        return startedAt;
    }

    synchronized void tryRegister() {
        registerTried = true;
    }

    synchronized boolean registerTried() {
        return registerTried;
    }

    synchronized String send() {
        String queryId = id + "-" + ++sent;
        open.add(queryId);
        return queryId;
    }

    synchronized void ended(String queryId) {
        open.remove(queryId);
    }

    synchronized List<String> open() {
        return List.copyOf(open);
    }

    synchronized int sent() {
        return sent;
    }

    synchronized void mark() {
        marked = true;
    }

    synchronized boolean marked() {
        return marked;
    }
}
