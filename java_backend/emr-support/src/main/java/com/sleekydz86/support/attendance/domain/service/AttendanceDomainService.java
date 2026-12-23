package com.sleekydz86.support.attendance.domain.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.support.attendance.domain.WorkShift;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.type.AttendanceType;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.Objects;

@Service
public class AttendanceDomainService {

    public void validateAttendanceTime(AttendanceType type, LocalDateTime attendanceTime, LocalDateTime endTime) {
        if (attendanceTime == null) {
            throw new IllegalArgumentException("근태 시간은 필수입니다.");
        }

        if (endTime != null && endTime.isBefore(attendanceTime)) {
            throw new IllegalArgumentException("종료 시간은 시작 시간 이후여야 합니다.");
        }

        if (type == AttendanceType.CHECK_OUT && endTime == null) {
            throw new IllegalArgumentException("퇴근 시 종료 시간은 필수입니다.");
        }
    }

    public void requireRecordableTime(AttendanceType type, LocalDateTime at, LocalDateTime now) {
        if (at.isAfter(now.plusMinutes(5))) {
            throw new BusinessException("앞으로의 시각으로는 근태를 등록할 수 없습니다.");
        }
        if (type == AttendanceType.CHECK_IN && at.isBefore(now.minusMinutes(5))) {
            throw new BusinessException("출근은 지금 시각으로만 등록할 수 있습니다.");
        }
    }

    public void requireEndUnchanged(AttendanceEntity attendance, LocalDateTime endTime, LocalDateTime now) {
        LocalDateTime ended = attendance.getEndTime();
        if (ended != null && !ended.isAfter(now) && !ended.equals(endTime)) {
            throw new BusinessException("이미 끝난 근태의 종료 시각은 바꿀 수 없습니다.");
        }
    }

    public void requirePlannedEnd(WorkShift shift, AttendanceEntity checkIn, LocalDateTime endTime, LocalDateTime now) {
        if (Objects.equals(checkIn.getEndTime(), endTime)) {
            return;
        }
        if (shift.offDuty() || shift.checkIn() == null || !shift.checkIn().getAttendanceId().equals(checkIn.getAttendanceId())) {
            throw new BusinessException("이미 끝난 근무의 종료 예정 시각은 바꿀 수 없습니다.");
        }
        if (endTime == null || !endTime.isAfter(now)) {
            throw new BusinessException("근무 종료 예정 시각은 지금보다 뒤여야 합니다.");
        }
        if (endTime.isAfter(WorkShift.latestEnd(checkIn.getAttendanceTime().getValue()))) {
            throw new BusinessException("근무 종료 예정 시각은 출근 후 24시간을 넘을 수 없습니다.");
        }
    }

    public void requireTransition(WorkShift shift, AttendanceType next, LocalDateTime at) {
        if (shift.last() != null && at.isBefore(shift.last().getAttendanceTime().getValue())) {
            throw new BusinessException("이미 등록한 근태보다 이른 시각으로는 등록할 수 없습니다.");
        }
        if (next == AttendanceType.CHECK_IN) {
            if (shift.confirmedAt(at)) {
                throw new BusinessException("이미 출근한 상태입니다.");
            }
            return;
        }
        if (shift.offDuty()) {
            throw new BusinessException("출근한 뒤에 등록할 수 있습니다.");
        }
        if (next != AttendanceType.CHECK_OUT && !shift.confirmedAt(at)) {
            throw new BusinessException("근무 중인지 확인할 수 없습니다. 퇴근을 등록하거나 근무 종료 예정 시각을 입력해 주세요.");
        }
    }

    public void closePrevious(AttendanceEntity last, LocalDateTime at) {
        if (last == null || last.getAttendanceType() == AttendanceType.CHECK_IN || last.getAttendanceType() == AttendanceType.CHECK_OUT) {
            return;
        }
        if (last.getEndTime() == null || last.getEndTime().isAfter(at)) {
            last.updateEndTime(at);
        }
    }
}
