package com.sleekydz86.support.schedule.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.support.schedule.type.ScheduleType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Entity(name = "WorkSchedule")
@Table(name = "work_schedule")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkScheduleEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "schedule_type", nullable = false, length = 20)
    private ScheduleType type;

    @Column(name = "title", nullable = false, length = 100)
    private String title;

    @Column(name = "place", length = 100)
    private String place;

    @Column(name = "memo", length = 500)
    private String memo;

    @Column(name = "start_at", nullable = false)
    private LocalDateTime startAt;

    @Column(name = "end_at", nullable = false)
    private LocalDateTime endAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    public WorkScheduleEntity(String institution, Long userId) {
        this.inttCd = institution;
        this.userId = userId;
    }

    public void change(ScheduleType type, String title, String place, String memo, LocalDateTime startAt, LocalDateTime endAt) {
        this.type = type;
        this.title = title;
        this.place = place;
        this.memo = memo;
        this.startAt = startAt;
        this.endAt = endAt;
    }

    public void cancel(LocalDateTime at) {
        this.cancelledAt = at;
    }

    public boolean isCancelled() {
        return cancelledAt != null;
    }
}
