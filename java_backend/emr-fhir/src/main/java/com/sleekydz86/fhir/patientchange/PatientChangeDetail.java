package com.sleekydz86.fhir.patientchange;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "HL7 로 받은 환자 정보와 지금 환자 정보의 비교")
public record PatientChangeDetail(
        @Schema(description = "확인 기록 번호") Long changeId,
        @Schema(description = "PENDING 은 확인 대기 APPLIED 는 반영 REJECTED 는 반영 안 함 UNCHANGED 는 받을 때부터 같음") PatientChangeStatus status,
        @Schema(description = "우리가 준 환자 번호. 확인하지 못하면 비어 있음") Long patientNo,
        @Schema(description = "지금 저장된 환자 정보. 환자를 찾지 못하면 비어 있음") Person current,
        @Schema(description = "받은 환자 정보") Person received,
        @Schema(description = "생년월일 비교. 표시만 하고 반영하지 않음") PatientChangeMatch birth,
        @Schema(description = "성별 비교. 표시만 하고 반영하지 않음") PatientChangeMatch gender,
        @Schema(description = "생년월일이나 성별이 같다고 확인되지 않아 본인 확인 표시가 있어야 반영됨") boolean needsConfirmation,
        @Schema(description = "반영할 수 없는 까닭. 반영할 수 있거나 이미 확인했으면 비어 있음") PatientChangeBlock block,
        @Schema(description = "반영할 수 없는 까닭 설명") String blockMessage,
        @Schema(description = "보낸 시각") LocalDateTime sentAt,
        @Schema(description = "받은 시각") LocalDateTime receivedAt,
        @Schema(description = "반영하기 전 이름") String previousName,
        @Schema(description = "반영하지 않은 사유") String rejectReason,
        @Schema(description = "확인한 직원 번호") Long decidedBy,
        @Schema(description = "확인한 시각") LocalDateTime decidedAt) {

    @Schema(description = "비교할 환자 정보")
    public record Person(
            @Schema(description = "이름. 받은 이름이 온전하지 않으면 비어 있음") String name,
            @Schema(description = "생년월일") LocalDate birth,
            @Schema(description = "성별. M 은 남성 F 는 여성 O 는 기타") String gender) {
    }
}
