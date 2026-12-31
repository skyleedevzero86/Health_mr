package com.sleekydz86.support.education.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.permission.EducationPermissionPolicy;
import org.springframework.beans.factory.ObjectProvider;
import java.util.function.Predicate;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.education.dto.EducationDtos.CourseRequest;
import com.sleekydz86.support.education.dto.EducationDtos.CourseResponse;
import com.sleekydz86.support.education.dto.EducationDtos.RecordResponse;
import com.sleekydz86.support.education.dto.EducationDtos.SubmitRequest;
import com.sleekydz86.support.education.entity.EducationCourseEntity;
import com.sleekydz86.support.education.entity.EducationRecordEntity;
import com.sleekydz86.support.education.repository.EducationCourseRepository;
import com.sleekydz86.support.education.repository.EducationRecordRepository;
import com.sleekydz86.support.education.type.EducationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class EducationService {

    static final int MAX_REASON = 500;
    static final int MAX_CONTENT = 1000;
    static final int MAX_TITLE = 200;

    private final EducationCourseRepository courseRepository;
    private final EducationRecordRepository recordRepository;
    private final ObjectProvider<EducationPermissionPolicy> permissionPolicy;
    private final AuditService auditService;
    private final InstitutionService institutionService;

    @Transactional(readOnly = true)
    public List<CourseResponse> listCourses() {
        String institution = TenantContext.requireTenantId();
        String institutionName = institutionService.findNameByCode(institution);
        return courseRepository.findAllByInstitution(institution).stream()
                .map(course -> CourseResponse.from(course, institutionName)).toList();
    }

    public CourseResponse createCourse(Long actorId, CourseRequest request) {
        TenantContext.requireTenantId();
        require(policy -> policy.canCreateCourse(actorId), "교육 과정을 등록할 권한이 없습니다.");
        if (request == null || request.title() == null || request.title().isBlank()) {
            throw new ValidationException("교육 과정 이름은 필수입니다.");
        }
        if (request.title().trim().length() > MAX_TITLE) {
            throw new ValidationException("교육 과정 이름은 200자 이하여야 합니다.");
        }
        EducationCourseEntity saved = courseRepository.save(EducationCourseEntity.builder()
                .title(request.title().trim()).mandatory(request.mandatory()).dueDate(request.dueDate()).build());
        auditService.logAuditRequired(actorId, "CREATE", "EducationCourse", String.valueOf(saved.getCourseId()),
                null, "교육 과정 등록", null, null);
        return CourseResponse.from(saved, currentInstitutionName());
    }

    @Transactional(readOnly = true)
    public List<RecordResponse> listMine(Long userId) {
        String institution = TenantContext.requireTenantId();
        String institutionName = institutionService.findNameByCode(institution);
        return recordRepository.findMine(userId, institution).stream().map(record -> RecordResponse.from(record, institutionName)).toList();
    }

    @Transactional(readOnly = true)
    public List<RecordResponse> listPending(Long actorId) {
        String institution = TenantContext.requireTenantId();
        require(policy -> policy.canReview(actorId), "교육 이수를 확인할 권한이 없습니다.");
        String institutionName = institutionService.findNameByCode(institution);
        return recordRepository.findByInstitutionAndStatus(institution, EducationStatus.SUBMITTED).stream()
                .map(record -> RecordResponse.from(record, institutionName)).toList();
    }

    public RecordResponse submit(Long userId, SubmitRequest request) {
        String institution = TenantContext.requireTenantId();
        if (request == null || request.courseId() == null || request.completedDate() == null) {
            throw new ValidationException("교육 과정과 이수일은 필수입니다.");
        }
        if (request.completedDate().isAfter(LocalDate.now())) {
            throw new ValidationException("이수일은 오늘 이후일 수 없습니다.");
        }
        if (request.content() != null && request.content().length() > MAX_CONTENT) {
            throw new ValidationException("이수 내용은 1000자 이하여야 합니다.");
        }
        EducationCourseEntity course = courseRepository.findByIdAndInstitution(request.courseId(), institution)
                .orElseThrow(() -> new NotFoundException("교육 과정을 찾을 수 없습니다."));
        EducationRecordEntity existing = recordRepository.findByCourseAndUser(course.getCourseId(), userId, institution).orElse(null);
        if (existing == null) {
            return RecordResponse.from(recordRepository.save(EducationRecordEntity.builder()
                    .course(course).userId(userId).completedDate(request.completedDate()).content(request.content()).build()),
                    currentInstitutionName());
        }
        if (existing.getStatus() != EducationStatus.REJECTED) {
            throw new BusinessException("이미 제출했거나 확인된 기록은 다시 제출할 수 없습니다.");
        }
        existing.resubmit(request.completedDate(), request.content());
        return RecordResponse.from(recordRepository.save(existing), currentInstitutionName());
    }

    private String currentInstitutionName() {
        return institutionService.findNameByCode(TenantContext.requireTenantId());
    }

    public void confirm(Long reviewerId, Long recordId) {
        String institution = TenantContext.requireTenantId();
        require(policy -> policy.canConfirm(reviewerId), "교육 이수를 확인할 권한이 없습니다.");
        EducationRecordEntity record = recordRepository.findForUpdate(recordId, institution)
                .orElseThrow(() -> new NotFoundException("이수 기록을 찾을 수 없습니다."));
        requireNotOwnRecord(reviewerId, record);
        if (record.getStatus() == EducationStatus.CONFIRMED) {
            return;
        }
        applyTransition(recordId, institution, reviewerId, EducationStatus.CONFIRMED, null);
        auditService.logAuditRequired(reviewerId, "UPDATE", "EducationRecord", String.valueOf(recordId),
                "제출", "이수 확인", null, null);
    }

    public void reject(Long reviewerId, Long recordId, String reason) {
        String institution = TenantContext.requireTenantId();
        require(policy -> policy.canReject(reviewerId), "교육 이수를 반려할 권한이 없습니다.");
        if (reason == null || reason.isBlank()) {
            throw new ValidationException("반려 사유는 필수입니다.");
        }
        if (reason.length() > MAX_REASON) {
            throw new ValidationException("반려 사유는 500자 이하여야 합니다.");
        }
        EducationRecordEntity record = recordRepository.findForUpdate(recordId, institution)
                .orElseThrow(() -> new NotFoundException("이수 기록을 찾을 수 없습니다."));
        requireNotOwnRecord(reviewerId, record);
        applyTransition(recordId, institution, reviewerId, EducationStatus.REJECTED, reason.trim());
        auditService.logAuditRequired(reviewerId, "UPDATE", "EducationRecord", String.valueOf(recordId),
                "제출", "이수 반려 사유 " + reason.trim(), null, null);
    }

    private void applyTransition(Long recordId, String institution, Long reviewerId, EducationStatus to, String reason) {
        int updated = recordRepository.transition(recordId, institution, EducationStatus.SUBMITTED, to,
                reviewerId, LocalDateTime.now(), reason);
        if (updated == 0) {
            throw new BusinessException("제출 상태의 기록만 확인하거나 반려할 수 있습니다.");
        }
    }

    private void requireNotOwnRecord(Long reviewerId, EducationRecordEntity record) {
        if (reviewerId != null && reviewerId.equals(record.getUserId())) {
            throw new ForbiddenException("본인이 제출한 기록은 확인하거나 반려할 수 없습니다.");
        }
    }

    private void require(Predicate<EducationPermissionPolicy> allowed, String message) {
        EducationPermissionPolicy policy = permissionPolicy.getIfAvailable();
        if (policy == null || !allowed.test(policy)) {
            throw new ForbiddenException(message);
        }
    }
}
