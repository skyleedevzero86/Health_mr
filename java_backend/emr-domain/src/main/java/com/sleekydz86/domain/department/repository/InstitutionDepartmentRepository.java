package com.sleekydz86.domain.department.repository;

import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.entity.InstitutionDepartment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InstitutionDepartmentRepository extends JpaRepository<InstitutionDepartment, Long> {

    @Query("SELECT m.department FROM InstitutionDepartment m "
            + "WHERE m.institution.institutionCode = :code AND m.active = true ORDER BY m.department.name")
    List<DepartmentEntity> findActiveDepartments(@Param("code") String institutionCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM InstitutionDepartment m WHERE m.institution.institutionId = :institutionId AND m.department.id = :departmentId")
    Optional<InstitutionDepartment> lockForChange(@Param("institutionId") Long institutionId, @Param("departmentId") Long departmentId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT m FROM InstitutionDepartment m WHERE m.institution.institutionId = :institutionId AND m.department.id = :departmentId")
    Optional<InstitutionDepartment> lockForAssignment(@Param("institutionId") Long institutionId, @Param("departmentId") Long departmentId);

    @Modifying
    @Query("DELETE FROM InstitutionDepartment m WHERE m.institution.institutionId = :institutionId")
    int deleteByInstitution(@Param("institutionId") Long institutionId);
}
