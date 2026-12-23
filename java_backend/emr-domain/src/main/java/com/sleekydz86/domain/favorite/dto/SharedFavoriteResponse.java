package com.sleekydz86.domain.favorite.dto;

import com.sleekydz86.domain.user.type.RoleType;

import java.util.List;

public record SharedFavoriteResponse(String menuKey, List<RoleType> roles) {
}
