package com.sleekydz86.domain.user.dto;

import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.AccountStatus;
import lombok.Builder;
import java.time.LocalDateTime;


@Builder
public record UserResponse(
        Long id,
        String employeeNo,
        RoleType role,
        AccountStatus accountStatus,
        String loginId,
        String name,
        Gender gender,
        String address,
        @Sensitive(type = Sensitive.MaskingType.EMAIL)
        String email,
        @Sensitive(type = Sensitive.MaskingType.PHONE)
        String telNum,
        LocalDateTime birth,
        LocalDateTime hireDate,
        LocalDateTime registerDate,
        Long departmentId,
        String departmentName
) {
    public static UserResponse from(UserEntity entity) {
        return from(entity, true, true);
    }

    public static UserResponse forManager(UserEntity entity, boolean admin) {
        return from(entity, true, admin);
    }

    public static UserResponse forColleague(UserEntity entity, boolean admin) {
        return from(entity, admin, admin);
    }

    private static UserResponse from(UserEntity entity, boolean loginId, boolean personalInfo) {
        return UserResponse.builder()
                .id(entity.getId())
                .employeeNo(entity.getEmployeeNo())
                .role(entity.getRole())
                .accountStatus(entity.getAccountStatus())
                .loginId(loginId ? entity.getLoginIdValue() : null)
                .name(entity.getName())
                .gender(entity.getGender())
                .address(personalInfo ? entity.getAddress() : null)
                .email(entity.getEmailValue())
                .telNum(entity.getTelNumValue())
                .birth(personalInfo ? entity.getBirth() : null)
                .hireDate(entity.getHireDate())
                .registerDate(entity.getCreatedDate())
                .departmentId(entity.getDepartment() != null ? entity.getDepartment().getId() : null)
                .departmentName(entity.getDepartment() != null ? entity.getDepartment().getName() : null)
                .build();
    }
}

