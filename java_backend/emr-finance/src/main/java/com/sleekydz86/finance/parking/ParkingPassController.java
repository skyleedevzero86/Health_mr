package com.sleekydz86.finance.parking;

import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.parking.ParkingPassDtos.CancelRequest;
import com.sleekydz86.finance.parking.ParkingPassDtos.CorrectVehicleRequest;
import com.sleekydz86.finance.parking.ParkingPassDtos.IssueRequest;
import com.sleekydz86.finance.parking.ParkingPassDtos.PassResponse;
import com.sleekydz86.finance.parking.ParkingPassDtos.VehicleViewRequest;
import com.sleekydz86.finance.parking.ParkingPassDtos.VehicleViewResponse;
import com.sleekydz86.finance.parking.ParkingPassDtos.VersionRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "주차 면제권")
@RestController
@RequestMapping("/api/parking-passes")
@RequiredArgsConstructor
public class ParkingPassController {

    private final FinancePermissionService financePermissionService;
    private final ParkingPassService service;

    @Operation(summary = "주차 면제권 발급",
            description = "원무도 PARKING_ISSUE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_ISSUE"})
    public ResponseEntity<PassResponse> issue(@AuthUser Long userId, @RequestBody IssueRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_ISSUE);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(PassResponse.of(service.issue(userId, request.certificateId(), request.vehicleNo())));
    }

    @Operation(summary = "주차 면제권 목록 조회")
    @GetMapping
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW"})
    public ResponseEntity<Page<PassResponse>> list(
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(service.list(date, page, size).map(PassResponse::of));
    }

    @Operation(summary = "주차 면제권 상세 조회")
    @GetMapping("/{passId}")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW"})
    public ResponseEntity<PassResponse> get(@PathVariable("passId") Long passId) {
        return ResponseEntity.ok(PassResponse.of(service.get(passId)));
    }

    @Operation(summary = "주차 면제권 사용 처리",
            description = "원무도 PARKING_USE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{passId}/use")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_USE"})
    public ResponseEntity<PassResponse> use(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                            @RequestBody VersionRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_USE);
        return ResponseEntity.ok(PassResponse.of(service.use(userId, passId, request.version())));
    }

    @Operation(summary = "주차 면제권 취소",
            description = "원무도 PARKING_CANCEL 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{passId}/cancel")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_CANCEL"})
    public ResponseEntity<PassResponse> cancel(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                               @RequestBody CancelRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_CANCEL);
        return ResponseEntity.ok(PassResponse.of(service.cancel(userId, passId, request.version(), request.reason())));
    }

    @Operation(summary = "주차 면제권 차량 번호 정정",
            description = "원무도 PARKING_CORRECT 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{passId}/vehicle-correction")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_CORRECT"})
    public ResponseEntity<PassResponse> correctVehicle(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                                       @RequestBody CorrectVehicleRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_CORRECT);
        return ResponseEntity.ok(PassResponse.of(service.correctVehicle(userId, passId, request.version(),
                request.vehicleNo(), request.reason())));
    }

    @Operation(summary = "주차 면제권 차량 번호 원문 조회")
    @PostMapping("/{passId}/vehicle-view")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "VEHICLE_NUMBER_VIEW"})
    public ResponseEntity<VehicleViewResponse> viewVehicle(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                                           @RequestBody VehicleViewRequest request) {
        return ResponseEntity.ok(new VehicleViewResponse(passId, service.viewVehicle(userId, passId, request.reason())));
    }
}
