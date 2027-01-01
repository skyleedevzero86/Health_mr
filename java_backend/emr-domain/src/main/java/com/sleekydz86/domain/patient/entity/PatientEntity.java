package com.sleekydz86.domain.patient.entity;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.common.valueobject.ResidentRegistrationNumber;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import java.time.LocalDate;

@Entity(name = "Patient")
@DynamicUpdate
@EntityListeners(PatientBlindIndexListener.class)
@Table(uniqueConstraints = {
        @UniqueConstraint(name = PatientEntity.RRN_HMAC_UNIQUE, columnNames = "rrn_hmac")
}, indexes = {
        @Index(name = "idx_patient_tel_hmac", columnList = "tel_hmac"),
        @Index(name = "idx_patient_email_hmac", columnList = "email_hmac")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PatientEntity extends BaseEntity {

    public static final String RRN_HMAC_UNIQUE = "uk_patient_rrn_hmac";
    public static final byte PASSPORT_ENC_VERSION = 1;

    @Id
    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "patient_no", nullable = false, unique = true, length = 8))
    private PatientNumber patientNo;

    @Column(name = "patient_name", nullable = false)
    @NotBlank
    @Size(max = 50)
    private String patientName;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "patient_rrn", nullable = false, length = 500))
    private ResidentRegistrationNumber patientRrn;

    @Column(name = "patient_gender", nullable = false)
    @NotBlank
    @Size(max = 10)
    private String patientGender;

    @Column(name = "patient_birth")
    private LocalDate patientBirth;

    @Column(name = "patient_address")
    @Size(max = 200)
    private String patientAddress;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "patient_email", nullable = false, length = 500))
    private Email patientEmail;

    @Embedded
    @AttributeOverride(name = "value", column = @Column(name = "patient_tel", nullable = false, length = 500))
    private PhoneNumber patientTel;

    @Column(name = "patient_foreign", nullable = false, length = 1)
    private Boolean isForeign;

    @Convert(converter = PassportEncryptedConverter.class)
    @Column(name = "patient_passport", columnDefinition = "VARCHAR(500)")
    @Size(max = 50)
    private String patientPassport;

    @Column(name = "passport_enc_version")
    private Byte passportEncVersion;

    @Column(name = "rrn_hmac", length = 64)
    private String rrnHmac;

    @Column(name = "tel_hmac", length = 64)
    private String telHmac;

    @Column(name = "email_hmac", length = 64)
    private String emailHmac;

    @Column(name = "passport_hmac", length = 64)
    private String passportHmac;

    @Column(name = "patient_hypass_YN", length = 1)
    private Boolean hasHypass;

    @Column(name = "patient_last_visit")
    private LocalDate patientLastVisit;

    @Size(max = 50)
    private String guardian;

    @Builder
    private PatientEntity(
            PatientNumber patientNo,
            String patientName,
            ResidentRegistrationNumber patientRrn,
            String patientGender,
            LocalDate patientBirth,
            String patientAddress,
            Email patientEmail,
            PhoneNumber patientTel,
            Boolean isForeign,
            String patientPassport,
            Boolean hasHypass,
            LocalDate patientLastVisit,
            String guardian
    ) {
        this.patientNo = patientNo;
        this.patientName = patientName;
        this.patientRrn = patientRrn;
        this.patientGender = patientGender;
        this.patientBirth = patientBirth;
        this.patientAddress = patientAddress;
        this.patientEmail = patientEmail;
        this.patientTel = patientTel;
        this.isForeign = isForeign != null ? isForeign : false;
        this.patientPassport = patientPassport;
        this.hasHypass = hasHypass;
        this.patientLastVisit = patientLastVisit;
        this.guardian = guardian;
    }

    public void updateLastVisit() {
        this.patientLastVisit = LocalDate.now();
    }

    public void applyPassportEncryptionVersion() {
        boolean hasPassport = patientPassport != null && !patientPassport.isEmpty();
        this.passportEncVersion = hasPassport ? Byte.valueOf(PASSPORT_ENC_VERSION) : null;
    }

    public void applyBlindIndexes(String rrnHmac, String telHmac, String emailHmac, String passportHmac) {
        this.rrnHmac = rrnHmac;
        this.telHmac = telHmac;
        this.emailHmac = emailHmac;
        this.passportHmac = passportHmac;
    }

    public void updateInfo(String name, String address, Email email, PhoneNumber tel) {
        if (name != null && !name.isBlank()) {
            this.patientName = name;
        }
        if (address != null) {
            this.patientAddress = address;
        }
        if (email != null) {
            this.patientEmail = email;
        }
        if (tel != null) {
            this.patientTel = tel;
        }
    }

    public void changeEmail(Email newEmail) {
        if (newEmail == null) {
            throw new IllegalArgumentException("이메일은 필수입니다.");
        }
        this.patientEmail = newEmail;
    }

    public void changePhoneNumber(PhoneNumber newPhoneNumber) {
        if (newPhoneNumber == null) {
            throw new IllegalArgumentException("전화번호는 필수입니다.");
        }
        this.patientTel = newPhoneNumber;
    }

    public void setForeign(boolean isForeign) {
        if (!isForeign && UnreadableValue.is(patientPassport)) {
            throw new BusinessException("여권번호를 해독할 수 없는 환자입니다. 여권을 확인해 복구한 뒤 외국인 표시를 바꿔 주세요.");
        }
        this.isForeign = isForeign;
        if (!isForeign) {
            this.patientPassport = null;
        }
    }

    public void setHypass(boolean hasHypass) {
        this.hasHypass = hasHypass;
    }

    public void setGuardian(String guardian) {
        this.guardian = guardian;
    }

    public boolean isForeign() {
        return Boolean.TRUE.equals(isForeign);
    }

    public boolean hasHypass() {
        return Boolean.TRUE.equals(hasHypass);
    }

    public Long getPatientNoValue() {
        return patientNo != null ? patientNo.getValue() : null;
    }

    public String getPatientRrnValue() {
        return patientRrn != null ? patientRrn.getValue() : null;
    }

    public String getPatientEmailValue() {
        return patientEmail != null ? patientEmail.getValue() : null;
    }

    public String getPatientTelValue() {
        return patientTel != null ? patientTel.getValue() : null;
    }

    public String getPatientForeignValue() {
        return isForeign != null && isForeign ? "Y" : "N";
    }

    public String getPatientHypassYNValue() {
        return hasHypass != null && hasHypass ? "Y" : "N";
    }
}

