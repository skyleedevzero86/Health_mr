package com.sleekydz86.domain.user.dto;

import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.AccountStatus;
import lombok.Builder;
import java.time.LocalDateTime;

@Builder
public record UserDetailResponse(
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
        String departmentName,
        String inttCd
) {
    public static UserDetailResponse from(UserEntity entity, boolean personalInfo) {
        return UserDetailResponse.builder()
                .id(entity.getId())
                .employeeNo(entity.getEmployeeNo())
                .role(entity.getRole())
                .accountStatus(entity.getAccountStatus())
                .loginId(personalInfo ? entity.getLoginIdValue() : null)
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
                .inttCd(entity.getInttCd())
                .build();
    }
}

