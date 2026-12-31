package com.sleekydz86.support.education.dto;

import com.sleekydz86.support.education.entity.EducationCourseEntity;
import com.sleekydz86.support.education.entity.EducationRecordEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;

public final class EducationDtos {

    private EducationDtos() {
    }

    public record CourseRequest(String title, boolean mandatory, LocalDate dueDate) {
    }

    public record SubmitRequest(Long courseId, LocalDate completedDate, String content) {
    }

    public record RejectRequest(String reason) {
    }

    public record CourseResponse(Long courseId, String title, boolean mandatory, LocalDate dueDate, String institutionCode,
                                 String institutionName) {
        public static CourseResponse from(EducationCourseEntity c, String institutionName) {
            return new CourseResponse(c.getCourseId(), c.getTitle(), c.isMandatory(), c.getDueDate(), c.getInttCd(),
                    institutionName);
        }
    }

    public record RecordResponse(Long recordId, Long courseId, String courseTitle, Long userId, LocalDate completedDate,
                                 String content, String status, LocalDateTime reviewedAt, String rejectReason,
                                 String institutionCode, String institutionName) {
        public static RecordResponse from(EducationRecordEntity r, String institutionName) {
            return new RecordResponse(r.getRecordId(), r.getCourse().getCourseId(), r.getCourse().getTitle(),
                    r.getUserId(), r.getCompletedDate(), r.getContent(), r.getStatus().name(),
                    r.getReviewedAt(), r.getRejectReason(), r.getInttCd(), institutionName);
        }
    }
}
