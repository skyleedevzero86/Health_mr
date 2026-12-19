package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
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

@RestController
@RequestMapping("/api/admin/ai")
public class AiOpsAdminController {

    private final AiOpsAdminService service;

    public AiOpsAdminController(AiOpsAdminService service) {
        this.service = service;
    }

    @GetMapping("/status")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(service.status());
    }

    @GetMapping("/calls")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<Map<String, Object>>> calls(@RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(service.recentCalls(limit));
    }

    @GetMapping("/job-runs")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<Map<String, Object>>> jobRuns(@RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(service.jobRuns(limit));
    }

    @PutMapping("/controls")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> updateControl(@AuthUser Long userId,
            @Valid @RequestBody AiControlUpdateRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(service.updateControl(userId, request, httpRequest.getRemoteAddr(),
                httpRequest.getHeader("User-Agent")));
    }

    @GetMapping("/review-items")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<List<Map<String, Object>>> reviewItems(
            @RequestParam(defaultValue = "PENDING") String status, @RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(service.reviewItems(status, limit));
    }

    @PostMapping("/review-items/{itemId}/decision")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> decide(@AuthUser Long userId, @PathVariable long itemId,
            @Valid @RequestBody AiReviewDecisionRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(service.decideReviewItem(userId, itemId, request, httpRequest.getRemoteAddr(),
                httpRequest.getHeader("User-Agent")));
    }
}
