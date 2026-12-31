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
        boolean worksElsewhere,
        @Schema(description = "지금 이메일이 본인 것인지 아직 확인하지 않았는지. 로그인은 막지 않는다. 확인하기 전에는 메일로 비밀번호를 재설정할 수 없다")
        boolean emailConfirmNeeded
) {
    public static MyProfileResponse of(UserEntity user, boolean worksElsewhere, boolean emailConfirmNeeded) {
        return new MyProfileResponse(user.getId(), user.getEmployeeNo(), user.getLoginIdValue(), user.getRole(),
                user.getDepartment() == null ? null : user.getDepartment().getName(),
                user.getName(), user.getGender(), user.getAddress(), user.getEmailValue(), user.getTelNumValue(), worksElsewhere, emailConfirmNeeded);
    }

    @Override
    public String toString() {
        return "MyProfileResponse[id=" + id + "]";
    }
}
