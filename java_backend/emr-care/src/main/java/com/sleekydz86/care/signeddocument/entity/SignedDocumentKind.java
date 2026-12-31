package com.sleekydz86.care.signeddocument.entity;

import com.sleekydz86.domain.user.type.RoleType;

import java.util.Set;

public enum SignedDocumentKind {
    PRESCRIPTION("처방전", Set.of(RoleType.DOCTOR, RoleType.NURSE, RoleType.PHARMACIST, RoleType.ADMIN)),
    OPINION("의사소견서", Set.of(RoleType.DOCTOR, RoleType.NURSE, RoleType.STAFF, RoleType.ADMIN)),
    CERTIFICATE("진단서", Set.of(RoleType.DOCTOR, RoleType.NURSE, RoleType.STAFF, RoleType.ADMIN)),
    VISIT_CONFIRMATION("진료확인서", Set.of(RoleType.DOCTOR, RoleType.NURSE, RoleType.STAFF, RoleType.ADMIN)),
    FEE_DETAIL("진료비 세부산정내역서", Set.of(RoleType.STAFF, RoleType.ADMIN)),
    EXAM_RESULT("검사결과지", Set.of(RoleType.DOCTOR, RoleType.NURSE, RoleType.MEDICAL_RECORDS, RoleType.ADMIN));

    private final String title;
    private final Set<RoleType> readers;

    SignedDocumentKind(String title, Set<RoleType> readers) {
        this.title = title;
        this.readers = readers;
    }

    public String title() {
        return title;
    }

    public boolean signed() {
        return this != FEE_DETAIL;
    }

    public boolean readableBy(RoleType role) {
        return readers.contains(role);
    }
}
