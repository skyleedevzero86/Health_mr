package com.sleekydz86.domain.favorite.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.favorite.dto.WorkSiteRequest;
import com.sleekydz86.domain.favorite.dto.WorkSiteResponse;
import com.sleekydz86.domain.favorite.service.WorkSiteService;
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

@RestController
@RequestMapping("/api/work-sites")
@RequiredArgsConstructor
public class WorkSiteController {

    private final WorkSiteService service;

    @GetMapping
    @AuthRole
    public List<WorkSiteResponse> findAll(@AuthUser Long actorId) {
        return service.findAll(actorId);
    }

    @PostMapping
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<WorkSiteResponse> create(@AuthUser Long actorId, @Valid @RequestBody WorkSiteRequest request) {
        return service.create(actorId, request);
    }

    @PutMapping("/{siteId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<WorkSiteResponse> update(@AuthUser Long actorId, @PathVariable Long siteId,
            @Valid @RequestBody WorkSiteRequest request) {
        return service.update(actorId, siteId, request);
    }

    @DeleteMapping("/{siteId}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<WorkSiteResponse> remove(@AuthUser Long actorId, @PathVariable Long siteId) {
        return service.remove(actorId, siteId);
    }
}
