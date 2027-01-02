package com.sleekydz86.fhir.patientchange;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "HL7 v2 연계")
@RestController
@RequestMapping("/api/interop/hl7v2/patient-changes")
@RequiredArgsConstructor
public class PatientChangeController {

    private final PatientChangeService service;

    @Operation(summary = "받은 환자 정보 확인 목록",
            description = "HL7 로 받은 환자 정보를 상태별로 최근 것부터 준다. 이름과 생년월일은 넣지 않는다. 한 쪽은 100건까지다")
    @GetMapping
    @AuthRole({"MEDICAL_RECORDS"})
    public ResponseEntity<Page<PatientChangeRow>> list(
            @RequestParam(value = "status", defaultValue = "PENDING") PatientChangeStatus status,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(service.list(status, page, size));
    }

    @Operation(summary = "받은 환자 정보와 지금 정보 비교",
            description = "받은 값과 지금 값을 나란히 주고 반영할 수 없으면 까닭을 함께 준다. 생년월일과 성별은 표시만 한다. 조회 기록을 남긴다")
    @GetMapping("/{changeId}")
    @AuthRole({"MEDICAL_RECORDS"})
    public ResponseEntity<PatientChangeDetail> read(@AuthUser Long userId, @Parameter(description = "확인 기록 번호") @PathVariable("changeId") Long changeId) {
        return ResponseEntity.ok(service.read(userId, changeId));
    }

    @Operation(summary = "받은 이름 반영",
            description = "환자 이름만 바꾼다. 환자를 확실히 알 수 없거나 더 나중 정보가 있으면 400 으로 막는다. "
                    + "이미 확인했거나 그사이 이름이 바뀌었으면 409 로 거절한다")
    @ApiResponse(responseCode = "204", description = "반영됨")
    @PostMapping("/{changeId}/apply")
    @AuthRole({"MEDICAL_RECORDS"})
    public ResponseEntity<Void> apply(@AuthUser Long userId, @Parameter(description = "확인 기록 번호") @PathVariable("changeId") Long changeId,
                                      @Valid @RequestBody ApplyPatientChangeRequest request) {
        service.apply(userId, changeId, request);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "받은 환자 정보를 반영하지 않음", description = "환자 정보를 그대로 두고 사유를 남긴다. 이미 확인한 기록은 409 로 거절한다")
    @ApiResponse(responseCode = "204", description = "반영하지 않기로 함")
    @PostMapping("/{changeId}/reject")
    @AuthRole({"MEDICAL_RECORDS"})
    public ResponseEntity<Void> reject(@AuthUser Long userId, @Parameter(description = "확인 기록 번호") @PathVariable("changeId") Long changeId,
                                       @Valid @RequestBody RejectPatientChangeRequest request) {
        service.reject(userId, changeId, request);
        return ResponseEntity.noContent().build();
    }
}
