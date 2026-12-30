package com.sleekydz86.domain.user.type;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum LicenseKind {
    DOCTOR("의사"),
    DENTIST("치과의사"),
    KOREAN_MEDICINE("한의사");

    private final String title;
}
