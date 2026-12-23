package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.service.UnhandledNotice;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class AssignmentNotifier {

    private final NotificationPublisher notificationPublisher;
    private final ResponsibleNurses responsibleNurses;
    private final UserRepository userRepository;
    private final OperationPermissionGate permissions;

    public void notifyAssignment(CheckInEntity checkIn) {
        String institution = institutionOf(checkIn);
        if (institution == null || checkIn.getDepartmentEntity() == null) {
            return;
        }
        UserEntity doctor = checkIn.getUserEntity();
        if (doctor == null || doctor.getRole() != RoleType.DOCTOR) {
            notifyWaiting(checkIn, institution, null, "담당의 대기", "담당 의사를 기다리는 환자가 있습니다.", "0");
            return;
        }
        List<Long> recipients = new ArrayList<>(
                responsibleNurses.find(institution, checkIn.getDepartmentEntity().getId(), doctor.getId()));
        recipients.add(doctor.getId());
        notificationPublisher.publish(toCareTeam(checkIn.getCheckInId(), checkIn.getPatientEntity().getPatientNoValue(),
                institution, recipients, "환자 배정", "진료할 환자가 배정되었습니다.", String.valueOf(doctor.getId())));
        notificationPublisher.closeUnhandled(institution, "CHECKIN", String.valueOf(checkIn.getCheckInId()));
    }

    public void notifyRejection(CheckInEntity checkIn, Long rejectorId) {
        String institution = institutionOf(checkIn);
        if (institution == null || checkIn.getDepartmentEntity() == null) {
            return;
        }
        notifyWaiting(checkIn, institution, rejectorId, "배정 거절", "담당 의사가 배정을 거절해 다시 배정해야 합니다.",
                "REJECT_" + rejectorId);
    }

    public void requestAssignment(CheckInEntity checkIn, Long rejectorId) {
        String institution = checkIn.getInttCd();
        Long checkInId = checkIn.getCheckInId();
        Long patientNo = checkIn.getPatientEntity().getPatientNoValue();
        Long departmentId = checkIn.getDepartmentEntity().getId();
        String keySuffix = "REQUEST_" + (rejectorId == null ? 0 : rejectorId);
        notificationPublisher.publishOrRecord(notice(institution, checkInId, "배정 요청", keySuffix), () -> {
            List<Long> nurses = responsibleNurses.find(institution, departmentId, rejectorId);
            return nurses.isEmpty() ? null : toCareTeam(checkInId, patientNo, institution, nurses,
                    "배정 요청", "원무에서 담당의 배정을 요청했습니다.", keySuffix);
        });
    }

    private void notifyWaiting(CheckInEntity checkIn, String institution, Long rejectorId,
                               String title, String body, String keySuffix) {
        Long checkInId = checkIn.getCheckInId();
        Long patientNo = checkIn.getPatientEntity().getPatientNoValue();
        Long departmentId = checkIn.getDepartmentEntity().getId();
        notificationPublisher.publishOrRecord(notice(institution, checkInId, title, keySuffix), () -> {
            List<Long> nurses = responsibleNurses.find(institution, departmentId, rejectorId);
            if (!nurses.isEmpty()) {
                return toCareTeam(checkInId, patientNo, institution, nurses, title, body, keySuffix);
            }
            return new NotificationDraft(institution, Set.of(), staffManagers(institution), NotificationType.CHECKIN_WAITING,
                    title, "담당 간호사가 없어 배정을 기다리는 접수가 있습니다. 권한 있는 담당자에게 배정을 요청해 주세요.",
                    "CHECKIN", String.valueOf(checkInId), key(checkInId, keySuffix));
        });
    }

    private List<Long> staffManagers(String institution) {
        List<Long> holders = permissions.holders(institution, OperationPermission.STAFF_MANAGE);
        return userRepository.findActiveByInstitution(institution).stream()
                .filter(user -> user.getRole() == RoleType.STAFF && holders.contains(user.getId()))
                .map(UserEntity::getId)
                .toList();
    }

    private String institutionOf(CheckInEntity checkIn) {
        return checkIn.getInttCd() != null ? checkIn.getInttCd() : checkIn.getPatientEntity().getInttCd();
    }

    private static UnhandledNotice notice(String institution, Long checkInId, String title, String keySuffix) {
        return new UnhandledNotice(institution, title, "CHECKIN", String.valueOf(checkInId), key(checkInId, keySuffix));
    }

    private static NotificationDraft toCareTeam(Long checkInId, Long patientNo, String institution, List<Long> recipients,
                                                String title, String body, String keySuffix) {
        return new NotificationDraft(institution, Set.of(), recipients, NotificationType.CHECKIN_REGISTERED, title, body,
                "PATIENT", String.valueOf(patientNo), key(checkInId, keySuffix));
    }

    private static String key(Long checkInId, String suffix) {
        return "CHECKIN_" + checkInId + "_" + suffix;
    }
}
