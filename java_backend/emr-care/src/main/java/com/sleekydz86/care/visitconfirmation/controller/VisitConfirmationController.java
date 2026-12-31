package com.sleekydz86.care.visitconfirmation.controller;

import com.sleekydz86.care.visitconfirmation.dto.VisitConfirmationRequest;
import com.sleekydz86.care.visitconfirmation.dto.VisitConfirmationResponse;
import com.sleekydz86.care.visitconfirmation.service.VisitConfirmationService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "진료확인서")
@RestController
@RequestMapping("/api/visit-confirmations")
@RequiredArgsConstructor
public class VisitConfirmationController {

    private final VisitConfirmationService confirmationService;

    @Operation(summary = "진료확인서 내용 조회", description = "의사와 간호사와 원무와 관리자가 본다. 조회 기록을 남긴다")
    @GetMapping("/{confirmationId}")
    @AuthRole({"DOCTOR", "NURSE", "STAFF", "ADMIN"})
    public ResponseEntity<VisitConfirmationResponse> get(@AuthUser Long userId,
            @Parameter(description = "진료확인서 번호") @PathVariable("confirmationId") Long confirmationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(confirmationService.get(userId, confirmationId));
    }

    @Operation(summary = "진료확인서 작성",
            description = "의사가 자기가 진료를 마친 기간으로만 쓴다. 그 기간에 마친 진료가 없으면 400 을 준다. 정식 문서는 따로 서명해서 발급한다")
    @ApiResponse(responseCode = "201", description = "작성됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<VisitConfirmationResponse> write(@AuthUser Long userId, @RequestParam("patientNo") Long patientNo,
                                                            @Valid @RequestBody VisitConfirmationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(confirmationService.write(userId, patientNo, request));
    }

    @Operation(summary = "진료확인서 고치기",
            description = "작성한 의사만 고친다. 읽었을 때의 수정 번호를 함께 보내고 그사이 바뀌었으면 409 를 준다. 이미 발급한 문서는 바뀌지 않는다")
    @PutMapping("/{confirmationId}")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<VisitConfirmationResponse> change(@AuthUser Long userId,
            @Parameter(description = "진료확인서 번호") @PathVariable("confirmationId") Long confirmationId,
            @Valid @RequestBody VisitConfirmationRequest request) {
        return ResponseEntity.ok(confirmationService.change(userId, confirmationId, request));
    }
}
