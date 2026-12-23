package com.sleekydz86.emrclinical.checkin.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "CheckInRejection")
@Table(name = "check_in_rejection",
        uniqueConstraints = @UniqueConstraint(name = "uk_check_in_rejection", columnNames = {"check_in_id", "user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CheckInRejectionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "rejection_id")
    private Long rejectionId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "check_in_id", nullable = false)
    private Long checkInId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "rejected_at", nullable = false)
    private LocalDateTime rejectedAt;

    public CheckInRejectionEntity(String inttCd, Long checkInId, Long userId) {
        this.inttCd = inttCd;
        this.checkInId = checkInId;
        this.userId = userId;
        this.rejectedAt = LocalDateTime.now();
    }
}
