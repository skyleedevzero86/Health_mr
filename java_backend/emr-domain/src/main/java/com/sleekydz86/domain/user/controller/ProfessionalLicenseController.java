package com.sleekydz86.domain.user.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.user.dto.LicenseCloseRequest;
import com.sleekydz86.domain.user.dto.LicenseConfirmRequest;
import com.sleekydz86.domain.user.dto.LicenseLinkResponse;
import com.sleekydz86.domain.user.dto.LicenseRequest;
import com.sleekydz86.domain.user.dto.LicenseStatusRequest;
import com.sleekydz86.domain.user.service.ProfessionalLicenseService;
import com.sleekydz86.domain.user.type.ProfessionalLinkStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@Tag(name = "의료인 면허", description = "면허는 로그인 계정이 아니라 의료인에게 속한다. 요청과 본인 확인과 시스템 관리자 승인을 거쳐야 서명에 쓸 수 있다")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ProfessionalLicenseController {

    private static final int MAX_SIZE = 100;

    private final ProfessionalLicenseService licenseService;

    @Operation(summary = "직원의 면허 상태 조회",
            description = "가장 최근 연결 하나를 돌려주고 없으면 내용이 없다. 원무도 STAFF_MANAGE 권한이 있어야 한다. 면허 상태와 발급일과 처리 시각과 사유는 시스템 관리자에게만 보인다")
    @ApiResponse(responseCode = "200", description = "가장 최근 연결", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "204", description = "등록한 면허 없음")
    @GetMapping("/users/{userId}/license")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<LicenseLinkResponse> of(@AuthUser Long actorId, @PathVariable Long userId) {
        return licenseService.of(actorId, userId)
                .map(body -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Operation(summary = "의사 면허 등록 요청",
            description = "의사에게만 등록하고 자기 것은 할 수 없다. 같은 면허가 이미 있어도 저절로 같은 사람으로 보지 않으며 본인 확인과 시스템 관리자 승인을 거친다. "
                    + "승인 전 요청이 있으면 새 요청으로 바뀐다. 원무도 STAFF_MANAGE 권한이 있어야 한다")
    @ApiResponse(responseCode = "204", description = "요청됨", useReturnTypeSchema = true)
    @PostMapping("/users/{userId}/license")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Void> request(@AuthUser Long actorId, @PathVariable Long userId,
                                        @Valid @RequestBody LicenseRequest request) {
        licenseService.request(actorId, userId, request);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "내 면허 상태 조회", description = "의사 본인의 가장 최근 연결 하나를 돌려주고 없으면 내용이 없다")
    @ApiResponse(responseCode = "200", description = "가장 최근 연결", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "204", description = "등록한 면허 없음")
    @GetMapping("/my-license")
    @AuthRole(roles = {"DOCTOR"})
    public ResponseEntity<LicenseLinkResponse> mine(@AuthUser Long userId) {
        return licenseService.mine(userId)
                .map(body -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Operation(summary = "내 면허 본인 확인", description = "비밀번호를 다시 확인한다. 이 뒤에 시스템 관리자가 승인해야 서명에 쓸 수 있다")
    @PostMapping("/my-license/{linkId}/confirm")
    @AuthRole(roles = {"DOCTOR"})
    public ResponseEntity<LicenseLinkResponse> confirm(@AuthUser Long userId, @PathVariable Long linkId,
                                                       @Valid @RequestBody LicenseConfirmRequest request) {
        return ResponseEntity.ok(licenseService.confirm(userId, linkId, request.password()));
    }

    @Operation(summary = "면허 연결 목록",
            description = "지금 고른 병원 직원의 것을 최근 것부터 돌려준다. 같은 면허로 승인된 다른 계정은 수와 이름과 생년월일이 같은지만 알려 주고 병원과 근무 이력은 알려 주지 않는다")
    @GetMapping("/license-links")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Page<LicenseLinkResponse>> list(@RequestParam(defaultValue = "REQUESTED") ProfessionalLinkStatus status,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(licenseService.list(status, PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_SIZE),
                Sort.by(Sort.Direction.DESC, "linkId"))));
    }

    @Operation(summary = "면허 연결 승인",
            description = "신분증과 면허증을 직접 보고 승인한다. 외부 기관에 물어보지 않는다. 본인이 확인하지 않은 요청은 승인할 수 없다. 예전 계정의 권한과 서명은 옮기지 않는다")
    @ApiResponse(responseCode = "204", description = "승인됨", useReturnTypeSchema = true)
    @PostMapping("/license-links/{linkId}/approve")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> approve(@AuthUser Long actorId, @PathVariable Long linkId) {
        licenseService.approve(actorId, linkId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "면허 연결 거절과 끝내기", description = "승인 전이면 거절하고 승인된 것이면 끝낸다. 면허와 이미 발급한 문서는 지우지 않는다")
    @ApiResponse(responseCode = "204", description = "처리됨", useReturnTypeSchema = true)
    @PostMapping("/license-links/{linkId}/close")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> close(@AuthUser Long actorId, @PathVariable Long linkId,
                                      @Valid @RequestBody LicenseCloseRequest request) {
        licenseService.close(actorId, linkId, request.reason());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "면허 상태 바꾸기",
            description = "자격정지나 취소로 바꾸면 이 면허를 쓰는 모든 계정이 새로 서명할 수 없다. 퇴사와는 관계없으며 이미 발급한 문서는 바뀌지 않는다")
    @ApiResponse(responseCode = "204", description = "바뀜", useReturnTypeSchema = true)
    @PutMapping("/license-links/{linkId}/license-status")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Void> changeStatus(@AuthUser Long actorId, @PathVariable Long linkId,
                                             @Valid @RequestBody LicenseStatusRequest request) {
        licenseService.changeStatus(actorId, linkId, request.licenseStatus());
        return ResponseEntity.noContent().build();
    }
}
