package com.sleekydz86.domain.user.entity;

import com.sleekydz86.domain.common.tenant.NotInstitutionOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "MedicalProfessional")
@Table(name = "medical_professional")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@NotInstitutionOwned
public class MedicalProfessionalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "professional_id")
    private Long professionalId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "created_by", updatable = false)
    private Long createdBy;

    public static MedicalProfessionalEntity create(Long createdBy) {
        MedicalProfessionalEntity professional = new MedicalProfessionalEntity();
        professional.createdAt = LocalDateTime.now();
        professional.createdBy = createdBy;
        return professional;
    }
}
