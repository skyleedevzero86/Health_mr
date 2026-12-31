package com.sleekydz86.emrclinical.reservation.dto;

import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import lombok.Getter;
import lombok.Builder;
import lombok.Getter;
import java.time.LocalDateTime;

@Getter
@Builder
public class ReservationDetailResponse {

    private Long reservationId;
    private Long patientNo;
    private String patientName;
    private Long userId;
    private String userName;
    @Sensitive(type = Sensitive.MaskingType.EMAIL)
    private String userEmail;
    @Sensitive(type = Sensitive.MaskingType.PHONE)
    private String userTel;
    private LocalDateTime reservationDate;
    private ReservationStatus reservationStatus;
    private String reservationYn;
    private LocalDateTime reservationChangeDate;
    private String reservationChangeCause;
    private LocalDateTime createdDate;
    private LocalDateTime lastModifiedDate;

    public static ReservationDetailResponse from(ReservationEntity entity) {
        return ReservationDetailResponse.builder()
                .reservationId(entity.getReservationId())
                .patientNo(entity.getPatientEntity().getPatientNoValue())
                .patientName(entity.getPatientEntity().getPatientName())
                .userId(entity.getUserEntity() != null ? entity.getUserEntity().getId() : null)
                .userName(entity.getUserEntity() != null ? entity.getUserEntity().getName() : null)
                .userEmail(entity.getUserEntity() != null ? entity.getUserEntity().getEmailValue() : null)
                .userTel(entity.getUserEntity() != null ? entity.getUserEntity().getTelNumValue() : null)
                .reservationDate(entity.getReservationDate())
                .reservationStatus(entity.getReservationStatus())
                .reservationYn(entity.getReservationYn())
                .reservationChangeDate(entity.getReservationChangeDate())
                .reservationChangeCause(entity.getReservationChangeCause())
                .createdDate(entity.getCreatedDate())
                .lastModifiedDate(entity.getLastModifiedDate())
                .build();
    }
}
