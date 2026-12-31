package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.user.entity.AccountSuspensionEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.SuspensionEnd;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.domain.user.type.SuspensionScope;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Objects;

public record AccountSuspensionResponse(
        Long suspensionId,
        Long userId,
        String name,
        String loginId,
        RoleType role,
        String departmentName,
        @Schema(description = "정지할 때 쓰던 사원번호")
        String employeeNo,
        SuspensionReason reason,
        String note,
        @Schema(description = "ACCOUNT 는 계정 전체 정지 INSTITUTION 은 이 병원만 정지")
        SuspensionScope scope,
        LocalDateTime suspendedAt,
        String suspendedByName,
        @Schema(description = "지금도 정지 중인지")
        boolean active,
        LocalDateTime endedAt,
        String endedByName,
        @Schema(description = "RETURNED 는 복귀 RETIRED 는 퇴직")
        SuspensionEnd endKind,
        @Schema(description = "복귀하면서 새로 받은 사원번호")
        String newEmployeeNo,
        @Schema(description = "복귀시킬 때 새 사원번호를 넣어야 하는지")
        boolean newEmployeeNoRequired,
        @Schema(description = "직원 계정의 지금 상태. RETIRED 나 WAITING_APPROVAL 이면 정지를 풀어도 바로 쓸 수 없고 승인받아야 한다")
        AccountStatus accountStatus
) {
    public static AccountSuspensionResponse of(AccountSuspensionEntity suspension, UserEntity user,
                                               String suspendedByName, String endedByName) {
        return new AccountSuspensionResponse(suspension.getSuspensionId(), suspension.getUserId(), user.getName(),
                user.getLoginIdValue(), user.getRole(), user.getDepartment() == null ? null : user.getDepartment().getName(),
                suspension.getEmployeeNo(), suspension.getReason(), suspension.getNote(), suspension.getScope(),
                suspension.getSuspendedAt(), suspendedByName, suspension.isActive(), suspension.getEndedAt(), endedByName,
                suspension.getEndKind(), suspension.getNewEmployeeNo(), needsNewEmployeeNo(suspension, user),
                user.getAccountStatus());
    }

    public static boolean needsNewEmployeeNo(AccountSuspensionEntity suspension, UserEntity user) {
        return suspension.isActive() && suspension.getReason().leavesInstitution()
                && user.getAccountStatus() != AccountStatus.RETIRED
                && suspension.getInttCd().equals(user.getInttCd())
                && Objects.equals(suspension.getEmployeeNo(), user.getEmployeeNo());
    }
}
