package com.sleekydz86.emrclinical.checkin.dto;

import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class CheckInResponse {

    private Long checkInId;
    private Long patientNo;
    private String patientName;
    private Long userId;
    private String userName;
    private boolean waitingDoctor;
    private boolean doctorOnLeave;
    private Long departmentId;
    private String departmentName;
    private Long reservationId;
    private LocalDateTime checkInDate;
    private CheckInStatus checkInStatus;
    private String checkInComment;
    private LocalDateTime createdDate;
    private LocalDateTime lastModifiedDate;

    public static CheckInResponse from(CheckInEntity entity) {
        return from(entity, false);
    }

    public static CheckInResponse from(CheckInEntity entity, boolean doctorOnLeave) {
        return CheckInResponse.builder()
                .checkInId(entity.getCheckInId())
                .patientNo(entity.getPatientEntity().getPatientNoValue())
                .patientName(entity.getPatientEntity().getPatientName())
                .userId(entity.getUserEntity() != null ? entity.getUserEntity().getId() : null)
                .userName(entity.getUserEntity() != null ? entity.getUserEntity().getName() : null)
                .waitingDoctor(entity.getUserEntity() == null || entity.getUserEntity().getRole() != RoleType.DOCTOR)
                .doctorOnLeave(doctorOnLeave)
                .departmentId(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getId() : null)
                .departmentName(entity.getDepartmentEntity() != null ? entity.getDepartmentEntity().getName() : null)
                .reservationId(entity.getReservationId())
                .checkInDate(entity.getCheckInDate())
                .checkInStatus(entity.getCheckInStatus())
                .checkInComment(entity.getCheckInComment())
                .createdDate(entity.getCreatedDate())
                .lastModifiedDate(entity.getLastModifiedDate())
                .build();
    }
}
