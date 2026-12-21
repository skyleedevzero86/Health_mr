package com.sleekydz86.support.education.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.support.education.type.EducationStatus;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "EducationRecord")
@Table(name = "education_record")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EducationRecordEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "record_id", nullable = false)
    private Long recordId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    private EducationCourseEntity course;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "completed_date", nullable = false)
    private LocalDate completedDate;

    @Column(name = "content", length = 1000)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EducationStatus status;

    @Column(name = "reviewer_id")
    private Long reviewerId;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "reject_reason", length = 500)
    private String rejectReason;

    @Builder
    private EducationRecordEntity(EducationCourseEntity course, Long userId, LocalDate completedDate, String content) {
        this.course = course;
        this.userId = userId;
        this.completedDate = completedDate;
        this.content = content;
        this.status = EducationStatus.SUBMITTED;
    }

    public void resubmit(LocalDate completedDate, String content) {
        if (status != EducationStatus.REJECTED) {
            throw new IllegalStateException("반려된 기록만 다시 제출할 수 있습니다.");
        }
        this.completedDate = completedDate;
        this.content = content;
        this.status = EducationStatus.SUBMITTED;
        this.reviewerId = null;
        this.reviewedAt = null;
        this.rejectReason = null;
    }
}
