package com.sleekydz86.domain.favorite.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.favorite.dto.SharedFavoriteRequest;
import com.sleekydz86.domain.favorite.dto.SharedFavoriteResponse;
import com.sleekydz86.domain.favorite.service.SharedFavoriteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/shared-favorites")
@RequiredArgsConstructor
public class SharedFavoriteController {

    private final SharedFavoriteService service;

    @GetMapping
    @AuthRole
    public List<SharedFavoriteResponse> findAll(@AuthUser Long actorId) {
        return service.findAll(actorId);
    }

    @PutMapping("/{menuKey}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<SharedFavoriteResponse> save(@AuthUser Long actorId, @PathVariable String menuKey,
            @Valid @RequestBody SharedFavoriteRequest request) {
        return service.save(actorId, menuKey, request.roles());
    }

    @DeleteMapping("/{menuKey}")
    @AuthRole(roles = {"ADMIN", "STAFF"})
    public List<SharedFavoriteResponse> remove(@AuthUser Long actorId, @PathVariable String menuKey) {
        return service.remove(actorId, menuKey);
    }
}
