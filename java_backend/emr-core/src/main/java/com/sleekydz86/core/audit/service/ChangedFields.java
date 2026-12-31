package com.sleekydz86.core.audit.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ChangedFields {

    private ChangedFields() {
    }

    public static Map<String, List<String>> between(Map<String, ?> before, Map<String, ?> after) {
        return Map.of("changed", before.keySet().stream()
                .filter(field -> !Objects.equals(before.get(field), after.get(field)))
                .sorted()
                .toList());
    }
}
