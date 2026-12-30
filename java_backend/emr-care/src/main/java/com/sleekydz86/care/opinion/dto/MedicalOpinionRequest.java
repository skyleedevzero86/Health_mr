package com.sleekydz86.care.opinion.dto;

import com.sleekydz86.care.opinion.entity.DiagnosisKind;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record MedicalOpinionRequest(
        @NotBlank(message = "병명을 입력해 주세요.")
        @Size(max = 200, message = "병명은 200자까지 입력할 수 있습니다.") String diagnosis,
        @NotNull(message = "임상적 병명인지 최종 병명인지 골라 주세요.") DiagnosisKind diagnosisKind,
        @NotBlank(message = "소견을 입력해 주세요.")
        @Size(max = 5000, message = "소견은 5000자까지 입력할 수 있습니다.") String content,
        LocalDate onsetDate,
        LocalDate admissionFrom,
        LocalDate admissionTo,
        LocalDate visitFrom,
        LocalDate visitTo,
        @Size(max = 100, message = "보조기명은 100자까지 입력할 수 있습니다.") String deviceName,
        LocalDate deviceFrom,
        LocalDate deviceTo,
        @Size(max = 100, message = "제출처는 100자까지 입력할 수 있습니다.") String submitTo,
        @Size(max = 1000, message = "참고사항은 1000자까지 입력할 수 있습니다.") String note,
        Integer revisionNo
) {

    @AssertTrue(message = "기간의 끝나는 날은 시작하는 날보다 빠를 수 없습니다.")
    public boolean isPeriodInOrder() {
        return inOrder(admissionFrom, admissionTo) && inOrder(visitFrom, visitTo) && inOrder(deviceFrom, deviceTo);
    }

    private static boolean inOrder(LocalDate from, LocalDate to) {
        return to == null || from != null && !to.isBefore(from);
    }
}
