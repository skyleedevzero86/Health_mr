package com.sleekydz86.core.ai;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public enum AiSource {
    SYNTHETIC_HEALTH_PROBE(AiDataGrade.G0_SYNTHETIC, Map.of("probe", Pattern.compile("ping")),
            Set.of(AiTask.HEALTH_PROBE), Set.of("com.sleekydz86.core.ai.ops")),
    SYNTHETIC_EVAL(AiDataGrade.G0_SYNTHETIC, Map.of(
            "caseId", Pattern.compile("case-\\d{2}"),
            "text", Pattern.compile(".{1,2000}", Pattern.DOTALL)),
            Set.of(AiTask.SYNTHETIC_EVAL), Set.of("com.sleekydz86.core.ai.ops")),
    OPS_METRICS(AiDataGrade.G1_OPERATIONAL, Map.of(
            "date", Pattern.compile("\\d{4}-\\d{2}-\\d{2}"),
            "calls", Pattern.compile("\\d{1,12}"),
            "failures", Pattern.compile("\\d{1,12}"),
            "blocked", Pattern.compile("\\d{1,12}"),
            "p95Millis", Pattern.compile("\\d{1,12}"),
            "costWon", Pattern.compile("\\d{1,9}(\\.\\d{1,4})?")),
            Set.of(AiTask.OPS_DAILY_SUMMARY), Set.of("com.sleekydz86.core.ai.ops"));

    private final AiDataGrade grade;
    private final Map<String, Pattern> fieldPatterns;
    private final Set<AiTask> allowedTasks;
    private final Set<String> allowedOriginPackages;

    AiSource(AiDataGrade grade, Map<String, Pattern> fieldPatterns, Set<AiTask> allowedTasks,
            Set<String> allowedOriginPackages) {
        this.grade = grade;
        this.fieldPatterns = fieldPatterns;
        this.allowedTasks = allowedTasks;
        this.allowedOriginPackages = allowedOriginPackages;
    }

    public AiDataGrade grade() {
        return grade;
    }

    public Set<String> allowedFields() {
        return fieldPatterns.keySet();
    }

    public boolean valueAllowed(String field, String value) {
        Pattern pattern = fieldPatterns.get(field);
        return pattern != null && value != null && pattern.matcher(value).matches();
    }

    public Set<AiTask> allowedTasks() {
        return allowedTasks;
    }

    public Set<String> allowedOriginPackages() {
        return allowedOriginPackages;
    }
}
