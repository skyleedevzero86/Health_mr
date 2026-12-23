package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.DoctorNurseEntity;
import com.sleekydz86.emrclinical.checkin.repository.DoctorNurseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class ResponsibleNurses {

    private final UserRepository userRepository;
    private final DoctorNurseRepository doctorNurseRepository;

    public List<Long> find(String institution, Long departmentId, Long doctorId) {
        List<UserEntity> users = userRepository.findActiveByInstitution(institution);
        List<UserEntity> nurses = users.stream()
                .filter(user -> user.getRole() == RoleType.NURSE)
                .toList();
        List<Long> chosen = chosen(institution, doctorId, users, nurses);
        if (!chosen.isEmpty()) {
            return chosen;
        }
        return nurses.stream()
                .filter(nurse -> departmentId != null && departmentId.equals(departmentOf(nurse)))
                .map(UserEntity::getId)
                .toList();
    }

    private List<Long> chosen(String institution, Long doctorId, List<UserEntity> users, List<UserEntity> nurses) {
        if (doctorId == null) {
            return List.of();
        }
        Long doctorDepartment = users.stream()
                .filter(user -> Objects.equals(user.getId(), doctorId))
                .map(ResponsibleNurses::departmentOf)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        if (doctorDepartment == null) {
            return List.of();
        }
        Set<Long> linked = doctorNurseRepository.findByInttCdAndDoctorId(institution, doctorId).stream()
                .map(DoctorNurseEntity::getNurseId)
                .collect(Collectors.toSet());
        return nurses.stream()
                .filter(nurse -> linked.contains(nurse.getId()) && doctorDepartment.equals(departmentOf(nurse)))
                .map(UserEntity::getId)
                .toList();
    }

    private static Long departmentOf(UserEntity user) {
        return user.getDepartment() != null ? user.getDepartment().getId() : null;
    }
}
