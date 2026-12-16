package com.sleekydz86.core.ai;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

public final class AiRequest {

    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private final AiTask task;
    private final AiSource source;
    private final AiDataGrade declaredGrade;
    private final Map<String, String> fields;
    private final Class<?> origin;

    private AiRequest(AiTask task, AiSource source, AiDataGrade declaredGrade, Map<String, String> fields,
            Class<?> origin) {
        this.task = task;
        this.source = source;
        this.declaredGrade = declaredGrade == null ? AiDataGrade.UNCLASSIFIED : declaredGrade;
        this.fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        this.origin = origin;
    }

    public static AiRequest of(AiTask task, AiSource source, AiDataGrade declaredGrade, Map<String, String> fields) {
        return new AiRequest(task, source, declaredGrade, fields, WALKER.getCallerClass());
    }

    static AiRequest unclassified(AiTask task, String text) {
        return new AiRequest(task, null, AiDataGrade.UNCLASSIFIED, Map.of("text", text == null ? "" : text),
                WALKER.getCallerClass());
    }

    public AiTask task() {
        return task;
    }

    public AiSource source() {
        return source;
    }

    public AiDataGrade declaredGrade() {
        return declaredGrade;
    }

    public Map<String, String> fields() {
        return fields;
    }

    public Class<?> origin() {
        return origin;
    }

    public String render() {
        return fields.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("\n"));
    }
}
