package com.sleekydz86.domain.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "UnhandledNotification")
@Table(name = "unhandled_notification",
        uniqueConstraints = @UniqueConstraint(name = "uk_unhandled_notification_dedupe", columnNames = {"intt_cd", "dedupe_key"}),
        indexes = @Index(name = "idx_unhandled_notification_open", columnList = "resolved_at, intt_cd, created_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UnhandledNotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "unhandled_id")
    private Long id;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "reason", nullable = false, length = 20)
    private String reason;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "ref_type", nullable = false, length = 40)
    private String refType;

    @Column(name = "ref_id", nullable = false, length = 40)
    private String refId;

    @Column(name = "dedupe_key", nullable = false, length = 100)
    private String dedupeKey;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "resolved_by")
    private Long resolvedBy;
}
