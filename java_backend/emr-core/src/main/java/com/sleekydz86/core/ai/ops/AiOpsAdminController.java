package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "AI 운영 관리")
@RestController
@RequestMapping("/api/admin/ai")
public class AiOpsAdminController {

    private final AiOpsAdminService service;

    public AiOpsAdminController(AiOpsAdminService service) {
        this.service = service;
    }

    @Operation(summary = "AI 기능 상태 조회")
    @GetMapping("/status")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(service.status());
    }

    @Operation(summary = "최근 AI 호출 기록 조회")
    @GetMapping("/calls")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<Map<String, Object>>> calls(@RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(service.recentCalls(limit));
    }

    @Operation(summary = "AI 작업 실행 기록 조회")
    @GetMapping("/job-runs")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<Map<String, Object>>> jobRuns(@RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(service.jobRuns(limit));
    }

    @Operation(summary = "AI 기능 사용 여부 변경")
    @PutMapping("/controls")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> updateControl(@AuthUser Long userId,
            @Valid @RequestBody AiControlUpdateRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(service.updateControl(userId, request, httpRequest.getRemoteAddr(),
                httpRequest.getHeader("User-Agent")));
    }

    @Operation(summary = "AI 검토 대기 항목 조회")
    @GetMapping("/review-items")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<Map<String, Object>>> reviewItems(
            @RequestParam(defaultValue = "PENDING") String status, @RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(service.reviewItems(status, limit));
    }

    @Operation(summary = "AI 검토 항목 승인 또는 거절")
    @PostMapping("/review-items/{itemId}/decision")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> decide(@AuthUser Long userId, @PathVariable long itemId,
            @Valid @RequestBody AiReviewDecisionRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(service.decideReviewItem(userId, itemId, request, httpRequest.getRemoteAddr(),
                httpRequest.getHeader("User-Agent")));
    }
}
