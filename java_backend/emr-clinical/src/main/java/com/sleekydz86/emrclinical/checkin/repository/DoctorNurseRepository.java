package com.sleekydz86.emrclinical.checkin.repository;

import com.sleekydz86.emrclinical.checkin.entity.DoctorNurseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface DoctorNurseRepository extends JpaRepository<DoctorNurseEntity, Long> {
    List<DoctorNurseEntity> findByInttCdAndDoctorId(String inttCd, Long doctorId);

    @Modifying
    @Query("DELETE FROM DoctorNurse d WHERE d.inttCd = :inttCd AND d.doctorId = :doctorId")
    void deleteForDoctor(@Param("inttCd") String inttCd, @Param("doctorId") Long doctorId);
}
