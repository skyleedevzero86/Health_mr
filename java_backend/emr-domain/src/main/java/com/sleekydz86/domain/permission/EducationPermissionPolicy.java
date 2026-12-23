package com.sleekydz86.domain.permission;

public interface EducationPermissionPolicy {

    boolean canReview(Long userId);

    boolean canCreateCourse(Long userId);

    boolean canConfirm(Long userId);

    boolean canReject(Long userId);
}
