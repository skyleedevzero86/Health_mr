package com.sleekydz86.domain.auth.controller;

import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.auth.dto.*;
import com.sleekydz86.domain.auth.service.AuthService;
import com.sleekydz86.domain.auth.service.StaffInviteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@Tag(name = "인증")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final StaffInviteService staffInviteService;

    @Operation(summary = "회원 가입 신청",
            description = "초대코드와 본인 이메일로 받은 인증 코드가 모두 맞아야 한다. 초대받은 병원과 그 병원이 쓰는 부서로만 가입한다. "
                    + "가입하면 승인 대기 상태가 되고 역할은 관리자가 승인할 때 정한다. 초대코드는 한 번 가입하면 없어진다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest request) {
        authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("message", "회원가입 성공"));
    }

    @Operation(summary = "초대코드 확인",
            description = "로그인 없이 부른다. 맞는 초대코드일 때만 그 병원 이름과 고를 수 있는 부서를 돌려준다")
    @PostMapping("/invite/check")
    public ResponseEntity<StaffInviteTarget> checkInvite(@Valid @RequestBody StaffInviteCodeRequest request) {
        return ResponseEntity.ok(staffInviteService.describe(request.inviteCode()));
    }

    @Operation(summary = "가입할 이메일로 인증 코드 받기",
            description = "로그인 없이 부른다. 맞는 초대코드일 때만 보낸다. 같은 초대코드로는 1분에 한 번만 보낸다")
    @PostMapping("/invite/email-code")
    public ResponseEntity<Map<String, String>> sendInviteEmailCode(@Valid @RequestBody StaffInviteEmailRequest request) {
        authService.sendSignupEmailCode(request.inviteCode(), request.email());
        return ResponseEntity.ok(Map.of("message", "인증 코드를 보냈습니다."));
    }

    @Operation(summary = "로그인",
            description = "액세스 토큰과 갱신 토큰을 돌려준다. 이 문서의 Authorize 에는 액세스 토큰을 넣는다")
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        TokenResponse tokenResponse = authService.login(request);
        return ResponseEntity.ok(tokenResponse);
    }

    @Operation(summary = "로그아웃")
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(
            @AuthUser Long userId,
            @Valid @RequestBody LogoutRequest request) {
        authService.logout(request.getToken(), request.getRefreshToken());
        return ResponseEntity.ok(Map.of("message", "로그아웃 성공"));
    }

    @Operation(summary = "액세스 토큰 갱신")
    @PostMapping("/refresh")
    public ResponseEntity<RefreshTokenResponse> refreshToken(
            @Valid @RequestBody RefreshTokenRequest request) {
        TokenResponse tokenResponse = authService.refreshToken(request.getRefreshToken());
        return ResponseEntity.ok(RefreshTokenResponse.of(
                tokenResponse.accessToken(),
                tokenResponse.refreshToken()
        ));
    }

    @Operation(summary = "비밀번호 재설정 메일 요청",
            description = "로그인 없이 부른다. 아이디와 이메일이 모두 맞고 쓸 수 있는 계정일 때만 인증 코드를 보낸다. "
                    + "가입 여부가 드러나지 않도록 응답은 늘 같다. 같은 아이디로는 1분에 한 번만 보낸다")
    @PostMapping("/password/reset-request")
    public ResponseEntity<Map<String, String>> requestPasswordReset(
            @Valid @RequestBody PasswordResetRequest request) {
        authService.requestPasswordReset(request.getLoginId(), request.getEmail());
        return ResponseEntity.ok(Map.of("message", "입력한 정보가 맞으면 이메일로 인증 코드를 보냅니다."));
    }

    @Operation(summary = "비밀번호 재설정",
            description = "로그인 없이 부른다. 인증 코드는 한 번만 쓸 수 있고 한 시간에 다섯 번까지 확인한다. 바꾸면 모든 곳에서 로그아웃된다")
    @PostMapping("/password/reset")
    public ResponseEntity<Map<String, String>> resetPassword(
            @Valid @RequestBody PasswordResetConfirmRequest request) {
        authService.resetPassword(request.getLoginId(), request.getEmail(), request.getCode(), request.getNewPassword());
        return ResponseEntity.ok(Map.of("message", "비밀번호가 재설정되었습니다."));
    }
}

