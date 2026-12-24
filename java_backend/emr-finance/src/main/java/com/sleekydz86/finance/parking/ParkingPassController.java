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

@RestController
@RequestMapping("/api/parking-passes")
@RequiredArgsConstructor
public class ParkingPassController {

    private final FinancePermissionService financePermissionService;
    private final ParkingPassService service;

    @PostMapping
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_ISSUE"})
    public ResponseEntity<PassResponse> issue(@AuthUser Long userId, @RequestBody IssueRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_ISSUE);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(PassResponse.of(service.issue(userId, request.certificateId(), request.vehicleNo())));
    }

    @GetMapping
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW"})
    public ResponseEntity<Page<PassResponse>> list(
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(service.list(date, page, size).map(PassResponse::of));
    }

    @GetMapping("/{passId}")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW"})
    public ResponseEntity<PassResponse> get(@PathVariable("passId") Long passId) {
        return ResponseEntity.ok(PassResponse.of(service.get(passId)));
    }

    @PostMapping("/{passId}/use")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_USE"})
    public ResponseEntity<PassResponse> use(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                            @RequestBody VersionRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_USE);
        return ResponseEntity.ok(PassResponse.of(service.use(userId, passId, request.version())));
    }

    @PostMapping("/{passId}/cancel")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_CANCEL"})
    public ResponseEntity<PassResponse> cancel(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                               @RequestBody CancelRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_CANCEL);
        return ResponseEntity.ok(PassResponse.of(service.cancel(userId, passId, request.version(), request.reason())));
    }

    @PostMapping("/{passId}/vehicle-correction")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "PARKING_CORRECT"})
    public ResponseEntity<PassResponse> correctVehicle(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                                       @RequestBody CorrectVehicleRequest request) {
        financePermissionService.require(userId, FinancePermission.PARKING_CORRECT);
        return ResponseEntity.ok(PassResponse.of(service.correctVehicle(userId, passId, request.version(),
                request.vehicleNo(), request.reason())));
    }

    @PostMapping("/{passId}/vehicle-view")
    @AuthRole(value = {"STAFF"}, permissions = {"PARKING_VIEW", "VEHICLE_NUMBER_VIEW"})
    public ResponseEntity<VehicleViewResponse> viewVehicle(@AuthUser Long userId, @PathVariable("passId") Long passId,
                                                           @RequestBody VehicleViewRequest request) {
        return ResponseEntity.ok(new VehicleViewResponse(passId, service.viewVehicle(userId, passId, request.reason())));
    }
}
