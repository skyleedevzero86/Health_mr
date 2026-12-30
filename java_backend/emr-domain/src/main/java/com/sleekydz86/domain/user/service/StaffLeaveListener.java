package com.sleekydz86.domain.user.service;

public interface StaffLeaveListener {

    void left(Long actorId, Long userId, String institutionCode, String reason);

    void leftAll(Long actorId, Long userId, String reason);
}
