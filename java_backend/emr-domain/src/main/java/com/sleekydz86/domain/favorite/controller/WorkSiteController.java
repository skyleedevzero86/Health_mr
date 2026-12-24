package com.sleekydz86.domain.favorite.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.favorite.dto.WorkSiteRequest;
import com.sleekydz86.domain.favorite.dto.WorkSiteResponse;
import com.sleekydz86.domain.favorite.service.WorkSiteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "업무 사이트 즐겨찾기")
@RestController
@RequestMapping("/api/work-sites")
@RequiredArgsConstructor
public class WorkSiteController {

    private final WorkSiteService service;

    @Operation(summary = "업무 사이트 목록 조회")
    @GetMapping
    @AuthRole
    public List<WorkSiteResponse> findAll(@AuthUser Long actorId) {
        return service.findAll(actorId);
    }

    @Operation(summary = "업무 사이트 등록",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<WorkSiteResponse> create(@AuthUser Long actorId, @Valid @RequestBody WorkSiteRequest request) {
        return service.create(actorId, request);
    }

    @Operation(summary = "업무 사이트 수정",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/{siteId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<WorkSiteResponse> update(@AuthUser Long actorId, @PathVariable Long siteId,
            @Valid @RequestBody WorkSiteRequest request) {
        return service.update(actorId, siteId, request);
    }

    @Operation(summary = "업무 사이트 삭제",
            description = "원무도 STAFF_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @DeleteMapping("/{siteId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<WorkSiteResponse> remove(@AuthUser Long actorId, @PathVariable Long siteId) {
        return service.remove(actorId, siteId);
    }
}
