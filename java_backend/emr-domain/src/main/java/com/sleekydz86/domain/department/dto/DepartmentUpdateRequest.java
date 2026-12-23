package com.sleekydz86.domain.department.dto;

import com.sleekydz86.domain.department.type.DepartmentType;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;

@Getter
public class DepartmentUpdateRequest {
    @Size(max = 100)
    @Pattern(regexp = ".*\\S.*", message = "부서명은 비울 수 없습니다.")
    private String name;

    @Size(max = 100)
    private String engName;

    private DepartmentType type;
}
