package com.sleekydz86.emrclinical.treatment.inpatient.statistics.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.dto.InpatientStatisticsByRegionResponse;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.dto.InpatientStatisticsByYearResponse;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.dto.InpatientStatisticsRequest;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.dto.InpatientStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.service.InpatientStatisticsImportService;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.service.InpatientStatisticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

@Tag(name = "입원 통계")
@RestController
@RequestMapping("/api/treatment/inpatient-statistics")
@RequiredArgsConstructor
public class InpatientStatisticsController {

    private final InpatientStatisticsService statisticsService;
    private final InpatientStatisticsImportService importService;

    @Operation(summary = "입원 통계 검색", description = "급여일수는 내원한 날과 약을 처방한 날을 합치고 겹친 날은 하루로 셉니다. 취소한 처방은 빼고 셉니다.")
    @GetMapping("/search")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getStatistics(
            @RequestParam String year,
            @RequestParam(required = false) String institutionType,
            @RequestParam(required = false) String regionCode) {

        InpatientStatisticsRequest request = InpatientStatisticsRequest.builder()
                .year(year)
                .institutionType(institutionType)
                .regionCode(regionCode)
                .build();

        InpatientStatisticsResponse response = statisticsService.getStatistics(request);

        return ResponseEntity.ok(Map.of(
                "message", "조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "연도별 입원 통계 조회", description = "급여일수는 내원한 날과 약을 처방한 날을 합치고 겹친 날은 하루로 셉니다. 취소한 처방은 빼고 셉니다.")
    @GetMapping("/by-year")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getStatisticsByYear(
            @RequestParam String year) {

        InpatientStatisticsByYearResponse response = statisticsService.getStatisticsByYear(year);

        return ResponseEntity.ok(Map.of(
                "message", "조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "지역별 입원 통계 조회", description = "급여일수는 내원한 날과 약을 처방한 날을 합치고 겹친 날은 하루로 셉니다. 취소한 처방은 빼고 셉니다.")
    @GetMapping("/by-region")
    @AuthRole({"STAFF", "ADMIN", "DOCTOR"})
    public ResponseEntity<Map<String, Object>> getStatisticsByRegion(
            @RequestParam String year,
            @RequestParam String regionCode) {

        InpatientStatisticsByRegionResponse response =
                statisticsService.getStatisticsByRegion(year, regionCode);

        return ResponseEntity.ok(Map.of(
                "message", "조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "입원 통계 엑셀 가져오기", description = "공단 건강보험대상자 진료실적 엑셀을 제목 줄로 칸을 찾아 넣습니다. 연도와 시도와 진료형태가 같은 줄만 바꾸고 나머지는 그대로 둡니다. 단위가 천원인 파일은 원으로 바꾸어 저장합니다. 맞는 칸이 없으면 거절합니다.")
    @PostMapping("/import")
    @AuthRole({"ADMIN"})
    public ResponseEntity<Map<String, Object>> importFromXls(
            @RequestParam("file") MultipartFile file) {
        try {
            String tempFilePath = saveTempFile(file);
            importService.importFromXls(tempFilePath);

            Files.deleteIfExists(Paths.get(tempFilePath));

            return ResponseEntity.ok(Map.of(
                    "message", "데이터 임포트 성공"
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "데이터 임포트 실패",
                    "error", e.getMessage()
            ));
        }
    }

    private String saveTempFile(MultipartFile file) throws IOException {
        String tempDir = System.getProperty("java.io.tmpdir");
        String fileName = "inpatient_statistics_" + System.currentTimeMillis() + ".xls";
        Path tempPath = Paths.get(tempDir, fileName);
        Files.write(tempPath, file.getBytes());
        return tempPath.toString();
    }
}

