package com.sleekydz86.support.education.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Entity(name = "EducationCourse")
@Table(name = "education_course")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EducationCourseEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "mandatory", nullable = false)
    private boolean mandatory;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Builder
    private EducationCourseEntity(String title, boolean mandatory, LocalDate dueDate) {
        this.title = title;
        this.mandatory = mandatory;
        this.dueDate = dueDate;
    }
}
