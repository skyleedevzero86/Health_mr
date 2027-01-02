package com.sleekydz86.fhir.patientchange;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "HL7 로 받은 환자 정보의 확인 기록 한 줄. 이름과 생년월일은 상세에서만 준다")
public record PatientChangeRow(
        @Schema(description = "확인 기록 번호") Long changeId,
        @Schema(description = "PENDING 은 확인 대기 APPLIED 는 반영 REJECTED 는 반영 안 함 UNCHANGED 는 받을 때부터 같음") PatientChangeStatus status,
        @Schema(description = "우리가 준 환자 번호. 확인하지 못하면 비어 있음") Long patientNo,
        @Schema(description = "보낸 시스템") String sendingApp,
        @Schema(description = "보낸 기관") String sendingFacility,
        @Schema(description = "메시지 종류") String messageType,
        @Schema(description = "보낸 시각. 순서를 믿을 수 없으면 비어 있음") LocalDateTime sentAt,
        @Schema(description = "받은 시각") LocalDateTime receivedAt,
        @Schema(description = "확인한 시각") LocalDateTime decidedAt) {
}
