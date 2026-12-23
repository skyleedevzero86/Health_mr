package com.sleekydz86.domain.favorite.dto;

import com.sleekydz86.domain.user.type.RoleType;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record SharedFavoriteRequest(
        @NotEmpty(message = "즐겨찾기를 볼 권한을 하나 이상 골라 주세요.") Set<@NotNull RoleType> roles
) {
}
