package com.sleekydz86.care.signature.controller;

import com.sleekydz86.care.signature.dto.MySignatureResponse;
import com.sleekydz86.care.signature.dto.SignatureRegisterRequest;
import com.sleekydz86.care.signature.dto.SignatureStopRequest;
import com.sleekydz86.care.signature.service.StaffSignatureService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "내 서명", description = "의사 본인의 서명 그림 관리. 인증서로 만든 전자서명이 아니며 관리자도 대신할 수 없음")
@RestController
@RequestMapping("/api/my-signature")
@RequiredArgsConstructor
public class MySignatureController {

    private final StaffSignatureService signatureService;

    @Operation(summary = "내 서명 상태와 이력 조회", description = "그림은 돌려주지 않음")
    @GetMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<MySignatureResponse> get(@AuthUser Long userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(signatureService.get(userId));
    }

    @Operation(summary = "내 서명 그림 조회", description = "지금 쓰는 서명만 PNG 로 돌려주고 조회 기록을 남김")
    @GetMapping(value = "/image", produces = MediaType.IMAGE_PNG_VALUE)
    @AuthRole({"DOCTOR"})
    public ResponseEntity<byte[]> image(@AuthUser Long userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG)
                .body(signatureService.image(userId));
    }

    @Operation(summary = "내 서명 등록과 변경", description = "비밀번호를 다시 확인함. 바꾸면 새 판을 만들고 예전 판은 지우지 않음")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<MySignatureResponse> register(@AuthUser Long userId,
                                                        @RequestBody SignatureRegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(signatureService.register(userId, request));
    }

    @Operation(summary = "내 서명 사용 중지", description = "비밀번호를 다시 확인함. 이력은 남음")
    @PostMapping("/stop")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<MySignatureResponse> stop(@AuthUser Long userId, @RequestBody SignatureStopRequest request) {
        return ResponseEntity.ok(signatureService.stop(userId, request.password()));
    }
}
