package com.sleekydz86.domain.department.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.common.tenant.NotInstitutionOwned;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity(name = "InstitutionDepartment")
@Table(name = "institution_department",
        uniqueConstraints = @UniqueConstraint(name = "uk_institution_department", columnNames = {"institution_id", "department_id"}),
        indexes = @Index(name = "idx_institution_department_department", columnList = "department_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@NotInstitutionOwned
public class InstitutionDepartment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "institution_department_id", nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "institution_id", nullable = false, foreignKey = @ForeignKey(name = "fk_institution_department_institution"))
    private InstitutionEntity institution;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id", nullable = false, foreignKey = @ForeignKey(name = "fk_institution_department_department"))
    private DepartmentEntity department;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    public InstitutionDepartment(InstitutionEntity institution, DepartmentEntity department, boolean active) {
        this.institution = institution;
        this.department = department;
        this.active = active;
        this.inttCd = institution.getInstitutionCode();
    }

    public void change(boolean active) {
        this.active = active;
    }
}
