package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.user.entity.MedicalLicenseEntity;
import com.sleekydz86.domain.user.entity.ProfessionalAccountEntity;
import com.sleekydz86.domain.user.type.LicenseKind;
import com.sleekydz86.domain.user.type.LicenseStatus;
import com.sleekydz86.domain.user.type.ProfessionalLinkStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record LicenseLinkResponse(
        Long linkId,
        Long userId,
        String userName,
        String employeeNo,
        LicenseKind licenseKind,
        String licenseNumber,
        @Schema(description = "면허 상태. 시스템 관리자와 본인에게만 보임")
        LicenseStatus licenseStatus,
        LocalDate issuedOn,
        ProfessionalLinkStatus linkStatus,
        @Schema(description = "요청한 시각. 원무에게는 비어 있음")
        LocalDateTime requestedAt,
        @Schema(description = "본인이 확인한 시각")
        LocalDateTime selfConfirmedAt,
        @Schema(description = "승인하거나 끝낸 시각. 원무에게는 비어 있음")
        LocalDateTime decidedAt,
        @Schema(description = "거절하거나 끝낸 사유. 원무에게는 비어 있음")
        String decideReason,
        @Schema(description = "서명에 쓸 수 있는지")
        boolean usable,
        @Schema(description = "같은 면허로 이미 승인된 다른 계정 수. 시스템 관리자에게만 보임")
        Integer otherAccounts,
        @Schema(description = "그 계정들과 이름과 생년월일이 모두 같은지. 시스템 관리자에게만 보이고 견줄 계정이 없으면 비어 있음")
        Boolean sameNameAndBirth
) {
    public LicenseLinkResponse withoutDecision() {
        return new LicenseLinkResponse(linkId, userId, userName, employeeNo, licenseKind, licenseNumber, null, null, linkStatus,
                null, selfConfirmedAt, null, null, usable, null, null);
    }

    public static LicenseLinkResponse of(ProfessionalAccountEntity link, MedicalLicenseEntity license, String userName,
                                         String employeeNo, boolean statusVisible, Integer otherAccounts, Boolean sameNameAndBirth) {
        boolean usable = link.getLinkStatus() == ProfessionalLinkStatus.APPROVED
                && license.getLicenseStatus() == LicenseStatus.VALID && license.getVerifiedAt() != null;
        return new LicenseLinkResponse(link.getLinkId(), link.getUserId(), userName, employeeNo, license.getLicenseKind(),
                license.getLicenseNumber(), statusVisible ? license.getLicenseStatus() : null,
                statusVisible ? license.getIssuedOn() : null, link.getLinkStatus(), link.getRequestedAt(),
                link.getSelfConfirmedAt(), link.getDecidedAt(), link.getDecideReason(), usable, otherAccounts, sameNameAndBirth);
    }
}
