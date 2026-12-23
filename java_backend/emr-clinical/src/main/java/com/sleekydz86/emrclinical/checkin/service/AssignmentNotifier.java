package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class AssignmentNotifier {

    private final NotificationPublisher notificationPublisher;
    private final ResponsibleNurses responsibleNurses;

    public void notifyAssignment(CheckInEntity checkIn) {
        String institution = institutionOf(checkIn);
        if (institution == null || checkIn.getDepartmentEntity() == null) {
            return;
        }
        Long doctorId = checkIn.getUserEntity() != null && checkIn.getUserEntity().getRole() == RoleType.DOCTOR
                ? checkIn.getUserEntity().getId()
                : null;
        List<Long> recipients = new ArrayList<>(
                responsibleNurses.find(institution, checkIn.getDepartmentEntity().getId(), doctorId));
        if (doctorId != null) {
            recipients.add(doctorId);
        }
        publish(checkIn, institution, recipients,
                doctorId != null ? "환자 배정" : "담당의 대기",
                doctorId != null ? "진료할 환자가 배정되었습니다." : "담당 의사를 기다리는 환자가 있습니다.",
                String.valueOf(doctorId != null ? doctorId : 0));
    }

    public void notifyRejection(CheckInEntity checkIn, Long rejectorId) {
        String institution = institutionOf(checkIn);
        if (institution == null || checkIn.getDepartmentEntity() == null) {
            return;
        }
        publish(checkIn, institution,
                responsibleNurses.find(institution, checkIn.getDepartmentEntity().getId(), rejectorId),
                "배정 거절", "담당 의사가 배정을 거절해 다시 배정해야 합니다.", "REJECT_" + rejectorId);
    }

    private String institutionOf(CheckInEntity checkIn) {
        return checkIn.getInttCd() != null ? checkIn.getInttCd() : checkIn.getPatientEntity().getInttCd();
    }

    private void publish(CheckInEntity checkIn, String institution, List<Long> recipients,
                         String title, String body, String keySuffix) {
        if (recipients.isEmpty()) {
            log.warn("배정 알림을 받을 직원이 없습니다 접수={}", checkIn.getCheckInId());
            return;
        }
        notificationPublisher.publish(new NotificationDraft(
                institution, Set.of(), recipients, NotificationType.CHECKIN_REGISTERED, title, body,
                "PATIENT", String.valueOf(checkIn.getPatientEntity().getPatientNoValue()),
                "CHECKIN_" + checkIn.getCheckInId() + "_" + keySuffix));
    }
}
