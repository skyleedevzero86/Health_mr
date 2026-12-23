package com.sleekydz86.finance.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "payment_recalculation_issue", uniqueConstraints = @UniqueConstraint(
        name = "uk_payment_recalculation_issue_payment", columnNames = "payment_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentRecalculationIssueEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "issue_id")
    private Long issueId;

    @Column(name = "intt_cd", length = 10, updatable = false)
    private String institutionCode;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private Long paymentId;

    @Column(name = "treatment_id", nullable = false, updatable = false)
    private Long treatmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 30)
    private RecalculationIssueReason reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private RecalculationIssueStatus status;

    @Column(name = "failure_count", nullable = false)
    private int failureCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    public PaymentRecalculationIssueEntity(String institutionCode, Long paymentId, Long treatmentId,
                                           RecalculationIssueReason reason) {
        this.institutionCode = institutionCode;
        this.paymentId = paymentId;
        this.treatmentId = treatmentId;
        this.createdAt = LocalDateTime.now();
        fail(reason);
    }

    public void fail(RecalculationIssueReason reason) {
        boolean keepsQualificationWait = this.status == RecalculationIssueStatus.PENDING
                && this.reason == RecalculationIssueReason.QUALIFICATION_FAILED
                && reason == RecalculationIssueReason.PROCESSING_FAILED;
        this.reason = keepsQualificationWait ? this.reason : reason;
        this.status = RecalculationIssueStatus.PENDING;
        this.failureCount++;
        this.updatedAt = LocalDateTime.now();
        this.resolvedAt = null;
    }

    public void resolve() {
        this.status = RecalculationIssueStatus.RESOLVED;
        this.updatedAt = LocalDateTime.now();
        this.resolvedAt = this.updatedAt;
    }
}
