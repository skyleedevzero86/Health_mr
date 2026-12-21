package com.sleekydz86.support.education.repository;

import com.sleekydz86.support.education.entity.EducationCourseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EducationCourseRepository extends JpaRepository<EducationCourseEntity, Long> {

    @Query("SELECT c FROM EducationCourse c WHERE c.inttCd = :inttCd ORDER BY c.dueDate, c.courseId")
    List<EducationCourseEntity> findAllByInstitution(@Param("inttCd") String inttCd);

    @Query("SELECT c FROM EducationCourse c WHERE c.courseId = :courseId AND c.inttCd = :inttCd")
    Optional<EducationCourseEntity> findByIdAndInstitution(@Param("courseId") Long courseId, @Param("inttCd") String inttCd);
}
