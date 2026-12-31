package com.sleekydz86.domain.user.dto;

import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.user.type.Gender;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import java.time.LocalDate;

@Getter
public class UserUpdateRequest {

    @Size(max = 50)
    private String name;

    private Gender gender;

    @Size(max = 200)
    private String address;

    @Pattern(regexp = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", message = "유효한 이메일을 입력해주세요.")
    @Size(max = 100)
    private String email;

    @Schema(description = "본인이 이메일을 바꿀 때만 필요한 지금 비밀번호", accessMode = Schema.AccessMode.WRITE_ONLY)
    @Size(max = 100)
    private String currentPassword;

    @Schema(description = "본인이 이메일을 바꿀 때만 필요하며 새 이메일로 받은 인증 코드", accessMode = Schema.AccessMode.WRITE_ONLY)
    @Size(max = 10)
    private String emailCode;

    @Pattern(regexp = "^01[0-9]-[0-9]{4}-[0-9]{4}$", message = "핸드폰 번호의 양식을 확인해주세요.")
    @Size(max = 20)
    private String telNum;

    private LocalDate birth;

    private LocalDate hireDate;

    private Long departmentId;

    public Email getEmailValueObject() {
        return email != null ? Email.of(email) : null;
    }

    public PhoneNumber getTelNumValueObject() {
        return telNum != null ? PhoneNumber.of(telNum) : null;
    }
}

