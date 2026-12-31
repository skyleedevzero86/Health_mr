package com.sleekydz86.domain.user.controller;

import org.springframework.http.CacheControl;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.domain.user.service.AccountSuspensionService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.dto.*;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.service.EmailOwnershipService;
import com.sleekydz86.domain.user.dto.EmailCodeRequest;
import com.sleekydz86.domain.user.type.RoleType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.stream.Collectors;

@Tag(name = "직원")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final AccountSuspensionService suspensionService;
    private final EmailOwnershipService emailOwnershipService;

    @Operation(summary = "직원 목록 조회",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. 주소와 생년월일은 시스템 관리자에게만 준다")
    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Page<UserResponse>> getAllUsers(
            @AuthUser Long actorId,
            @PageableDefault(size = 20, sort = "createdDate") Pageable pageable) {
        Page<UserEntity> users = userService.getAllUsers(actorId, pageable);
        Page<UserResponse> response = users.map(user -> UserResponse.forManager(user, TenantContext.isAdmin()));
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "내 정보 조회", description = "로그인한 직원 자기 정보만 돌려준다")
    @GetMapping("/me")
    public ResponseEntity<MyProfileResponse> getMyProfile(@AuthUser Long actorId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(userService.getMyProfile(actorId));
    }

    @Operation(summary = "본인 이메일 확인 코드 받기",
            description = "지금 비밀번호를 확인한 뒤 적은 이메일로 인증 코드를 보낸다. 받은 코드는 직원 정보 수정에 함께 보낸다. "
                    + "코드는 10분 동안 한 번만 쓸 수 있고 1분에 한 번 받을 수 있다")
    @PostMapping("/me/email-code")
    public ResponseEntity<Void> sendEmailCode(@AuthUser Long actorId, @Valid @RequestBody EmailCodeRequest request) {
        emailOwnershipService.sendCode(actorId, request.email(), request.currentPassword());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "본인 탈퇴",
            description = "비밀번호를 다시 확인한 뒤 계정을 지우지 않고 정지한다. 바로 로그아웃되고 지난 진료 기록은 그대로 남는다. "
                    + "다른 병원에도 소속되어 있으면 지금 병원만 정지한다. 시스템 관리자 계정은 할 수 없다")
    @PostMapping("/me/withdrawal")
    public ResponseEntity<Void> withdraw(@AuthUser Long actorId, @Valid @RequestBody WithdrawalRequest request) {
        suspensionService.withdraw(actorId, request.password());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "직원 상세 조회",
            description = "로그인 아이디와 주소와 생년월일은 시스템 관리자에게만 준다. 연락처와 이메일은 시스템 관리자가 아니면 일부를 가린다. "
                    + "누가 어느 직원을 봤는지 조회 기록이 남는다. 본인 정보의 원문은 내 정보 조회로 본다")
    @GetMapping("/{userId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<UserDetailResponse> getUserById(@AuthUser Long actorId, @PathVariable Long userId) {
        UserEntity user = userService.readUserInInstitution(actorId, userId);
        return ResponseEntity.ok(UserDetailResponse.from(user, TenantContext.isAdmin()));
    }

    @Operation(summary = "직원 등록",
            description = "늘 승인 대기로 등록한다. role 은 WAIT 만 받고 다른 역할을 보내면 400 이다. "
                    + "역할과 소속 병원은 가입 승인과 직군 지정에서 정한다. 승인하기 전에는 로그인할 수 없다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<UserResponse> createUser(@AuthUser Long actorId, @Valid @RequestBody UserCreateRequest request) {
        UserEntity user = userService.createUser(actorId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }

    @Operation(summary = "직원 정보 수정",
            description = "본인 정보만 고칠 수 있다. 시스템 관리자는 다른 직원의 정보도 고칠 수 있다. "
                    + "본인 이메일이 바뀔 때는 지금 비밀번호와 새 이메일로 받은 인증 코드가 있어야 한다. 다른 칸만 고칠 때는 필요 없다. "
                    + "이메일이 바뀌면 전에 쓰던 주소로 알린다. 본인이 확인하지 않은 이메일로는 비밀번호를 재설정할 수 없다")
    @PutMapping("/{userId}")
    public ResponseEntity<UserResponse> updateUser(
            @AuthUser Long actorId,
            Authentication authentication,
            @PathVariable Long userId,
            @Valid @RequestBody UserUpdateRequest request) {
        requireSelfOrAdmin(actorId, userId, authentication);
        UserEntity user = userService.updateUser(actorId, userId, request);
        return ResponseEntity.ok(UserResponse.from(user));
    }

    @Operation(summary = "직원 부서 변경",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. 주소와 생년월일은 시스템 관리자에게만 준다")
    @PutMapping("/{userId}/department")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<UserResponse> changeDepartment(@AuthUser Long actorId,
                                                         @PathVariable Long userId,
                                                         @Valid @RequestBody UserDepartmentRequest request) {
        return ResponseEntity.ok(UserResponse.forManager(userService.changeDepartment(actorId, userId, request.departmentId()), TenantContext.isAdmin()));
    }

    @Operation(summary = "직원 삭제", description = "지난 기록이 남도록 계정을 지우지 않고 사유를 기타로 하여 정지한다. 자기 계정과 마지막 시스템 관리자는 할 수 없다")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @DeleteMapping("/{userId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> deleteUser(@AuthUser Long actorId, @PathVariable Long userId) {
        suspensionService.suspend(actorId, userId, SuspensionReason.OTHER, "직원 삭제 요청");
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "비밀번호 변경",
            description = "본인 비밀번호만 바꿀 수 있다. 시스템 관리자도 다른 직원의 것은 비밀번호 초기화를 쓴다")
    @PostMapping("/{userId}/password")
    public ResponseEntity<Void> changePassword(
            @AuthUser Long actorId,
            @PathVariable Long userId,
            @Valid @RequestBody PasswordChangeRequest request) {
        if (!userId.equals(actorId)) {
            throw new ForbiddenException("본인 비밀번호만 바꿀 수 있습니다.");
        }
        userService.changePassword(userId, request.getOldPassword(), request.getNewPassword());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "비밀번호 초기화")
    @PostMapping("/{userId}/reset-password")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> resetPassword(
            @AuthUser Long actorId,
            @PathVariable Long userId,
            @Valid @RequestBody PasswordResetRequest request) {
        userService.resetPassword(actorId, userId, request.getNewPassword());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "계정 사용 시작",
            description = "정지를 풀어 복귀시킨다. 타 병원 이직이나 본인 탈퇴로 정지된 직원은 새 사원번호를 넣어야 한다. "
                    + "예전에 누구라도 쓴 사원번호는 넣을 수 없다. "
                    + "승인 대기 중에 정지된 직원과 소속 병원이 없는 직원은 바로 쓸 수 없고 승인 대기로 간다. "
                    + "승인 대기 중인 직원에게 이 병원의 정지가 남아 있으면 그 정지만 끝내고 계정은 승인 대기로 둔다. "
                    + "퇴직한 직원도 정지만 끝나고 퇴직 상태는 그대로다")
    @PostMapping("/{userId}/activate")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> activateUser(@AuthUser Long actorId, @PathVariable Long userId,
                                             @Valid @RequestBody(required = false) AccountReturnRequest request) {
        suspensionService.restore(actorId, userId, request == null ? null : request.employeeNo());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "계정 정지",
            description = "사유를 넣지 않으면 기타로 남긴다. 다른 병원에도 소속된 직원은 지금 병원만 정지한다. 타 병원 이직이면 이 병원에서 받은 업무 권한을 회수한다. "
                    + "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{userId}/deactivate")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> deactivateUser(@AuthUser Long actorId, @PathVariable Long userId,
                                               @Valid @RequestBody(required = false) AccountSuspensionRequest request) {
        suspensionService.suspend(actorId, userId,
                request == null ? SuspensionReason.OTHER : request.reason(), request == null ? null : request.note());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "퇴직 처리",
            description = "부여한 업무 권한을 회수하고 등록한 서명의 사용을 끝낸다. 다른 병원에도 소속된 직원은 지금 병원만 그만둔 것으로 처리한다. 원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. "
                    + "자기 계정과 마지막 시스템 관리자는 할 수 없다. 정지는 퇴직해도 끝나지 않고 시스템 관리자가 풀어야 끝난다")
    @PostMapping("/{userId}/retire")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> retireUser(@AuthUser Long actorId, @PathVariable Long userId) {
        suspensionService.retire(actorId, userId);
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "재입사 처리",
            description = "퇴직한 계정만 할 수 있고 이전 업무 권한은 되살리지 않는다. 예전에 누구라도 쓴 사원번호는 넣을 수 없다. "
                    + "정지가 남은 병원은 시스템 관리자가 정지를 풀어야 승인할 수 있다")
    @PostMapping("/{userId}/rehire")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<UserResponse> requestRehire(
            @AuthUser Long actorId,
            @PathVariable Long userId,
            @Valid @RequestBody UserRehireRequest request) {
        return ResponseEntity.ok(UserResponse.from(userService.requestRehire(actorId, userId, request)));
    }

    @Operation(summary = "근무 이력 조회")
    @GetMapping("/{userId}/employment-histories")
    @AuthRole(roles = {"ADMIN", "DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<List<EmploymentHistoryResponse>> getEmploymentHistories(@PathVariable Long userId) {
        List<EmploymentHistoryResponse> response = userService.getEmploymentHistories(userId);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "부서별 직원 조회", description = "로그인 아이디와 주소와 생년월일은 시스템 관리자에게만 준다. 연락처와 이메일은 시스템 관리자가 아니면 일부를 가린다")
    @GetMapping("/department/{departmentId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<List<UserResponse>> getUsersByDepartment(@PathVariable Long departmentId) {
        List<UserEntity> users = userService.getUsersByDepartmentInInstitution(departmentId);
        List<UserResponse> response = users.stream()
                .map(user -> UserResponse.forColleague(user, TenantContext.isAdmin()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "직군별 직원 조회", description = "로그인 아이디와 주소와 생년월일은 시스템 관리자에게만 준다. 연락처와 이메일은 시스템 관리자가 아니면 일부를 가린다")
    @GetMapping("/role/{role}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<List<UserResponse>> getUsersByRole(@PathVariable RoleType role) {
        List<UserEntity> users = userService.getUsersByRoleInInstitution(role);
        List<UserResponse> response = users.stream()
                .map(user -> UserResponse.forColleague(user, TenantContext.isAdmin()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "가입 승인 대기 직원 조회",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. 연락처와 이메일은 시스템 관리자가 아니면 일부를 가린다")
    @GetMapping("/approved/waitlist")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<List<WaitUserResponse>> getUsersToBeApproved(@AuthUser Long actorId) {
        List<UserEntity> users = userService.getUsersToBeApproved(actorId);
        List<WaitUserResponse> response = users.stream()
                .map(WaitUserResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "가입 승인과 직군 지정",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. "
                    + "시스템 관리자가 아닌 역할은 소속 병원을 하나 이상 보내야 한다. "
                    + "부서가 없거나 그 병원에서 쓰지 않는 부서이면 400 이다. 이미 승인했거나 정지한 직원도 400 이다. "
                    + "정지가 끝나지 않은 병원으로 승인하면 400 이다. 시스템 관리자 역할은 어느 병원이든 정지가 남아 있으면 400 이다. "
                    + "소속 병원이 없으면 시스템 관리자가 보낸 요청은 400 이고 원무가 보낸 요청은 403 이다")
    @PostMapping("/approved/role")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> approvedRole(@AuthUser Long actorId, @Valid @RequestBody WaitApprovedRequest request) {
        userService.approveUserWithInstitutions(actorId, request);
        return ResponseEntity.ok().build();
    }

    private void requireSelfOrAdmin(Long actorId, Long userId, Authentication authentication) {
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ADMIN".equals(authority.getAuthority().replace("ROLE_", "")));
        if (!admin && !userId.equals(actorId)) {
            throw new ForbiddenException("본인 정보만 수정할 수 있습니다.");
        }
    }
}
