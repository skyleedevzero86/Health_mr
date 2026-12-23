package com.sleekydz86.core.operation;

import java.util.Map;

public interface ExternalServiceStatusReader {

    Map<String, String> circuitStates();

    Map<String, Long> reviewCounts(String institution);
}
