package com.sleekydz86.fhir.patientchange;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PatientChangeBlock {

    IDENTITY_UNCLEAR("우리 병원이 준 환자 번호인지 확인할 수 없어 반영할 수 없습니다."),
    PATIENT_NOT_FOUND("이 병원에 그 번호의 환자가 없어 반영할 수 없습니다."),
    NAME_UNCLEAR("온전한 이름을 확인할 수 없어 반영할 수 없습니다."),
    PERSON_UNCLEAR("생년월일과 성별 가운데 맞는 것이 없어 같은 사람인지 확인할 수 없습니다."),
    ORDER_UNCLEAR("보낸 시각을 믿을 수 없어 먼저 온 것인지 나중 것인지 확인할 수 없습니다."),
    NEWER_RECEIVED("같은 환자의 더 나중 정보가 있어 반영할 수 없습니다."),
    SAME_NAME("이름이 지금과 같아 반영할 것이 없습니다.");

    private final String message;
}
