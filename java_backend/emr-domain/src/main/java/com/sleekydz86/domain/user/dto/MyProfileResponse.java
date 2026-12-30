package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import io.swagger.v3.oas.annotations.media.Schema;

public record MyProfileResponse(
        Long id,
        String employeeNo,
        String loginId,
        RoleType role,
        String departmentName,
        String name,
        Gender gender,
        String address,
        String email,
        String telNum,
        @Schema(description = "지금 병원 말고 다른 병원에도 소속되어 있는지")
        boolean worksElsewhere
) {
    public static MyProfileResponse of(UserEntity user, boolean worksElsewhere) {
        return new MyProfileResponse(user.getId(), user.getEmployeeNo(), user.getLoginIdValue(), user.getRole(),
                user.getDepartment() == null ? null : user.getDepartment().getName(),
                user.getName(), user.getGender(), user.getAddress(), user.getEmailValue(), user.getTelNumValue(), worksElsewhere);
    }

    @Override
    public String toString() {
        return "MyProfileResponse[id=" + id + "]";
    }
}
