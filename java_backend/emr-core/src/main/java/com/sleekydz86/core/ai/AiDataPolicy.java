package com.sleekydz86.core.ai;

import java.util.Map;
import java.util.Optional;

public class AiDataPolicy {

    private final AiPromptMasker detector;

    public AiDataPolicy(AiPromptMasker detector) {
        this.detector = detector;
    }

    public Optional<AiBlockReason> check(AiRequest request) {
        AiSource source = request.source();
        AiDataGrade grade = request.declaredGrade();
        if (source == null || grade == AiDataGrade.UNCLASSIFIED) {
            return Optional.of(AiBlockReason.UNCLASSIFIED);
        }
        if (!grade.externallyAllowed()) {
            return Optional.of(AiBlockReason.GRADE_NOT_ALLOWED);
        }
        if (grade != source.grade()) {
            return Optional.of(AiBlockReason.GRADE_MISMATCH);
        }
        if (!source.allowedTasks().contains(request.task())) {
            return Optional.of(AiBlockReason.TASK_NOT_ALLOWED);
        }
        if (request.origin() == null
                || !source.allowedOriginPackages().contains(request.origin().getPackageName())) {
            return Optional.of(AiBlockReason.ORIGIN_NOT_ALLOWED);
        }
        Map<String, String> fields = request.fields();
        if (fields.isEmpty() || !source.allowedFields().containsAll(fields.keySet())) {
            return Optional.of(AiBlockReason.FIELD_NOT_ALLOWED);
        }
        for (Map.Entry<String, String> field : fields.entrySet()) {
            if (!source.valueAllowed(field.getKey(), field.getValue())) {
                return Optional.of(AiBlockReason.VALUE_NOT_ALLOWED);
            }
        }
        if (detector.containsPersonalData(request.render())) {
            return Optional.of(AiBlockReason.PERSONAL_DATA_DETECTED);
        }
        if (source == AiSource.SYNTHETIC_EVAL && !AiSyntheticCatalog.text(fields.get("caseId"))
                .map(text -> text.equals(fields.get("text"))).orElse(false)) {
            return Optional.of(AiBlockReason.VALUE_NOT_ALLOWED);
        }
        return Optional.empty();
    }
}
