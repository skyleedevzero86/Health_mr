package com.sleekydz86.domain.favorite.dto;

import com.sleekydz86.domain.user.type.RoleType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record WorkSiteRequest(
        @NotBlank(message = "사이트 이름을 입력해 주세요.")
        @Size(max = 50, message = "사이트 이름은 50자까지 쓸 수 있습니다.") String name,
        @NotBlank(message = "사이트 주소를 입력해 주세요.")
        @Size(max = 500, message = "사이트 주소는 500자까지 쓸 수 있습니다.") String url,
        @NotEmpty(message = "사이트를 볼 권한을 하나 이상 골라 주세요.") Set<@NotNull RoleType> roles
) {
}
