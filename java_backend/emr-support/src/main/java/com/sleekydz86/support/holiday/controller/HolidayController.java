package com.sleekydz86.support.holiday.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.support.holiday.dto.HolidayRequest;
import com.sleekydz86.support.holiday.dto.HolidayResponse;
import com.sleekydz86.support.holiday.service.HolidayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "휴일")
@RestController
@RequestMapping("/api/holiday")
@RequiredArgsConstructor
public class HolidayController {

    private final HolidayService holidayService;

    @Operation(summary = "휴일 등록", description = "공휴일은 모든 병원이 함께 쓰며 관리자만 등록할 수 있다. 병원 휴진은 지금 고른 병원에만 적용되며 다른 병원에는 영향을 주지 않는다. 병원은 로그인 정보로 정하며 같은 날짜를 다시 등록하면 409 이다.")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> register(@RequestBody HolidayRequest req) {
        HolidayResponse dto = holidayService.registerHoliday(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "휴일 등록 성공",
                "data", dto
        ));
    }

    @Operation(summary = "휴일 수정", description = "공휴일은 모든 병원이 함께 쓰며 관리자만 수정할 수 있다. 병원 휴진은 지금 고른 병원에만 적용되며 다른 병원에는 영향을 주지 않는다. 공휴일과 병원 휴진은 서로 바꿀 수 없다.")
    @PutMapping("/{id}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> update(
            @PathVariable Long id,
            @RequestBody HolidayRequest req) {
        HolidayResponse dto = holidayService.updateHoliday(id, req);
        return ResponseEntity.ok(Map.of(
                "message", "휴일 수정 성공",
                "data", dto
        ));
    }

    @Operation(summary = "휴일 삭제", description = "공휴일은 모든 병원이 함께 쓰며 관리자만 삭제할 수 있다. 병원 휴진은 지금 고른 병원에만 적용되며 다른 병원에는 영향을 주지 않는다.")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @DeleteMapping("/{id}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public ResponseEntity<Map<String, Object>> delete(@PathVariable Long id) {
        holidayService.deleteHoliday(id);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).body(Map.of(
                "message", "휴일 삭제 성공"
        ));
    }

    @Operation(summary = "기간별 휴일 조회", description = "공휴일과 지금 고른 병원의 휴진만 준다. period 는 day 또는 year 이고 number 는 20270101 또는 2027 처럼 적는다.")
    @GetMapping("/{period}/{number}")
    public ResponseEntity<Map<String, Object>> list(
            @PathVariable String period,
            @PathVariable String number) {
        List<HolidayResponse> list = holidayService.listByPeriod(period, number);
        return ResponseEntity.ok(Map.of(
                "message", "휴일 목록 조회 성공",
                "data", list
        ));
    }
}

