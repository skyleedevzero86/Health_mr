package com.sleekydz86.finance.timeline;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@Tag(name = "환자 진료 이력")
@RestController
@RequestMapping("/api/patients/{patientNo}/timeline")
@RequiredArgsConstructor
public class TimelineController {

    private final TimelineService timelineService;

    @Operation(summary = "환자의 진료 이력을 시간순으로 조회", description = "역할이 볼 수 있는 업무만 모은다. 수납은 금액이 아직 정해지지 않았는지를 함께 보낸다")
    @GetMapping
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TimelinePage timeline(@AuthUser Long userId, @PathVariable Long patientNo,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                 @RequestParam(required = false) Set<TimelineType> types,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return timelineService.getTimeline(userId, patientNo, from, to, types, page, size);
    }
}
