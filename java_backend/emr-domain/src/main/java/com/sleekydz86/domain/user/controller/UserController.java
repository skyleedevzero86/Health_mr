package com.sleekydz86.domain.user.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.domain.user.dto.*;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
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

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Page<UserResponse>> getAllUsers(
            @AuthUser Long actorId,
            @PageableDefault(size = 20, sort = "createdDate") Pageable pageable) {
        Page<UserEntity> users = userService.getAllUsers(actorId, pageable);
        Page<UserResponse> response = users.map(UserResponse::from);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{userId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<UserDetailResponse> getUserById(@PathVariable Long userId) {
        UserEntity user = userService.getUserInInstitution(userId);
        return ResponseEntity.ok(UserDetailResponse.from(user));
    }

    @PostMapping
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<UserResponse> createUser(@AuthUser Long actorId, @Valid @RequestBody UserCreateRequest request) {
        UserEntity user = userService.createUser(actorId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }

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

    @PutMapping("/{userId}/department")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<UserResponse> changeDepartment(@AuthUser Long actorId,
                                                         @PathVariable Long userId,
                                                         @Valid @RequestBody UserDepartmentRequest request) {
        return ResponseEntity.ok(UserResponse.from(userService.changeDepartment(actorId, userId, request.departmentId())));
    }

    @DeleteMapping("/{userId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> deleteUser(@AuthUser Long actorId, @PathVariable Long userId) {
        userService.deleteUser(actorId, userId);
        return ResponseEntity.noContent().build();
    }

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

    @PostMapping("/{userId}/reset-password")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> resetPassword(
            @AuthUser Long actorId,
            @PathVariable Long userId,
            @Valid @RequestBody PasswordResetRequest request) {
        userService.resetPassword(actorId, userId, request.getNewPassword());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{userId}/activate")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> activateUser(@AuthUser Long actorId, @PathVariable Long userId) {
        userService.activateUser(actorId, userId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{userId}/deactivate")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> deactivateUser(@AuthUser Long actorId, @PathVariable Long userId) {
        userService.deactivateUser(actorId, userId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{userId}/retire")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> retireUser(@AuthUser Long actorId, @PathVariable Long userId) {
        userService.retireUser(actorId, userId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{userId}/rehire")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<UserResponse> requestRehire(
            @AuthUser Long actorId,
            @PathVariable Long userId,
            @Valid @RequestBody UserRehireRequest request) {
        return ResponseEntity.ok(UserResponse.from(userService.requestRehire(actorId, userId, request)));
    }

    @GetMapping("/{userId}/employment-histories")
    @AuthRole(roles = {"ADMIN", "DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<List<EmploymentHistoryResponse>> getEmploymentHistories(@PathVariable Long userId) {
        List<EmploymentHistoryResponse> response = userService.getEmploymentHistories(userId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/department/{departmentId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<List<UserResponse>> getUsersByDepartment(@PathVariable Long departmentId) {
        List<UserEntity> users = userService.getUsersByDepartmentInInstitution(departmentId);
        List<UserResponse> response = users.stream()
                .map(UserResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/role/{role}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF"})
    public ResponseEntity<List<UserResponse>> getUsersByRole(@PathVariable RoleType role) {
        List<UserEntity> users = userService.getUsersByRoleInInstitution(role);
        List<UserResponse> response = users.stream()
                .map(UserResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/approved/waitlist")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<List<WaitUserResponse>> getUsersToBeApproved(@AuthUser Long actorId) {
        List<UserEntity> users = userService.getUsersToBeApproved(actorId);
        List<WaitUserResponse> response = users.stream()
                .map(WaitUserResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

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
